package cash.p.terminal.modules.transactionInfo.resendbitcoin

import androidx.lifecycle.viewModelScope
import cash.p.terminal.core.HSCaution
import cash.p.terminal.core.IFeeRateProvider
import cash.p.terminal.core.adapters.BitcoinBaseAdapter
import cash.p.terminal.core.providers.SharedAppConfig
import cash.p.terminal.core.usecase.RecordBitcoinReplacementUseCase
import cash.p.terminal.entities.Address
import cash.p.terminal.entities.transactionrecords.bitcoin.BitcoinTransactionRecord
import cash.p.terminal.modules.contacts.ContactsRepository
import cash.p.terminal.modules.contacts.model.Contact
import cash.p.terminal.modules.offline.OfflineOperationGate
import cash.p.terminal.modules.send.SendResult
import cash.p.terminal.modules.send.SendWarningRiskOfGettingStuck
import cash.p.terminal.modules.send.bitcoin.ledgerTaprootCaution
import cash.p.terminal.modules.send.isInFlightOrSent
import cash.p.terminal.modules.send.toSendCaution
import cash.p.terminal.modules.transactionInfo.options.SpeedUpCancelType
import cash.p.terminal.modules.xrate.XRateService
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Send_Confirmation_To
import cash.p.terminal.resources.TransactionInfoOptions_SpeedUp_Button
import cash.p.terminal.resources.TransactionInfoOptions_SpeedUp_Title
import cash.p.terminal.resources.TransactionInfoOptions_Rbf_FeeTooLow
import cash.p.terminal.resources.TransactionInfoOptions_Rbf_NotEnabled
import cash.p.terminal.resources.TransactionInfoOptions_Rbf_UnableToReplace
import cash.p.terminal.resources.transaction_error_invalid_derivation_path
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.wallet.entities.Coin
import io.horizontalsystems.bitcoincore.extensions.toReversedHex
import io.horizontalsystems.bitcoincore.managers.AccountPublicKeyManager
import io.horizontalsystems.bitcoincore.rbf.ReplacementTransaction
import io.horizontalsystems.bitcoincore.rbf.ReplacementTransactionBuilder.BuildError
import io.horizontalsystems.bitcoincore.rbf.ReplacementTransactionInfo
import io.horizontalsystems.core.collectWith
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.ViewModelUiState
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.entities.CurrencyValue
import io.horizontalsystems.core.logger.AppLogger
import io.horizontalsystems.hodler.LockTimeInterval
import kotlinx.coroutines.launch
import java.math.BigDecimal
import org.jetbrains.compose.resources.StringResource
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

