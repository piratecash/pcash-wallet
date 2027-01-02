package cash.p.terminal.modules.send.zcash

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewModelScope
import cash.p.terminal.core.HSCaution
import cash.p.terminal.core.ISendZcashAdapter
import cash.p.terminal.core.LocalizedException
import cash.p.terminal.core.OfflineTransactionAdapter
import cash.p.terminal.core.OfflineZcashSignRequest
import cash.p.terminal.core.SignedOfflineZcashTransaction
import cash.p.terminal.core.adapters.zcash.zcashErrorName
import cash.p.terminal.core.adapters.zcash.zcashLogger
import cash.p.terminal.core.managers.OfflineSignedTransactionRepository
import cash.p.terminal.core.managers.OfflineTransactionPayloadEncoder
import cash.p.terminal.core.managers.PendingTransactionRegistrar
import cash.p.terminal.core.managers.broadcasting
import cash.p.terminal.core.providers.SharedAppConfig
import cash.p.terminal.entities.Address
import cash.p.terminal.entities.OfflineSignedTransactionDraft
import cash.p.terminal.modules.amount.SendAmountService
import cash.p.terminal.modules.contacts.ContactsRepository
import cash.p.terminal.modules.memo.fitsMemoBytes
import cash.p.terminal.modules.send.SendConfirmationData
import cash.p.terminal.modules.send.SendResult
import cash.p.terminal.modules.send.isHardwareWalletCancelled
import cash.p.terminal.modules.send.offline.OfflineSignCapableViewModel
import cash.p.terminal.modules.send.offline.OfflineSigningController
import cash.p.terminal.modules.send.offline.OfflineTransactionFormat
import cash.p.terminal.modules.xrate.XRateService
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.offline_broadcast_unsupported_blockchain
import cash.p.terminal.resources.send_error_address_unavailable
import cash.p.terminal.resources.send_error_amount_unavailable
import cash.p.terminal.resources.send_zcash_memo_rejected
import cash.p.terminal.resources.send_zcash_public_transfer
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.Wallet
import cash.p.zcash.BroadcastResult
import io.horizontalsystems.core.collectWith
import cash.p.terminal.modules.send.BaseSendViewModel
import io.horizontalsystems.core.DispatcherProvider
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.math.BigDecimal

