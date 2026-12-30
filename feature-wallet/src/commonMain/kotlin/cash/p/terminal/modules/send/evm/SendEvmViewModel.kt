package cash.p.terminal.modules.send.evm

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewModelScope
import cash.p.terminal.modules.send.hardwareWalletCaution
import cash.p.terminal.modules.send.isHardwareWalletCancelled
import cash.p.terminal.resources.Error
import cash.p.terminal.resources.Hud_Text_NoInternet
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.send_error_address_unavailable
import cash.p.terminal.resources.send_error_amount_unavailable
import cash.p.terminal.core.HSCaution
import cash.p.terminal.core.ISendEthereumAdapter
import cash.p.terminal.core.LocalizedException
import cash.p.terminal.core.OfflineTransactionAdapter
import cash.p.terminal.core.SignedOfflineEvmTransaction
import cash.p.terminal.core.TransactionMaybeSentException
import cash.p.terminal.core.evmExplorerTransactionHash
import cash.p.terminal.core.getKoinInstance
import cash.p.terminal.core.managers.EvmBlockchainManager
import cash.p.terminal.core.managers.OfflineSignedTransactionRepository
import cash.p.terminal.core.managers.OfflineTransactionPayloadEncoder
import cash.p.terminal.core.providers.SharedAppConfig
import cash.p.terminal.entities.OfflineSignedTransactionDraft
import cash.p.terminal.entities.Address
import cash.p.terminal.modules.address.AmountUnique
import cash.p.terminal.modules.amount.SendAmountService
import cash.p.terminal.modules.contacts.ContactsRepository
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionData
import cash.p.terminal.modules.multiswap.sendtransaction.services.SendTransactionServiceEvm
import cash.p.terminal.modules.send.SendConfirmationData
import cash.p.terminal.modules.send.SendResult
import cash.p.terminal.modules.send.SendUiState
import cash.p.terminal.modules.send.offline.OfflineSignCapableViewModel
import cash.p.terminal.modules.send.offline.OfflineSigningController
import cash.p.terminal.modules.send.offline.OfflineTransactionFormat
import cash.p.terminal.modules.xrate.XRateService
import cash.p.terminal.modules.premium.PremiumAmountHintState
import cash.p.terminal.modules.premium.PremiumLossSheetState
import cash.p.terminal.modules.premium.PremiumReserve
import cash.p.terminal.modules.premium.PremiumSpendGuard
import cash.p.terminal.modules.premium.isOtherPremiumBalanceHidden
import cash.p.terminal.modules.premium.isSameAmount
import cash.p.terminal.modules.premium.premiumCoin
import cash.p.terminal.wallet.managers.IBalanceHiddenManager
import cash.p.terminal.core.isNative

import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import io.horizontalsystems.core.collectWith
import cash.p.terminal.modules.send.BaseSendViewModel
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.ethereumkit.api.jsonrpc.JsonRpc
import io.horizontalsystems.ethereumkit.models.Address as EvmAddress
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.java.KoinJavaComponent.inject
import co.touchlab.kermit.Logger
import java.math.BigDecimal
import java.math.RoundingMode
import java.net.UnknownHostException

private val logger = Logger.withTag("SendEvmViewModel")

