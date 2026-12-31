package cash.p.terminal.modules.transactionInfo.resendbitcoin

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewModelScope
import cash.p.terminal.core.HSCaution
import cash.p.terminal.core.providers.FeeRates
import cash.p.terminal.core.providers.FeeSpeed
import cash.p.terminal.core.providers.FeeSpeedRates
import cash.p.terminal.core.providers.formatFeeRate
import cash.p.terminal.core.providers.formatPaidFeeRate
import cash.p.terminal.core.tryOrNull
import cash.p.terminal.entities.TransactionValue
import cash.p.terminal.entities.transactionrecords.bitcoin.BitcoinTransactionRecord
import cash.p.terminal.modules.contacts.ContactsRepository
import cash.p.terminal.modules.contacts.model.Contact
import cash.p.terminal.modules.fee.FeeSpeedOption
import cash.p.terminal.modules.fee.FeeSpeedUiState
import cash.p.terminal.modules.fee.UNKNOWN_FEE
import cash.p.terminal.modules.send.SendErrorFetchFeeRateFailed
import cash.p.terminal.modules.send.SendResult
import cash.p.terminal.modules.send.bitcoin.cautionFor
import cash.p.terminal.modules.send.bitcoin.ledgerTaprootCaution
import cash.p.terminal.modules.send.isInFlightOrSent
import cash.p.terminal.modules.send.toSendCaution
import cash.p.terminal.modules.transactionInfo.options.SpeedUpCancelType
import cash.p.terminal.modules.xrate.XRateService
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.TransactionInfoOptions_Rbf_FeeTooLow
import cash.p.terminal.resources.TransactionInfoOptions_Rbf_NotEnabled
import cash.p.terminal.resources.TransactionInfoOptions_Rbf_UnableToReplace
import cash.p.terminal.resources.TransactionInfoOptions_SpeedUp_Button
import cash.p.terminal.resources.TransactionInfoOptions_SpeedUp_Title
import cash.p.terminal.resources.transaction_error_invalid_derivation_path
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.wallet.amount.CoinAmountFormatter
import io.horizontalsystems.bitcoincore.managers.AccountPublicKeyManager
import io.horizontalsystems.bitcoincore.models.FeeRate
import io.horizontalsystems.bitcoincore.rbf.ReplacementTransaction
import io.horizontalsystems.bitcoincore.rbf.ReplacementTransactionBuilder.BuildError
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.ViewModelUiState
import io.horizontalsystems.core.collectWith
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.entities.CurrencyValue
import io.horizontalsystems.core.logger.AppLogger
import io.horizontalsystems.hodler.LockTimeInterval
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import java.math.BigDecimal