@Suppress("LongParameterList")
class SendZCashViewModel(
    private val adapter: ISendZcashAdapter,
    wallet: Wallet,
    xRateService: XRateService,
    private val amountService: SendAmountService,
    private val addressService: SendZCashAddressService,
    private val memoService: SendZCashMemoService,
    private val contactsRepo: ContactsRepository,
    private val address: Address?,
    private val showAddressInput: Boolean,
    private val pendingRegistrar: PendingTransactionRegistrar,
    private val adapterManager: IAdapterManager,
    private val dispatcherProvider: DispatcherProvider,
    private val offlineTransactionPayloadEncoder: OfflineTransactionPayloadEncoder,
    private val offlineSignedTransactionRepository: OfflineSignedTransactionRepository,
) : BaseSendViewModel<SendZCashUiState>(wallet, adapterManager), OfflineSignCapableViewModel {
    data class OfflineSignResult(
        val signedTransaction: SignedOfflineZcashTransaction,
        val confirmationData: SendConfirmationData,
    )

    /** Read once in the press: while the payment is being built the height may make its recipient public. */
    private class Payment(val amount: BigDecimal, val address: Address, val memo: String, val paysPublicly: Boolean)

    val blockchainType = wallet.token.blockchainType
    override val coinMaxAllowedDecimals = wallet.token.decimals
    override val feeCoinMaxAllowedDecimals = wallet.token.decimals
    val fiatMaxAllowedDecimals = SharedAppConfig.fiatDecimal
    val memoMaxBytes by memoService::memoMaxBytes

    @Suppress("UNCHECKED_CAST")
    private val offlineSignAdapter = adapter as? OfflineTransactionAdapter<SignedOfflineZcashTransaction>
    override val offlineSigningController: OfflineSigningController<OfflineSignResult> by lazy {
        OfflineSigningController(
            scope = viewModelScope,
            dispatcherProvider = dispatcherProvider,
            payloadEncoder = offlineTransactionPayloadEncoder,
            repository = offlineSignedTransactionRepository,
            cautionFactory = ::zcashSendCaution,
            isSilentCancellation = { false },
        )
    }

    private val feeQuote = ZcashSendFeeQuote(adapter)
    private var amountState = amountService.stateFlow.value
    private var addressState = addressService.stateFlow.value
    private var memoState = memoService.stateFlow.value

    override var coinRate by mutableStateOf(xRateService.getRate(wallet.coin.uid))
        private set

    private val decimalAmount: BigDecimal
        get() = amountState.amount ?: throw LocalizedException(Res.string.send_error_amount_unavailable)

    private val destinationAddress: Address
        get() = addressState.address ?: throw LocalizedException(Res.string.send_error_address_unavailable)

    // uiState, not addressState: the output may be public only when the screen has said so.
    private val enteredPayment: Payment
        get() = Payment(decimalAmount, destinationAddress, memoState.memo, uiState.paysPublicly)

    private val accountSignsOffline = offlineSignAdapter != null && wallet.account.type is AccountType.Mnemonic

    override val offlineSignSupported: Boolean
        get() = accountSignsOffline &&
            addressState.address?.hex?.let(adapter::paysInTwoSteps) != true &&
            addressState.addressError == null

    override val canSignOffline: Boolean
        get() = uiState.canBeSend

    override val offlineSignCaution: HSCaution?
        get() = paymentCaution

    init {
        xRateService.getRateFlow(wallet.coin.uid).collectWith(viewModelScope) {
            coinRate = it
        }
        amountService.stateFlow.collectWith(viewModelScope) {
            handleUpdatedAmountState(it)
        }
        addressService.stateFlow.collectWith(viewModelScope) {
            handleUpdatedAddressState(it)
        }
        memoService.stateFlow.collectWith(viewModelScope) {
            handleUpdatedMemoState(it)
        }
        feeQuote.start(viewModelScope)
        feeQuote.maxSendable.collectWith(viewModelScope) {
            amountService.updateAvailableBalance(it)
        }
        feeQuote.quote.collectWith(viewModelScope) {
            emitState()
        }
        viewModelScope.launch {
            adapter.saplingPoolClosedFlow
                .drop(1)
                .collectLatest {
                    addressService.address?.let { currentAddress ->
                        addressService.setAddress(currentAddress.normalized())
                    }
                }
        }
        viewModelScope.launch {
            addressService.setAddress(address.normalized())
        }
    }

    val confirmationSendEnabled: Boolean
        get() = isEffectivelySynced && uiState.canBeSend

    /** A sent transaction spends the balance, which must not read as an error on its own screen. */
    val confirmationCaution: HSCaution?
        get() = paymentCaution.takeIf { sendResult == null || sendResult is SendResult.Failed }

    private val paymentCaution: HSCaution?
        get() = uiState.amountCaution ?: uiState.addressError?.let(::zcashSendCaution) ?: recipientCaution

    private val recipientCaution: HSCaution?
        get() = when {
            uiState.memoRejected -> HSCaution(TranslatableString.ResString(Res.string.send_zcash_memo_rejected))
            uiState.paysPublicly -> HSCaution(
                TranslatableString.ResString(Res.string.send_zcash_public_transfer),
                HSCaution.Type.Warning,
            )
            else -> null
        }

    override fun createState(): SendZCashUiState {
        val poison = isAddressSuspicious(addressState.address?.hex)
        val quote = feeQuote.quote.value
        val planCaution = quote.planCaution
        return SendZCashUiState(
            fee = quote.fee,
            availableBalance = amountState.availableBalance,
            addressError = addressState.addressError,
            amountCaution = amountState.amountCaution ?: planCaution,
            memoIsAllowed = memoState.memoIsAllowed && addressState.addressError == null,
            memoRejected = memoState.memoRejected && addressState.canBeSend,
            canBeSend = amountState.canBeSend && addressState.canBeSend &&
                quote.isCurrent && planCaution == null && !memoState.memoRejected &&
                memoState.memo.fitsMemoBytes(memoMaxBytes) && (!poison || riskAccepted),
            showAddressInput = showAddressInput,
            address = addressState.address,
            isPoisonAddress = poison,
            riskAccepted = riskAccepted,
            postQuantumRecipientUnseen = addressState.postQuantumUnseen,
            paysPublicly = addressState.paysPublicly,
        )
    }

    fun onEnterAmount(amount: BigDecimal?) {
        amountService.setAmount(amount)
    }

    fun onEnterAddress(address: Address?) {
        resetRiskAccepted()
        viewModelScope.launch {
            addressService.setAddress(address.normalized())
        }
    }

    private fun Address?.normalized(): Address? = this?.let {
        val trimmed = it.hex.trim()
        if (trimmed == it.hex) it else Address(trimmed, it.domain, it.blockchainType)
    }

    fun onEnterMemo(memo: String) {
        memoService.setMemo(memo)
    }

    private fun handleUpdatedAmountState(amountState: SendAmountService.State) {
        this.amountState = amountState

        updateFeeQuote()
        emitState()
    }

    private fun handleUpdatedAddressState(addressState: SendZCashAddressService.State) {
        this.addressState = addressState

        addressState.address?.hex?.let {
            memoService.setAddress(it, addressState.paysPublicly)
        }

        updateFeeQuote()
        emitState()
    }

    private fun handleUpdatedMemoState(memoState: SendZCashMemoService.State) {
        this.memoState = memoState

        updateFeeQuote()
        emitState()
    }

    private fun updateFeeQuote() = feeQuote.update(amountState, addressState, memoState.memo)

    // The screen shows the recipient as the signing device will, so the user can compare the two.
    override fun getConfirmationData(): SendConfirmationData {
        val payment = enteredPayment
        val address = payment.address
        val shown = Address(adapter.addressShownOnDevice(address.hex), address.domain, address.blockchainType)
        return confirmationData(payment).copy(address = shown)
    }

    private fun confirmationData(payment: Payment): SendConfirmationData {
        val address = payment.address
        val contact = contactsRepo.getContactsFiltered(
            blockchainType,
            addressQuery = address.hex
        ).firstOrNull()
        return SendConfirmationData(
            amount = payment.amount,
            fee = feeQuote.quote.value.fee,
            address = address,
            contact = contact,
            coin = wallet.coin,
            feeCoin = wallet.coin,
            memo = payment.memo
        )
    }

    fun onClickSend() {
        if (!startSending()) return
        val payment = enteredPayment
        viewModelScope.launch {
            send(payment)
        }
    }

    override fun onClickSignOffline(format: OfflineTransactionFormat) {
        val payment = enteredPayment
        offlineSigningController.sign(
            format = format,
            producer = { signedOfflineTransaction(payment) },
            draftBuilder = ::offlineSignedTransactionDraft,
        )
    }

    private suspend fun signedOfflineTransaction(payment: Payment): OfflineSignResult {
        val signingAdapter = offlineSignAdapter
            ?: throw LocalizedException(Res.string.offline_broadcast_unsupported_blockchain)
        return OfflineSignResult(
            signedTransaction = signingAdapter.signOffline(
                OfflineZcashSignRequest(
                    amount = payment.amount,
                    address = payment.address.hex,
                    memo = payment.memo,
                    allowPublicOutput = payment.paysPublicly,
                )
            ),
            confirmationData = confirmationData(payment),
        )
    }

    private fun offlineSignedTransactionDraft(result: OfflineSignResult): OfflineSignedTransactionDraft {
        val confirmationData = result.confirmationData
        val signed = result.signedTransaction
        return OfflineSignedTransactionDraft(
            wallet = wallet,
            amount = confirmationData.amount,
            fee = signed.fee,
            toAddress = confirmationData.address.hex,
            rawHex = signed.rawHex,
            txHash = signed.txHash,
            inputOutpoints = emptyList(),
            feeToken = wallet.token,
        )
    }

    private suspend fun send(payment: Payment) = withContext(dispatcherProvider.io) {
        zcashLogger.i { "Send requested" }

        val address = payment.address.hex
        try {
            val draft = adapterManager.zcashPendingDraft(
                wallet = wallet,
                amount = payment.amount,
                fee = feeQuote.quote.value.fee,
                toAddress = address,
                memo = payment.memo,
                availableBalance = amountState.availableBalance,
            )
            val result = pendingRegistrar.broadcasting(draft, BroadcastResult::message) {
                adapter.send(payment.amount, address, payment.memo, payment.paysPublicly)
            }

            onSendSuccess(address)
            sendResult = result.toSendResult()
            zcashLogger.i { "Send completed" }
        } catch (e: Throwable) {
            if (e.isHardwareWalletCancelled()) {
                zcashLogger.i { "Send cancelled on the device" }
                sendResult = null
                return@withContext
            }
            zcashLogger.e { "Send failed error=${e.zcashErrorName}" }
            sendResult = SendResult.Failed(zcashSendCaution(e))
        }
    }
}

data class SendZCashUiState(
    val fee: BigDecimal,
    val availableBalance: BigDecimal,
    val addressError: Throwable?,
    val amountCaution: HSCaution?,
    val memoIsAllowed: Boolean,
    val canBeSend: Boolean,
    val showAddressInput: Boolean,
    val address: Address?,
    val isPoisonAddress: Boolean = false,
    val riskAccepted: Boolean = false,
    val postQuantumRecipientUnseen: Boolean = false,
    val memoRejected: Boolean = false,
    val paysPublicly: Boolean = false,
)
