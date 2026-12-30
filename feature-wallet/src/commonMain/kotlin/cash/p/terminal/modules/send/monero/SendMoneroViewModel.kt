package cash.p.terminal.modules.send.monero

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.viewModelScope
import cash.p.terminal.core.EvmError
import cash.p.terminal.core.HSCaution
import cash.p.terminal.core.ISendMoneroAdapter
import cash.p.terminal.core.LocalizedException
import cash.p.terminal.core.OfflineMoneroSignRequest
import cash.p.terminal.core.OfflineTransactionAdapter
import cash.p.terminal.core.SignedOfflineMoneroTransaction
import cash.p.terminal.core.TransactionMaybeSentException
import cash.p.terminal.core.ethereum.CautionViewItem
import cash.p.terminal.core.ethereum.toCautionViewItem
import cash.p.terminal.core.orHide
import cash.p.terminal.ledger.ui.ledgerErrorMessageOrNull
import cash.p.terminal.manager.IConnectivityManager
import cash.p.terminal.core.managers.OfflineSignedTransactionRepository
import cash.p.terminal.core.managers.OfflineTransactionPayloadEncoder
import cash.p.terminal.core.managers.PendingTransactionRegistrar
import cash.p.terminal.core.managers.settleFailed
import cash.p.terminal.core.providers.SharedAppConfig
import cash.p.terminal.entities.Address
import cash.p.terminal.entities.OfflineSignedTransactionDraft
import cash.p.terminal.entities.PendingTransactionDraft
import cash.p.terminal.modules.amount.SendAmountService
import cash.p.terminal.modules.balance.monero.MoneroAwaitingAmounts
import cash.p.terminal.modules.balance.monero.MoneroAwaitingInfo
import cash.p.terminal.modules.balance.monero.formatAmounts
import cash.p.terminal.modules.balance.monero.awaitingInfo
import cash.p.terminal.modules.contacts.ContactsRepository
import cash.p.terminal.modules.send.BaseSendViewModel
import cash.p.terminal.modules.send.SendConfirmationData
import cash.p.terminal.modules.send.SendErrorInsufficientBalance
import cash.p.terminal.modules.send.SendResult
import cash.p.terminal.modules.send.SendUiState
import cash.p.terminal.modules.send.isHardwareWalletCancelled
import cash.p.terminal.modules.send.offline.OfflineSignCapableViewModel
import cash.p.terminal.modules.send.offline.OfflineSigningController
import cash.p.terminal.modules.send.offline.OfflineTransactionFormat
import cash.p.terminal.modules.send.userMessageRes
import cash.p.terminal.modules.xrate.XRateService
import cash.p.terminal.resources.Hud_Text_NoInternet
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.offline_broadcast_unsupported_blockchain
import cash.p.terminal.resources.monero_send_insufficient_awaiting
import cash.p.terminal.resources.offline_transaction_anchor_required
import cash.p.terminal.resources.send_error_address_unavailable
import cash.p.terminal.resources.send_error_amount_unavailable
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.getMaxSendableBalance
import io.horizontalsystems.core.collectWith
import com.piratecash.monero.signer.HardwareWalletOperationException
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.IAppNumberFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.java.KoinJavaComponent.inject
import java.math.BigDecimal
import java.net.UnknownHostException