class ResendBitcoinViewModel(
    type: SpeedUpCancelType,
    private val transactionRecord: BitcoinTransactionRecord,
    private val service: ResendBitcoinService,
    private val contactsRepo: ContactsRepository,
    private val amountFormatter: CoinAmountFormatter,
    private val numberFormatter: IAppNumberFormatter,
    xRateService: XRateService,
) : ViewModelUiState<ResendBitcoinUiState>() {

    /** Exactly what is sent when the user confirms the screen showing it. */
    private class Quote(
        val feeRate: FeeRate,
        val replacement: ReplacementTransaction,
        val record: BitcoinTransactionRecord,
    )

    private val titleResId: StringResource
    private val sendButtonTitleResId: StringResource

    private val token = service.wallet.token
    private val blockchainType: BlockchainType = token.blockchainType
    private val unit = amountFormatter.unit(token)
    private val coinRate: CurrencyValue? = xRateService.getRate(token.coin.uid)
    private val logger = AppLogger("Resend-${token.coin.code}")

    private var loading = true
    /** Compose state: the open manual rate page judges its text by it. */
    private var feeRates by mutableStateOf<FeeRates?>(null)
    private var reduceRecipient = false

    private var speedQuotes: Map<FeeSpeed, Quote> = emptyMap()
    private var selectedSpeed: FeeSpeed? = null
    private var typedFeeRate: FeeRate? = null
    private var quote: Quote? = null
    private val sendableQuote: Quote?
        get() = quote.takeIf { feeCaution?.type != HSCaution.Type.Error }
    private var buildJob: Job? = null
    private var feeSpeedExpanded = false

    private var sendResult: SendResult? = null
    private var feeCaution: HSCaution? = null
    private var ledgerTaprootCaution: HSCaution? = null

    init {
        when (type) {
            SpeedUpCancelType.SpeedUp -> {
                titleResId = Res.string.TransactionInfoOptions_SpeedUp_Title
                sendButtonTitleResId = Res.string.TransactionInfoOptions_SpeedUp_Button
            }
        }

        viewModelScope.launch { loadQuotes() }

        viewModelScope.launch {
            contactsRepo.contactsFlow.collect {
                emitState()
            }
        }

        service.wallet.ledgerTaprootCaution().collectWith(viewModelScope) {
            ledgerTaprootCaution = it
            emitState()
        }
    }

    private suspend fun loadQuotes() {
        try {
            reduceRecipient = service.canReduceRecipient()
            val minimum = service.minFeeRate()
            // Lets the user type a rate while the network ones are being loaded.
            feeRates = FeeRates(recommended = minimum, minimum = minimum)
            emitState()
            val loaded = service.networkFeeRates()
                .onEach { if (it == null) onNetworkFeeRatesFailed() }
                .filterNotNull()
                .first()
                .let { it.copy(minimum = maxOf(minimum, it.minimum)) }
            feeRates = loaded
            // Only a typed rate has a quote by now: the loaded minimum may be above it.
            quote?.let(::show)
            emitState()
            selectDefault(loaded)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (typedFeeRate == null) feeCaution = createCaution(e)
        }
        loading = false
        emitState()
    }

    private fun onNetworkFeeRatesFailed() {
        if (typedFeeRate != null) return
        feeCaution = SendErrorFetchFeeRateFailed
        emitState()
    }

    private suspend fun selectDefault(feeRates: FeeRates) {
        val minimum = feeRates.minimum
        speedQuotes = feeRates.speeds?.let { speedQuotes(it, minimum) }.orEmpty()
        val speed = speedQuotes.keys.firstOrNull { it >= FeeSpeed.Standard } ?: speedQuotes.keys.lastOrNull()
        val default = speedQuotes[speed]
            ?: tryOrNull { build(maxOf(feeRates.recommended, minimum)) }
            ?: build(minimum)
        if (typedFeeRate != null) return
        selectedSpeed = speed
        show(default)
    }

    private suspend fun speedQuotes(speeds: FeeSpeedRates, minimum: FeeRate) = fastestPerFee(
        FeeSpeed.entries.mapNotNull { speed ->
            tryOrNull { build(maxOf(speeds[speed], minimum)) }?.let { speed to it }
        }
    )

    /** Speeds lifted to the same minimum cost the same, so only the fastest of them is worth offering. */
    private fun fastestPerFee(quotes: List<Pair<FeeSpeed, Quote>>): Map<FeeSpeed, Quote> = quotes
        .groupBy { (_, quote) -> quote.record.fee?.decimalValue }
        .values
        .associate { it.last() }

    private suspend fun build(feeRate: FeeRate): Quote {
        val (replacement, record) = service.build(feeRate, reduceRecipient)
        return Quote(feeRate, replacement, record)
    }

    private fun show(quote: Quote) {
        this.quote = quote
        feeCaution = feeRateCaution(quote.feeRate)
    }

    fun toggleFeeSpeed() {
        if (sendResult.isInFlightOrSent) return
        feeSpeedExpanded = !feeSpeedExpanded
        emitState()
    }

    fun selectFeeSpeed(speed: FeeSpeed) {
        val quote = speedQuotes[speed] ?: return
        if (sendResult.isInFlightOrSent) return
        buildJob?.cancel()
        sendResult = null
        selectedSpeed = speed
        show(quote)
        emitState()
    }

    fun feeRateCaution(feeRate: FeeRate): HSCaution? = feeRates?.cautionFor(feeRate)

    fun setFeeRate(feeRate: FeeRate) {
        val minimum = feeRates?.minimum ?: return
        // The kit would silently lift a rate below the minimum.
        if (feeRate < minimum || sendResult.isInFlightOrSent) return
        buildJob?.cancel()
        sendResult = null
        typedFeeRate = feeRate
        selectedSpeed = null
        quote = null
        feeCaution = null
        buildJob = viewModelScope.launch {
            try {
                show(build(feeRate))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // A build that fails after it was cancelled must not touch the newer choice.
                ensureActive()
                feeCaution = createCaution(e)
            }
            emitState()
        }
        emitState()
    }

    private fun createCaution(error: Throwable) = when (error) {
        BuildError.FeeTooLow -> HSCaution(TranslatableString.ResString(Res.string.TransactionInfoOptions_Rbf_FeeTooLow))
        BuildError.RbfNotEnabled -> HSCaution(
            TranslatableString.ResString(Res.string.TransactionInfoOptions_Rbf_NotEnabled)
        )

        is BuildError.InvalidTransaction,
        BuildError.UnableToReplace,
        BuildError.NoPreviousOutput -> HSCaution(
            TranslatableString.ResString(Res.string.TransactionInfoOptions_Rbf_UnableToReplace)
        )

        AccountPublicKeyManager.Error.InvalidPath -> HSCaution(
            TranslatableString.ResString(Res.string.transaction_error_invalid_derivation_path)
        )

        else -> error.toSendCaution()
    }

    override fun createState(): ResendBitcoinUiState {
        val amount = transactionRecord.mainValue.absoluteAmount
        val address = transactionRecord.to?.firstOrNull()

        return ResendBitcoinUiState(
            titleResId = titleResId,
            sendButtonTitleResId = sendButtonTitleResId,
            blockchainType = blockchainType,
            coinValue = transactionRecord.mainValue,
            amount = amount?.let(::formatAmount),
            fiatAmount = amount?.let(::formatFiat),
            address = address,
            contact = address?.let(::findContact),
            lockTimeInterval = transactionRecord.lockInfo?.lockTimeInterval,
            replacedTransactionsCount = quote?.replacement?.replacedTransactionHashes?.size ?: 1,
            currentFee = formatAmountOrUnknown(transactionRecord.fee?.decimalValue),
            currentFeeRate = transactionRecord.feeRate?.let(numberFormatter::formatPaidFeeRate),
            feeSpeed = feeSpeedUiState(),
            surcharge = surcharge()?.let { "+" + formatAmount(it) } ?: UNKNOWN_FEE,
            reducedAmount = reducedAmount(),
            feeRate = quote?.feeRate ?: typedFeeRate ?: feeRates?.minimum,
            feeCaution = feeCaution,
            ledgerTaprootCaution = ledgerTaprootCaution,
            canResend = sendableQuote != null,
            sendResult = sendResult,
        )
    }

    private fun feeSpeedUiState() = FeeSpeedUiState(
        selectedSpeed = selectedSpeed,
        feeRate = quote?.feeRate?.let(numberFormatter::formatFeeRate),
        fee = formatAmountOrUnknown(quote?.record?.fee?.decimalValue),
        options = speedQuotes.map { (speed, quote) ->
            FeeSpeedOption(
                speed = speed,
                feeRate = numberFormatter.formatFeeRate(quote.feeRate),
                fee = formatAmountOrUnknown(quote.record.fee?.decimalValue),
            )
        },
        choiceEnabled = service.feeRateChangeable && feeRates != null,
        expanded = feeSpeedExpanded,
        loading = loading && typedFeeRate == null,
    )

    private fun surcharge(): BigDecimal? {
        val newFee = quote?.record?.fee?.decimalValue ?: return null
        val currentFee = transactionRecord.fee?.decimalValue ?: return null
        return newFee - currentFee
    }

    private fun reducedAmount(): ReducedAmount? {
        val original = transactionRecord.mainValue.absoluteAmount ?: return null
        val reduced = quote?.record?.mainValue?.absoluteAmount ?: return null
        return if (reduced < original) ReducedAmount(formatAmount(reduced), formatAmount(original)) else null
    }

    private fun findContact(address: String): Contact? =
        contactsRepo.getContactsFiltered(blockchainType = blockchainType, addressQuery = address).firstOrNull()

    private fun formatAmountOrUnknown(amount: BigDecimal?) = amount?.let(::formatAmount) ?: UNKNOWN_FEE

    /** Not rounded: the amounts shown together may differ by a few satoshis. */
    private fun formatAmount(amount: BigDecimal) = amountFormatter.exact(amount, unit)

    private fun formatFiat(amount: BigDecimal): String? =
        coinRate?.let { it.copy(value = amount * it.value).getFormattedFull() }

    private val TransactionValue.absoluteAmount: BigDecimal?
        get() = decimalValue?.abs()

    fun onClickSend() {
        val quote = sendableQuote ?: return
        if (sendResult.isInFlightOrSent) return
        sendResult = SendResult.Sending
        feeSpeedExpanded = false
        emitState()

        viewModelScope.launch {
            sendResult = send(quote.replacement)
            emitState()
        }
    }

    private suspend fun send(replacement: ReplacementTransaction): SendResult {
        val logger = logger.getScopedUnique()
        logger.info("click")

        return try {
            service.send(replacement).also { logger.info("success, queued=${it is SendResult.SentButQueued}") }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            logger.warning("failed", e)
            SendResult.Failed(createCaution(e))
        }
    }
}

/** [amount] is what the recipient gets instead of [original]. */
data class ReducedAmount(val amount: String, val original: String)

data class ResendBitcoinUiState(
    val titleResId: StringResource,
    val sendButtonTitleResId: StringResource,
    val blockchainType: BlockchainType,
    val coinValue: TransactionValue,
    val amount: String?,
    val fiatAmount: String?,
    val address: String?,
    val contact: Contact?,
    val lockTimeInterval: LockTimeInterval?,
    val replacedTransactionsCount: Int,
    val currentFee: String,
    val currentFeeRate: String?,
    val feeSpeed: FeeSpeedUiState,
    val surcharge: String,
    val reducedAmount: ReducedAmount?,
    val feeRate: FeeRate?,
    val feeCaution: HSCaution?,
    val ledgerTaprootCaution: HSCaution?,
    val canResend: Boolean,
    val sendResult: SendResult?,
)