internal class SendEvmViewModel(
    wallet: Wallet,
    sendToken: Token,
    val adapter: ISendEthereumAdapter,
    private val sendTransactionService: SendTransactionServiceEvm,
    xRateService: XRateService,
    private val amountService: SendAmountService,
    private val addressService: SendEvmAddressService,
    override val coinMaxAllowedDecimals: Int,
    private val showAddressInput: Boolean,
    address: Address?,
    adapterManager: IAdapterManager,
    private val dispatcherProvider: DispatcherProvider,
) : BaseSendViewModel<SendUiState>(wallet, adapterManager), OfflineSignCapableViewModel {
    internal data class OfflineSignResult(
        val signedTransaction: SignedOfflineEvmTransaction,
        val confirmationData: SendConfirmationData,
    )

    val fiatMaxAllowedDecimals = SharedAppConfig.fiatDecimal
    val blockchainType = wallet.token.blockchainType

    private var amountState = amountService.stateFlow.value
    private var addressState = addressService.stateFlow.value
    private var hintAmount by mutableStateOf(amountState.amount)
    private var hintRecipient by mutableStateOf(addressState.address?.hex)

    private val contactsRepository: ContactsRepository by inject(ContactsRepository::class.java)
    private val premiumSpendGuard: PremiumSpendGuard by inject(PremiumSpendGuard::class.java)
    private val balanceHiddenManager: IBalanceHiddenManager by inject(IBalanceHiddenManager::class.java)

    val otherPremiumBalanceHidden: Boolean
        get() = wallet.token.isOtherPremiumBalanceHidden(balanceHiddenManager)
    override val feeToken = getKoinInstance<EvmBlockchainManager>().getBaseToken(blockchainType)
        ?: throw IllegalArgumentException()
    val feeTokenMaxAllowedDecimals = feeToken.decimals
    override val feeCoinMaxAllowedDecimals get() = feeTokenMaxAllowedDecimals

    override var coinRate by mutableStateOf(xRateService.getRate(sendToken.coin.uid))
        private set
    var feeCoinRate by mutableStateOf(xRateService.getRate(feeToken.coin.uid))
        private set

    /** The amount was moved to the corrected "100%"; the field shows it and its echo consumes it. */
    var maxAmountUnique by mutableStateOf<AmountUnique?>(null)
        private set

    /** Null for a token that is no Premium coin, or while its reserve is unknown. */
    var premiumReserve by mutableStateOf<PremiumReserve?>(null)
        private set

    // Set once the confirmation has captured the amount, so the sent amount equals the shown one.
    @Volatile
    private var amountFrozen = false

    @Suppress("UNCHECKED_CAST")
    private val offlineSignAdapter = adapter as? OfflineTransactionAdapter<SignedOfflineEvmTransaction>
    override val offlineSigningController: OfflineSigningController<OfflineSignResult> by lazy {
        OfflineSigningController(
            scope = viewModelScope,
            dispatcherProvider = dispatcherProvider,
            payloadEncoder = getKoinInstance<OfflineTransactionPayloadEncoder>(),
            repository = getKoinInstance<OfflineSignedTransactionRepository>(),
            cautionFactory = ::createCaution,
            isSilentCancellation = { it.isHardwareWalletCancelled() },
        )
    }

    override val offlineSignSupported = offlineSignAdapter != null && !wallet.account.isWatchAccount

    init {
        amountService.stateFlow.collectWith(viewModelScope) {
            handleUpdatedAmountState(it)
        }
        addressService.stateFlow.collectWith(viewModelScope) {
            handleUpdatedAddressState(it)
        }
        xRateService.getRateFlow(sendToken.coin.uid).collectWith(viewModelScope) {
            coinRate = it
        }
        xRateService.getRateFlow(feeToken.coin.uid).collectWith(viewModelScope) {
            feeCoinRate = it
        }

        addressService.setAddress(address)

        sendTransactionService.stateFlow.collectWith(viewModelScope) {
            followEstimatedLimit()
            emitState()
        }

        sendTransactionService.start(viewModelScope)

        if (wallet.token.premiumCoin() != null) {
            // The free part shrinks with the balance: another transaction mined while the form is open.
            viewModelScope.launch {
                adapter.balanceUpdatedFlow
                    .map { adapter.maxSpendableBalance }
                    .onStart { emit(adapter.maxSpendableBalance) }
                    .distinctUntilChanged()
                    .collectLatest {
                        premiumSpendGuard.reserve(wallet.account, wallet.token).collect { premiumReserve = it }
                    }
            }
        }
    }

    /** What "Max" and the percentages fill in; validation still allows the whole [availableBalance]. */
    fun spendableForMax(availableBalance: BigDecimal): BigDecimal =
        premiumReserve?.let { premiumSpendGuard.maxSpend(it, availableBalance) } ?: availableBalance

    fun premiumHint(): PremiumAmountHintState? = premiumReserve?.hint(
        amount = hintAmount,
        returnedCoin = wallet.token.premiumCoin(),
        returnedAmount = hintAmount,
        recipient = hintRecipient.orEmpty(),
    )

    fun canProceed(draft: PremiumSendDraft): Boolean = isCurrent(draft) && uiState.canBeSend

    /** The amount and recipient the loss check runs on, taken at the tap. */
    fun premiumDraft() = PremiumSendDraft(amountState.amount, addressState.address?.hex)

    /** No sheet for a draft edited during the check: its SEND_FREE would overwrite the new amount. */
    suspend fun premiumLossSheet(draft: PremiumSendDraft): PremiumLossSheetState? {
        val recipient = draft.recipient ?: return null
        val amount = draft.amount ?: return null
        return premiumSpendGuard.sendLossSheet(wallet.account, wallet.token, amount, recipient)
            ?.takeIf { isCurrent(draft) }
    }

    /** False once the amount or recipient changed while the check ran: the user taps again. */
    fun isCurrent(draft: PremiumSendDraft): Boolean =
        draft.amount.isSameAmount(amountState.amount) && draft.recipient == addressState.address?.hex

    override fun createState(): SendUiState {
        val txState = sendTransactionService.stateFlow.value
        val hasSendData = amountMoreThanZero() && addressState.address != null
        val poison = isAddressSuspicious(addressState.address?.hex)
        val canSend = amountState.canBeSend && addressState.canBeSend && txState.sendable &&
            (!poison || riskAccepted)
        return SendUiState(
            availableBalance = amountState.availableBalance,
            amountCaution = amountState.amountCaution,
            addressError = addressState.addressError,
            canBeSend = canSend,
            showAddressInput = showAddressInput,
            address = addressState.address,
            cautions = if (hasSendData) txState.cautions else emptyList(),
            fee = txState.networkFee?.primary?.value,
            feeLoading = hasSendData && txState.loading,
            isPoisonAddress = poison,
            riskAccepted = riskAccepted,
        )
    }

    private fun amountMoreThanZero(): Boolean {
        val amount = amountService.stateFlow.value.amount
        return amount != null && amount.signum() != 0
    }

    fun onEnterAmount(amount: BigDecimal?) {
        // Consumes the correction: either its own echo from the field or a newer amount superseding it.
        maxAmountUnique = null
        amountService.setAmount(amount)
    }

    fun onAmountScreenResumed() {
        amountFrozen = false
        followEstimatedLimit()
    }

    // The "100%" reserve is an estimate made before the transaction exists; the service's estimate
    // of the actual transaction is exact, so the limit (and a "100%" amount) follow it.
    private fun followEstimatedLimit() {
        if (amountFrozen || !wallet.token.type.isNative) return
        val txState = sendTransactionService.stateFlow.value
        if (txState.loading || txState.retryAvailable) return
        val limit = txState.availableBalance?.setScale(coinMaxAllowedDecimals, RoundingMode.DOWN) ?: return
        val current = amountService.stateFlow.value
        if (limit.compareTo(current.availableBalance) == 0) return

        val followMax = limit.signum() > 0 && current.amount?.compareTo(current.availableBalance) == 0
        amountService.updateAvailableBalance(limit)
        if (followMax) {
            amountService.setAmount(limit)
            maxAmountUnique = AmountUnique(limit)
        }
        // Not left to the collector: a confirmation opened before it runs would capture the old amount.
        handleUpdatedAmountState(amountService.stateFlow.value)
    }

    fun onEnterAddress(address: Address?) {
        resetRiskAccepted()
        addressService.setAddress(address)
    }

    fun onClickSend() {
        // Set the sending state synchronously before launching so the button disables (and the HUD
        // spinner shows) for the whole sign+broadcast wait - critical for the slow Trezor USB
        // confirmation - and a second tap can't enqueue a duplicate send.
        if (!startSending()) return

        viewModelScope.launch { send() }
    }

    // The confirmed payment goes through, and its row is settled, even if the screen is left.
    private suspend fun send() = withContext(NonCancellable + dispatcherProvider.default) {
        try {
            // The form stays editable while the payment is checked.
            val recipient = addressState.address
            val result = sendTransactionService.send()
            recipient?.let { rememberRecipient(it) }
            sendResult = SendResult.Sent(result.getRecordUid())
        } catch (e: TransactionMaybeSentException) {
            onMaybeSent(e)
        } catch (e: Throwable) {
            sendResult = if (e.isHardwareWalletCancelled()) {
                logger.i { "user cancelled" }
                null
            } else {
                SendResult.Failed(createCaution(e))
            }
        }
    }

    override fun onClickSignOffline(format: OfflineTransactionFormat) {
        offlineSigningController.sign(
            format = format,
            producer = ::signedOfflineTransaction,
            draftBuilder = ::offlineSignedTransactionDraft,
        )
    }

    override fun getConfirmationData(): SendConfirmationData {
        amountFrozen = true
        val address = addressState.address
            ?: throw LocalizedException(Res.string.send_error_address_unavailable)
        val amount = amountState.amount
            ?: throw LocalizedException(Res.string.send_error_amount_unavailable)
        val fee = sendTransactionService.stateFlow.value.networkFee?.primary?.value

        val contact = contactsRepository.getContactsFiltered(
            wallet.token.blockchainType,
            addressQuery = address.hex
        ).firstOrNull()
        return SendConfirmationData(
            amount = amount,
            fee = fee,
            address = address,
            contact = contact,
            coin = wallet.token.coin,
            feeCoin = feeToken.coin,
            memo = null,
        )
    }

    private suspend fun signedOfflineTransaction(): OfflineSignResult {
        val confirmationData = getConfirmationData()
        val signingAdapter = offlineSignAdapter ?: throw LocalizedException(Res.string.Error)
        val signedTransaction = signingAdapter.signOffline(sendTransactionService.offlineSignRequest())
        // Signed here, so it belongs to this wallet even when broadcast happens elsewhere.
        // Transaction records carry the "0x" prefix that the adapter strips off.
        locallyCreatedTransactionRepository.markCreated(
            wallet,
            signedTransaction.txHash.evmExplorerTransactionHash(),
        )
        return OfflineSignResult(
            signedTransaction = signedTransaction,
            confirmationData = confirmationData,
        )
    }

    private fun offlineSignedTransactionDraft(result: OfflineSignResult): OfflineSignedTransactionDraft {
        val confirmationData = result.confirmationData
        return OfflineSignedTransactionDraft(
            wallet = wallet,
            amount = confirmationData.amount,
            fee = confirmationData.fee,
            toAddress = confirmationData.address.hex,
            rawHex = result.signedTransaction.rawHex,
            txHash = result.signedTransaction.txHash,
            inputOutpoints = emptyList(),
            feeToken = feeToken,
        )
    }

    private fun handleUpdatedAmountState(amountState: SendAmountService.State) {
        val amountChanged = !amountState.amount.isSameAmount(this.amountState.amount)
        this.amountState = amountState
        hintAmount = amountState.amount
        if (amountChanged) updateSendTransactionData(amountState.amount ?: BigDecimal.ZERO)
        emitState()
    }

    private fun handleUpdatedAddressState(addressState: SendEvmAddressService.State) {
        this.addressState = addressState
        hintRecipient = addressState.address?.hex
        amountState.amount?.let(::updateSendTransactionData)
        emitState()
    }

    private fun updateSendTransactionData(amount: BigDecimal) {
        val address = addressState.address ?: return
        viewModelScope.launch {
            sendTransactionService.setSendTransactionData(
                SendTransactionData.Evm(
                    adapter.getTransactionData(
                        amount,
                        EvmAddress(address.hex)
                    ),
                    null,
                    amount = amount
                )
            )
        }
    }

    private fun createCaution(error: Throwable) = error.hardwareWalletCaution()
        ?: when (error) {
            is UnknownHostException -> HSCaution(TranslatableString.ResString(Res.string.Hud_Text_NoInternet))
            is LocalizedException -> HSCaution(TranslatableString.ResString(error.errorTextRes))
            is JsonRpc.ResponseError.RpcError -> HSCaution(TranslatableString.PlainString(error.error.message))
            else -> HSCaution(TranslatableString.PlainString(error.message ?: ""))
        }

}

internal data class PremiumSendDraft(val amount: BigDecimal?, val recipient: String?)
