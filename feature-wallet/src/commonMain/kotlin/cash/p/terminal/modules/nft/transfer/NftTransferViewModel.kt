package cash.p.terminal.modules.nft.transfer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import cash.p.terminal.core.HSCaution
import cash.p.terminal.core.HardwareWalletSupport
import cash.p.terminal.core.ISendTonAdapter
import cash.p.terminal.core.TransactionMaybeSentException
import cash.p.terminal.core.getKoinInstance
import cash.p.terminal.core.managers.RecentAddressManager
import cash.p.terminal.core.orHide
import cash.p.terminal.entities.Address
import cash.p.terminal.entities.CoinValue
import cash.p.terminal.entities.NftItemRecord
import cash.p.terminal.modules.contacts.ContactsRepository
import cash.p.terminal.modules.contacts.model.Contact
import cash.p.terminal.modules.memo.fitsMemoBytes
import cash.p.terminal.modules.nft.shortNftAddress
import cash.p.terminal.modules.send.BaseSendViewModel
import cash.p.terminal.modules.send.SendResult
import cash.p.terminal.modules.send.fee.feePrimaryText
import cash.p.terminal.modules.send.fee.feeSecondaryText
import cash.p.terminal.modules.send.fee.insufficientRequiredBalanceText
import cash.p.terminal.modules.send.isInFlightOrSent
import cash.p.terminal.modules.send.orHiddenBalanceText
import cash.p.terminal.modules.send.toSendCaution
import cash.p.terminal.modules.send.ton.FeeStatus
import cash.p.terminal.modules.send.ton.NftTransferFeeEstimator
import cash.p.terminal.modules.send.ton.SendTonAddressService
import cash.p.terminal.modules.send.ton.EncryptCommentUiState
import cash.p.terminal.modules.send.ton.SendTonFeeService
import cash.p.terminal.modules.send.ton.TonFeeQuote
import cash.p.terminal.modules.send.ton.TonRecipientCommentKeyService
import cash.p.terminal.modules.xrate.XRateService
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.nft_trap_transfer_body
import cash.p.terminal.resources.nft_trap_transfer_title
import cash.p.terminal.resources.not_enough_ton_for_fee
import cash.p.terminal.resources.send_memo_too_long
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.entities.CurrencyValue
import io.horizontalsystems.tonkit.core.TonKit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import kotlin.reflect.KClass

internal val NFT_TRANSFER_ATTACHED = BigDecimal("0.05")

private val logger = Logger.withTag("NftTransferViewModel")