class ResendBitcoinViewModel(
    private val type: SpeedUpCancelType,
    private val transactionRecord: BitcoinTransactionRecord,

    private val replacementInfo: ReplacementTransactionInfo?,

    private val adapter: BitcoinBaseAdapter,
    private val feeRateProvider: IFeeRateProvider,
    private val xRateService: XRateService,
    private val contactsRepo: ContactsRepository,
    private val offlineOperationGate: OfflineOperationGate,
    private val recordBitcoinReplacement: RecordBitcoinReplacementUseCase,
) : ViewModelUiState<ResendBitcoinUiState>(), KoinComponent {

    private val dispatcherProvider: DispatcherProvider by inject()

    private val titleResId: StringResource
    private val sendButtonTitleResId: StringResource
    private val addressTitleResId: StringResource

    private val token = adapter.wallet.token
    private val transactionHash = transactionRecord.transactionHash

    private val logger = AppLogger("Resend-${token.coin.code}")

    private val coinMaxAllowedDecimals: Int = token.decimals
    private val fiatMaxAllowedDecimals: Int = SharedAppConfig.fiatDecimal
    private val blockchainType: BlockchainType = token.blockchainType
    private val coinRate: CurrencyValue? = xRateService.getRate(token.coin.uid)

    private var sendResult: SendResult? = null
    private var feeCaution: HSCaution? = null
    private var ledgerTaprootCaution: HSCaution? = null

    private var minFee: Long = 0
    private var recommendedFee: Long = 0

    private var replacementTransaction: ReplacementTransaction? = null
    private var record = transactionRecord

    init {
        when (type) {
            SpeedUpCancelType.SpeedUp -> {
                titleResId = Res.string.TransactionInfoOptions_SpeedUp_Title
                addressTitleResId = Res.string.Send_Confirmation_To
                sendButtonTitleResId = Res.string.TransactionInfoOptions_SpeedUp_Button
            }

            // Cancel transaction is temporarily disabled.
            /*SpeedUpCancelType.Cancel -> {
                titleResId = Res.string.TransactionInfoOptions_Cancel_Title
                addressTitleResId = Res.string.Send_Confirmation_Own
                sendButtonTitleResId = Res.string.TransactionInfoOptions_Cancel_Button
            }*/
        }

        viewModelScope.launch(dispatcherProvider.io) {
            try {
                if (replacementInfo != null) {
                    val feeRates = feeRateProvider.getFeeRates()
                    val feeRange = replacementInfo.feeRange
                    recommendedFee = replacementInfo.replacementTxMinSize * feeRates.recommended
                    val minFee =
                        recommendedFee.coerceAtLeast(feeRange.first).coerceAtMost(feeRange.last)

                    updateReplacementTransaction(minFee)
                } else {
                    feeCaution = createCaution(BuildError.UnableToReplace)
                    emitState()
                }
            } catch (e: Throwable) {
                feeCaution = createCaution(e)
                emitState()
            }
        }

        viewModelScope.launch {
            contactsRepo.contactsFlow.collect {
                emitState()
            }
        }

        adapter.wallet.ledgerTaprootCaution().collectWith(viewModelScope) {
            ledgerTaprootCaution = it
            emitState()
        }
    }

    private fun updateReplacementTransaction(minFee: Long) {
        try {
            this.minFee = minFee

            val (replacementTransaction, bitcoinTransactionRecord) = when (type) {
                SpeedUpCancelType.SpeedUp -> adapter.speedUpTransaction(transactionHash, minFee)
                // SpeedUpCancelType.Cancel -> adapter.cancelTransaction(transactionHash, minFee)
            }

            this.replacementTransaction = replacementTransaction
            this.record = bitcoinTransactionRecord

            feeCaution = if (minFee < recommendedFee) SendWarningRiskOfGettingStuck else null
        } catch (error: Throwable) {
            feeCaution = createCaution(error)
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
        val address = Address(hex = record.to?.firstOrNull()!!)
        val contact = contactsRepo.getContactsFiltered(
            blockchainType = blockchainType,
            addressQuery = address.hex
        ).firstOrNull()

        return ResendBitcoinUiState(
            titleResId = titleResId,
            sendButtonTitleResId = sendButtonTitleResId,
            type = type,

            coin = token.coin,
            feeCoin = token.coin,
            amount = record.mainValue.decimalValue!!.abs(),
            fee = record.fee!!.decimalValue!!,
            address = address,
            addressTitleResId = addressTitleResId,
            contact = contact,
            lockTimeInterval = record.lockInfo?.lockTimeInterval,

            coinMaxAllowedDecimals = coinMaxAllowedDecimals,
            fiatMaxAllowedDecimals = fiatMaxAllowedDecimals,
            blockchainType = blockchainType,
            coinRate = coinRate,
            sendResult = sendResult,
            feeCaution = feeCaution,
            ledgerTaprootCaution = ledgerTaprootCaution,

            minFee = minFee,
            replacedTransactionHashes = replacementTransaction?.replacedTransactionHashes ?: listOf(
                transactionRecord.transactionHash
            )
        )
    }

    fun setMinFee(minFee: Long) {
        viewModelScope.launch(dispatcherProvider.io) {
            updateReplacementTransaction(minFee)
        }
    }

    fun incrementMinFee() {
        viewModelScope.launch(dispatcherProvider.io) {
            updateReplacementTransaction(minFee + 1)
        }
    }

    fun decrementMinFee() {
        viewModelScope.launch(dispatcherProvider.io) {
            updateReplacementTransaction(minFee - 1)
        }
    }

    fun onClickSend() {
        if (replacementTransaction == null || sendResult.isInFlightOrSent) return
        sendResult = SendResult.Sending
        emitState()

        viewModelScope.launch(dispatcherProvider.io) {
            send()
        }
    }

    private suspend fun send() {
        val logger = logger.getScopedUnique()
        logger.info("click")

        try {
            offlineOperationGate.requireOnline(adapter.wallet)

            // Read at send time: a fee edit may have rebuilt the replacement after the tap.
            val replacementTransaction = checkNotNull(replacementTransaction)
            val fullTransaction = adapter.send(replacementTransaction)
            recordBitcoinReplacement(adapter.wallet.account.id, blockchainType.uid, transactionRecord, fullTransaction)
            val txHash = fullTransaction.header.uid

            val isQueued = adapter.isTransactionInSendQueue(fullTransaction.header.hash.toReversedHex())
            logger.info("success, queued=$isQueued")

            sendResult = if (isQueued) {
                SendResult.SentButQueued(txHash)
            } else {
                SendResult.Sent(txHash)
            }
            emitState()
        } catch (e: Throwable) {
            logger.warning("failed", e)
            sendResult = SendResult.Failed(createCaution(e))
            emitState()
        }
    }

}

data class ResendBitcoinUiState(
    val titleResId: StringResource,
    val sendButtonTitleResId: StringResource,
    val type: SpeedUpCancelType,

    val coin: Coin,
    val feeCoin: Coin,
    val amount: BigDecimal,
    val fee: BigDecimal,
    val address: Address,
    val addressTitleResId: StringResource,
    val contact: Contact?,
    val ledgerTaprootCaution: HSCaution?,
    val lockTimeInterval: LockTimeInterval? = null,

    val coinMaxAllowedDecimals: Int,
    val fiatMaxAllowedDecimals: Int,
    val blockchainType: BlockchainType,
    val coinRate: CurrencyValue?,
    val feeCaution: HSCaution?,
    val sendResult: SendResult?,

    val minFee: Long,
    val replacedTransactionHashes: List<String>
)