class SendMoneroViewModel(
    wallet: Wallet,
    val sendToken: Token,
    val adapter: ISendMoneroAdapter,
    xRateService: XRateService,
    private val amountService: SendAmountService,
    private val addressService: SendMoneroAddressService,
    override val coinMaxAllowedDecimals: Int,
    private val showAddressInput: Boolean,
    private val contactsRepo: ContactsRepository,
    private val connectivityManager: IConnectivityManager,
    private val address: Address?,
    private val adapterManager: IAdapterManager,
    private val dispatcherProvider: DispatcherProvider,
    private val offlineTransactionPayloadEncoder: OfflineTransactionPayloadEncoder,
    private val offlineSignedTransactionRepository: OfflineSignedTransactionRepository,
    private val numberFormatter: IAppNumberFormatter,
) : BaseSendViewModel<SendUiState>(wallet, adapterManager), OfflineSignCapableViewModel {
    data class OfflineSignResult(
        val signedTransaction: SignedOfflineMoneroTransaction,
        val confirmationData: SendConfirmationData,
    )

    private val pendingRegistrar: PendingTransactionRegistrar by inject(PendingTransactionRegistrar::class.java)

    val blockchainType = wallet.token.blockchainType
    val feeTokenMaxAllowedDecimals = sendToken.decimals
    override val feeCoinMaxAllowedDecimals get() = feeTokenMaxAllowedDecimals
    val fiatMaxAllowedDecimals = SharedAppConfig.fiatDecimal

    @Suppress("UNCHECKED_CAST")
    private val offlineSignAdapter = adapter as? OfflineTransactionAdapter<SignedOfflineMoneroTransaction>
    override val offlineSigningController: OfflineSigningController<OfflineSignResult> by lazy {
        OfflineSigningController(
            scope = viewModelScope,
            dispatcherProvider = dispatcherProvider,
            payloadEncoder = offlineTransactionPayloadEncoder,
            repository = offlineSignedTransactionRepository,
            cautionFactory = ::createCaution,
            isSilentCancellation = { false },
        )
    }

    private var amountState = amountService.stateFlow.value
    private var addressState = addressService.stateFlow.value

    // Monero needs the daemon (ring decoys) to BUILD the transaction, so build+sign it up front while
    // online and cache it to be returned when signing offline. Rebuilt only when the inputs change.
    private var offlineSignJob: Job? = null
    private var offlineSignResult: OfflineSignResult? = null
    private var preparedRequest: OfflineMoneroSignRequest? = null
    private var offlineSignError: Throwable? = null

    override var coinRate by mutableStateOf(xRateService.getRate(sendToken.coin.uid))
        private set
    var feeCoinRate by mutableStateOf(xRateService.getRate(sendToken.coin.uid))
        private set

    var memo by mutableStateOf<String?>(null)
        private set
    var feeInProgress by mutableStateOf<Boolean>(false)
        private set
    var fee by mutableStateOf<BigDecimal?>(null)
        private set

    var cautions by mutableStateOf<List<CautionViewItem>>(emptyList())
        private set

    var moneroAwaiting by mutableStateOf<MoneroAwaitingInfo?>(null)
        private set

    val moneroAwaitingAmounts: MoneroAwaitingAmounts?
        get() = moneroAwaiting?.formatAmounts(numberFormatter, wallet.coin.code, coinMaxAllowedDecimals)

    private val decimalAmount: BigDecimal
        get() = amountState.amount ?: throw LocalizedException(Res.string.send_error_amount_unavailable)

    private val destinationAddress: Address
        get() = addressState.address ?: throw LocalizedException(Res.string.send_error_address_unavailable)

    override val offlineSignSupported =
        offlineSignAdapter != null &&
            !wallet.account.isWatchAccount &&
            wallet.account.type !is AccountType.HardwareDevice

    init {
        amountService.stateFlow.collectWith(viewModelScope) {
            handleUpdatedAmountState(it)
            recalculateFee()
        }
        addressService.stateFlow.collectWith(viewModelScope) {
            handleUpdatedAddressState(it)
            recalculateFee()
        }
        adapter.balanceUpdatedFlow.collectWith(viewModelScope) {
            updateAvailableBalance()
        }
        viewModelScope.launch {
            adapter.balanceUpdatedFlow.onStart { emit(Unit) }.collectLatest { refreshMoneroAwaiting() }
        }
        // The base class updates balanceHidden without re-emitting, so a caution built before hiding stays unmasked.
        viewModelScope.launch {
            snapshotFlow { balanceHidden }.drop(1).collect { emitState() }
        }
        xRateService.getRateFlow(sendToken.coin.uid).collectWith(viewModelScope) {
            coinRate = it
        }
        xRateService.getRateFlow(sendToken.coin.uid).collectWith(viewModelScope) {
            feeCoinRate = it
        }
        // Reconnecting must re-prepare the offline transaction even if the inputs did not change,
        // otherwise the "prepare online, then sign offline" instruction never takes effect.
        isConnectedFlow.collectWith(viewModelScope) { connected ->
            // StateFlow only re-emits on a real transition, so a reconnect drives a fresh prepare;
            // prepareOfflineSignedTransaction cancels any in-flight (superseded) build safely.
            if (connected && offlineSignResult == null) {
                prepareOfflineSignedTransaction()
            }
        }
        viewModelScope.launch {
            addressService.setAddress(address)
        }
    }

    override fun createState(): SendUiState {
        val poison = isAddressSuspicious(addressState.address?.hex)
        return SendUiState(
            availableBalance = amountState.availableBalance,
            addressError = addressState.addressError,
            amountCaution = amountCaution(),
            canBeSend = amountState.canBeSend && addressState.canBeSend && (!poison || riskAccepted),
            showAddressInput = showAddressInput,
            address = addressState.address,
            cautions = cautions,
            isPoisonAddress = poison,
            riskAccepted = riskAccepted,
        )
    }

    private fun amountCaution(): HSCaution? {
        val caution = amountState.amountCaution
        if (caution !is SendErrorInsufficientBalance) return caution
        val awaiting = moneroAwaiting ?: return caution
        val amount = amountState.amount ?: return caution
        if (amount <= awaiting.available) return caution

        val amounts = awaiting.formatAmounts(numberFormatter, wallet.coin.code, coinMaxAllowedDecimals)
        return HSCaution(
            TranslatableString.ResString(
                Res.string.monero_send_insufficient_awaiting,
                amounts.available.orHide(balanceHidden),
                amounts.awaiting.orHide(balanceHidden),
            )
        )
    }

    private suspend fun refreshMoneroAwaiting() {
        val balanceData = adapterManager.getAdjustedBalanceDataForToken(wallet.token)
        moneroAwaiting = balanceData?.let { adapter.awaitingInfo(it, dispatcherProvider.io) }
        emitState()
    }

    fun onEnterAmount(amount: BigDecimal?) {
        amountService.setAmount(amount)
    }

    fun onEnterAddress(address: Address?) {
        resetRiskAccepted()
        addressService.setAddress(address)
    }

    override fun getConfirmationData(): SendConfirmationData {
        val address = destinationAddress
        val contact = contactsRepo.getContactsFiltered(
            blockchainType,
            addressQuery = address.hex
        ).firstOrNull()
        return SendConfirmationData(
            amount = decimalAmount,
            fee = offlineSignResult?.signedTransaction?.fee ?: fee,
            address = address,
            contact = contact,
            coin = wallet.coin,
            feeCoin = sendToken.coin,
            memo = memo,
        )
    }

    fun onEnterMemo(memoNew: String) {
        memo = memoNew.ifBlank { null }
        recalculateFee()
    }

    fun onClickSend() {
        if (!startSending()) return
        viewModelScope.launch { send() }
    }

    // The confirmed payment goes through, and its row is settled, even if the screen is left.
    private suspend fun send() = withContext(NonCancellable + dispatcherProvider.io) {
        if (!hasConnection()) {
            sendResult = SendResult.Failed(createCaution(UnknownHostException()))
            return@withContext
        }

        var pendingTxId: String? = null
        try {
            val address = destinationAddress
            val amount = decimalAmount
            // The form stays editable while the draft is saved.
            val memo = memo
            val fee = adapter.estimateFee(amount, address.hex, memo)
            val totalAmount =
                (if (sendToken.type == TokenType.Native) amount else BigDecimal.ZERO) + fee

            val availableBalance = availableBalanceToSend()
            if (totalAmount > availableBalance)
                throw EvmError.InsufficientBalanceWithFee

            pendingTxId = pendingRegistrar.register(pendingDraft(amount, fee, address, memo))
            val txId = adapter.send(amount, address.hex, memo)
            pendingRegistrar.updateTxId(pendingTxId, txId)
            locallyCreatedTransactionRepository.markCreated(wallet, txId)

            rememberRecipient(address)
            sendResult = SendResult.Sent(txId)
        } catch (e: TransactionMaybeSentException) {
            pendingRegistrar.settleFailed(pendingTxId, e)
            onMaybeSent(e)
        } catch (e: Throwable) {
            pendingRegistrar.settleFailed(pendingTxId, e)
            sendResult = if (e.isHardwareWalletCancelled()) {
                null
            } else {
                SendResult.Failed(createCaution(e))
            }
        }
    }

    private fun pendingDraft(
        amount: BigDecimal,
        fee: BigDecimal,
        address: Address,
        memo: String?,
    ) = PendingTransactionDraft(
        wallet = wallet,
        token = sendToken,
        amount = amount,
        fee = fee,
        sdkBalanceAtCreation = adapter.balanceData.available,
        fromAddress = "",
        toAddress = address.hex,
        memo = memo,
    )

    private fun updateAvailableBalance() {
        amountService.updateAvailableBalance(availableBalanceToSend())
    }

    private fun availableBalanceToSend(): BigDecimal =
        adapterManager.getMaxSendableBalance(wallet, adapter.maxSpendableBalance)

    fun hasConnection(): Boolean {
        return connectivityManager.isConnected.value
    }

    override fun onClickSignOffline(format: OfflineTransactionFormat) {
        offlineSigningController.sign(
            format = format,
            producer = ::signedOfflineTransaction,
            draftBuilder = ::offlineSignedTransactionDraft,
        )
    }

    private fun currentSignRequest(): OfflineMoneroSignRequest? {
        if (!offlineSignSupported) return null
        val amount = amountState.amount ?: return null
        if (amount <= BigDecimal.ZERO) return null
        val address = addressState.address ?: return null
        return OfflineMoneroSignRequest(amount, address.hex, memo)
    }

    private fun keepsPreparation(request: OfflineMoneroSignRequest?): Boolean {
        if (request == null || request != preparedRequest) return false
        if (offlineSignResult != null || offlineSignJob?.isActive == true) return true
        // Preserve a failed attempt offline so signing reports its cause;
        // release it after reconnect so the next emission retries.
        return offlineSignError != null && !hasConnection()
    }

    // Reactively build+sign while online (needs the daemon for ring decoys) so an offline sign just
    // returns the cached result. A Monero tx has no expiration, so only an input change invalidates it.
    private fun prepareOfflineSignedTransaction() {
        val request = currentSignRequest()
        if (keepsPreparation(request)) return
        discardPreparedTransaction()
        if (request == null || !hasConnection()) return
        preparedRequest = request
        offlineSignJob = viewModelScope.launch {
            delay(OFFLINE_BUILD_DEBOUNCE_MS)
            var error: Throwable? = null
            val result = try {
                buildOfflineSignedTransaction(request)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                error = e
                null
            }
            // cancel() is cooperative: a superseded build must not overwrite a newer result.
            ensureActive()
            offlineSignResult = result
            offlineSignError = error
        }
    }

    private fun discardPreparedTransaction() {
        offlineSignJob?.cancel()
        offlineSignJob = null
        offlineSignResult = null
        offlineSignError = null
        preparedRequest = null
    }

    private suspend fun buildOfflineSignedTransaction(request: OfflineMoneroSignRequest): OfflineSignResult {
        val signingAdapter = offlineSignAdapter
            ?: throw LocalizedException(Res.string.offline_broadcast_unsupported_blockchain)
        return OfflineSignResult(
            signedTransaction = signingAdapter.signOffline(request),
            confirmationData = getConfirmationData(),
        )
    }

    private suspend fun signedOfflineTransaction(): OfflineSignResult {
        offlineSignJob?.join()
        offlineSignResult?.let { return it }
        throw offlineSignError ?: LocalizedException(Res.string.offline_transaction_anchor_required)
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
        )
    }

    private fun recalculateFee() {
        prepareOfflineSignedTransaction()
        val address = addressState.address?.hex
        val amount = amountState.amount
        if (address == null || amount == null || amount == BigDecimal.ZERO) {
            cautions = emptyList()
            return
        }

        feeInProgress = true
        viewModelScope.launch(dispatcherProvider.default + CoroutineExceptionHandler { _, error ->
            fee = null
            cautions = if (error.isHardwareWalletCancelled()) {
                emptyList()
            } else {
                listOf(createCaution(error).toCautionViewItem())
            }
            feeInProgress = false
        }) {
            fee = adapter.estimateFee(amount, address, memo)
            cautions = emptyList()
            feeInProgress = false
        }
    }

    private fun createCaution(error: Throwable) = ledgerErrorMessageOrNull(error)?.let {
        HSCaution(TranslatableString.PlainString(it))
    } ?: when (error) {
        is UnknownHostException -> HSCaution(TranslatableString.ResString(Res.string.Hud_Text_NoInternet))
        is LocalizedException -> HSCaution(TranslatableString.ResString(error.errorTextRes))
        is HardwareWalletOperationException ->
            HSCaution(TranslatableString.ResString(error.userMessageRes()))
        is EvmError.InsufficientBalanceWithFee -> SendErrorInsufficientBalance(
            sendToken.coin.code, amountState.availableBalance.toPlainString()
        )

        else -> HSCaution(
            TranslatableString.PlainString(
                error.cause?.message ?: error.message ?: ""
            )
        )
    }

    private fun handleUpdatedAmountState(amountState: SendAmountService.State) {
        this.amountState = amountState

        emitState()
    }

    private fun handleUpdatedAddressState(addressState: SendMoneroAddressService.State) {
        this.addressState = addressState

        emitState()
    }

}

private const val OFFLINE_BUILD_DEBOUNCE_MS = 600L