class NftTransferViewModel(
    wallet: Wallet,
    private val item: NftItemRecord,
    private val adapter: ISendTonAdapter,
    private val feeService: SendTonFeeService,
    private val xRateService: XRateService,
    private val contactsRepository: ContactsRepository,
    private val recentAddressManager: RecentAddressManager,
    private val dispatcherProvider: DispatcherProvider,
    adapterManager: IAdapterManager,
) : BaseSendViewModel<NftTransferUiState>(wallet, adapterManager) {

    var rate by mutableStateOf(xRateService.getRate(wallet.coin.uid))
        private set

    private val addressService = SendTonAddressService()
    private var comment = ""
    private var addressState = addressService.stateFlow.value
    private var feeState = feeService.stateFlow.value
    private val commentKeyService = TonRecipientCommentKeyService(adapter, viewModelScope, dispatcherProvider)

    private val commentFits: Boolean
        get() = comment.fitsMemoBytes(TonKit.MAX_COMMENT_BYTES)

    private val commentToSend: String?
        get() = comment.takeIf { it.isNotBlank() }

    // The fee service keeps the previous success while it debounces new inputs.
    private val currentQuote: TonFeeQuote?
        get() {
            val address = addressState.tonAddress ?: return null
            if (!commentFits) return null
            return commentKeyService.matchingQuote(feeState.quote, NFT_TRANSFER_ATTACHED, address, commentToSend)
        }

    private val requiredTon: BigDecimal?
        get() = currentQuote?.let { (feeState.feeStatus as? FeeStatus.Success)?.requiredTon }

    private val availableBalance: BigDecimal
        get() = displayBalance ?: adapter.balanceData.available

    private val isPoisonAddress: Boolean
        // Entries are stored as text, and one account has several spellings.
        get() {
            val account = addressState.tonAddress?.addrStd
            return listOfNotNull(
                addressState.address?.hex,
                account?.toString(userFriendly = false),
                account?.toString(userFriendly = true, bounceable = true),
                account?.toString(userFriendly = true, bounceable = false),
            ).any { isAddressSuspicious(it) }
        }

    val canContinue: Boolean
        get() {
            val required = requiredTon ?: return false
            return !sendResult.isInFlightOrSent && required <= availableBalance &&
                (!isPoisonAddress || riskAccepted) && isEffectivelySynced
        }

    init {
        addCloseable(feeService)
        feeService.setAmount(NFT_TRANSFER_ATTACHED)
        viewModelScope.launch { feeService.stateFlow.collect { feeState = it; emitState() } }
        viewModelScope.launch { commentKeyService.stateFlow.collect { syncFeeInputs(); emitState() } }
        viewModelScope.launch { xRateService.getRateFlow(wallet.coin.uid).collect { rate = it; emitState() } }
        viewModelScope.launch { adapter.balanceUpdatedFlow.collect { emitState() } }
        viewModelScope.launch { snapshotFlow { balanceHidden }.collect { emitState() } }
    }

    override fun createState() = NftTransferUiState(
        walletLabel = "${wallet.account.name} · ${item.ownerAddress.shortNftAddress()}",
        recipientDomain = addressState.address?.domain,
        addressError = addressState.addressError,
        isPoisonAddress = isPoisonAddress,
        riskAccepted = riskAccepted,
        comment = comment,
        commentError = commentError(),
        fee = approximateFeeText(feeToken, currentQuote?.fee, rate, balanceHidden),
        balance = CoinValue(wallet.token, availableBalance).getFormattedFull().orHide(balanceHidden),
        insufficientBalance = insufficientBalanceText(),
        encryptComment = commentKeyService.uiState,
    )

    fun onEnterAddress(address: Address?) {
        addressService.setAddress(address)
        addressState = addressService.stateFlow.value
        resetRiskAccepted()
        commentKeyService.setAddress(addressState.tonAddress)
        syncFeeInputs()
        emitState()
    }

    fun onEncryptCommentChange(enabled: Boolean) {
        commentKeyService.setEncrypt(enabled)
    }

    fun onRetryEncryptCommentCheck() {
        commentKeyService.retry()
    }

    fun onEnterComment(value: String) {
        comment = value
        syncFeeInputs()
        emitState()
    }

    fun confirmationData(): NftTransferConfirmationData? {
        val recipient = addressState.address ?: return null
        val quote = currentQuote ?: return null
        val contact = contactsRepository
            .getContactsFiltered(BlockchainType.Ton, addressQuery = recipient.hex)
            .firstOrNull()
        val trapCaution = if (quote.nftNotTransferred) {
            nftTrapCaution(Res.string.nft_trap_transfer_title, Res.string.nft_trap_transfer_body, wallet.token)
        } else {
            null
        }
        return NftTransferConfirmationData(
            address = recipient,
            comment = quote.memo,
            commentEncrypted = quote.encryptFor != null,
            fee = quote.fee,
            contact = contact,
            trapCaution = trapCaution,
        )
    }

    public override fun getEstimatedFee(): BigDecimal? = currentQuote?.fee

    override fun onSendRequested() {
        if (!canContinue) return
        val recipient = addressState.address ?: return
        val quote = currentQuote ?: return
        sendResult = SendResult.Sending
        viewModelScope.launch { transfer(recipient, quote) }
    }

    private suspend fun transfer(recipient: Address, quote: TonFeeQuote) = withContext(dispatcherProvider.io) {
        try {
            adapter.sendNftTransfer(item.address, quote.address, quote.memo, quote.encryptFor)
            sendResult = SendResult.Sent()
        } catch (e: CancellationException) {
            // The broadcast outcome is unknown, so this must not become a retryable failure.
            throw e
        } catch (e: TransactionMaybeSentException) {
            onMaybeSent(e)
        } catch (e: Throwable) {
            sendResult = if (HardwareWalletSupport.isUserCancellation(e)) null else SendResult.Failed(e.toSendCaution())
            return@withContext
        }
        locallyCreatedTransactionRepository.markNftTransferCreated(
            accountId = wallet.account.id,
            nftAddress = item.address,
            recipient = quote.address.addrStd.toString(userFriendly = false),
        )
        // An unconfirmed transfer does not prove the address.
        if (sendResult is SendResult.Sent) rememberRecipient(recipient)
    }

    private fun rememberRecipient(recipient: Address) {
        try {
            onSendSuccess(recipient.hex)
            recentAddressManager.setRecentAddress(recipient, BlockchainType.Ton)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.w(e) { "Could not record the recipient after a successful broadcast" }
        }
    }

    // Withholding the address stops the estimate, so an oversized comment never reaches the estimator.
    private fun syncFeeInputs() {
        if (commentFits) feeService.setMemo(commentToSend)
        commentKeyService.syncFeeRecipient(feeService, addressState.tonAddress.takeIf { commentFits }, commentToSend)
    }

    private fun commentError(): TranslatableString? = if (commentFits) {
        null
    } else {
        TranslatableString.ResString(
            Res.string.send_memo_too_long,
            comment.encodeToByteArray().size,
            TonKit.MAX_COMMENT_BYTES,
        )
    }

    private fun insufficientBalanceText(): TranslatableString? =
        exactInsufficientBalanceText()?.orHiddenBalanceText(balanceHidden, wallet.coin.code)

    private fun exactInsufficientBalanceText(): TranslatableString? {
        if (feeState.feeStatus is FeeStatus.NoEnoughBalance) {
            return TranslatableString.ResString(Res.string.not_enough_ton_for_fee, availableBalance.toPlainString())
        }
        val required = requiredTon?.takeIf { it > availableBalance } ?: return null
        return insufficientRequiredBalanceText(required, availableBalance, wallet.token)
    }
}

/** "≈ 0.01 TON · $0.05"; the fiat part is dropped without a rate. */
internal fun approximateFeeText(
    feeToken: Token?,
    fee: BigDecimal?,
    rate: CurrencyValue?,
    balanceHidden: Boolean,
): String {
    if (fee == null) return feePrimaryText(feeToken, null)
    return listOf("≈ ${feePrimaryText(feeToken, fee)}", feeSecondaryText(fee, rate))
        .filter(String::isNotEmpty)
        .joinToString(" · ")
        .orHide(balanceHidden)
}

data class NftTransferUiState(
    val walletLabel: String,
    val recipientDomain: String?,
    val addressError: Throwable?,
    val isPoisonAddress: Boolean,
    val riskAccepted: Boolean,
    val comment: String,
    val commentError: TranslatableString?,
    val fee: String,
    val balance: String,
    val insufficientBalance: TranslatableString?,
    val encryptComment: EncryptCommentUiState?,
)

/** [trapCaution] is set when the emulation shows the NFT would not reach the recipient. */
data class NftTransferConfirmationData(
    val address: Address,
    val comment: String?,
    val commentEncrypted: Boolean,
    val fee: BigDecimal,
    val contact: Contact?,
    val trapCaution: HSCaution?,
)

class NftTransferViewModelFactory(
    private val item: NftItemRecord,
    private val wallet: Wallet,
    private val adapter: ISendTonAdapter,
) : ViewModelProvider.Factory {

    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: KClass<T>, extras: CreationExtras): T =
        NftTransferViewModel(
            wallet = wallet,
            item = item,
            adapter = adapter,
            feeService = SendTonFeeService(NftTransferFeeEstimator(adapter, item.address)),
            xRateService = XRateService(getKoinInstance(), getKoinInstance<CurrencyManager>().baseCurrency),
            contactsRepository = getKoinInstance(),
            recentAddressManager = getKoinInstance(),
            dispatcherProvider = getKoinInstance(),
            adapterManager = getKoinInstance(),
        ) as T
}
