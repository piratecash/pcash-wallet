package cash.p.terminal.modules.send.ton

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewModelScope
import cash.p.terminal.resources.Hud_Text_NoInternet
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.not_enough_ton_for_fee
import cash.p.terminal.resources.offline_broadcast_unsupported_blockchain
import cash.p.terminal.resources.send_error_address_unavailable
import cash.p.terminal.resources.send_error_amount_unavailable
import cash.p.terminal.resources.send_error_fee_rate_unavailable
import io.horizontalsystems.core.logger.AppLogger
import cash.p.terminal.core.HSCaution
import cash.p.terminal.core.ISendTonAdapter
import cash.p.terminal.core.LocalizedException
import cash.p.terminal.core.OfflineTransactionAdapter
import cash.p.terminal.core.SignedOfflineTonTransaction
import cash.p.terminal.core.TransactionMaybeSentException
import cash.p.terminal.core.managers.OfflineSignedTransactionRepository
import cash.p.terminal.core.managers.OfflineTransactionPayloadEncoder
import cash.p.terminal.core.managers.PendingTransactionRegistrar
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.core.managers.RecentAddressManager
import cash.p.terminal.core.managers.settleFailed
import cash.p.terminal.core.providers.SharedAppConfig
import cash.p.terminal.modules.send.BaseSendViewModel
import cash.p.terminal.entities.Address
import cash.p.terminal.entities.OfflineSignedTransactionDraft
import cash.p.terminal.entities.OfflineTonRetryMetadata
import cash.p.terminal.entities.PendingTransactionDraft
import cash.p.terminal.modules.contacts.ContactsRepository
import cash.p.terminal.modules.send.SendConfirmationData
import cash.p.terminal.modules.send.SendResult
import cash.p.terminal.modules.send.isHardwareWalletCancelled
import cash.p.terminal.modules.send.hardwareWalletCaution
import cash.p.terminal.modules.send.offline.OfflineSignCapableViewModel
import cash.p.terminal.modules.send.offline.OfflineSigningController
import cash.p.terminal.modules.send.offline.OfflineTransactionFormat
import cash.p.terminal.modules.xrate.XRateService
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import io.horizontalsystems.core.DispatcherProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.net.UnknownHostException

@Suppress("LongParameterList")
class SendTonViewModel(
    wallet: Wallet,
    private val sendToken: Token,
    override val feeToken: Token,
    val adapter: ISendTonAdapter,
    private val xRateService: XRateService,
    private val amountService: SendTonAmountService,
    private val addressService: SendTonAddressService,
    private val feeService: SendTonFeeService,
    override val coinMaxAllowedDecimals: Int,
    private val contactsRepo: ContactsRepository,
    private val showAddressInput: Boolean,
    address: Address?,
    private val pendingRegistrar: PendingTransactionRegistrar,
    private val adapterManager: IAdapterManager,
    private val dispatcherProvider: DispatcherProvider,
    private val recentAddressManager: RecentAddressManager,
    private val offlineTransactionPayloadEncoder: OfflineTransactionPayloadEncoder,
    private val offlineSignedTransactionRepository: OfflineSignedTransactionRepository,
    private val anchorService: TonOfflineAnchorService,
) : BaseSendViewModel<SendTonUiState>(wallet, adapterManager), OfflineSignCapableViewModel {
    data class OfflineSignResult(
        val signedTransaction: SignedOfflineTonTransaction,
        val confirmationData: SendConfirmationData,
    )

    val blockchainType = wallet.token.blockchainType
    val feeTokenMaxAllowedDecimals = feeToken.decimals
    override val feeCoinMaxAllowedDecimals get() = feeTokenMaxAllowedDecimals
    val fiatMaxAllowedDecimals = SharedAppConfig.fiatDecimal

    @Suppress("UNCHECKED_CAST")
    private val offlineSignAdapter = adapter as? OfflineTransactionAdapter<SignedOfflineTonTransaction>
    override val offlineSigningController: OfflineSigningController<OfflineSignResult> by lazy {
        OfflineSigningController(
            scope = viewModelScope,
            dispatcherProvider = dispatcherProvider,
            payloadEncoder = offlineTransactionPayloadEncoder,
            repository = offlineSignedTransactionRepository,
            cautionFactory = ::createCaution,
            isSilentCancellation = { it.isHardwareWalletCancelled() },
        )
    }

    private var amountState = amountService.stateFlow.value
    private var addressState = addressService.stateFlow.value
    private var feeState = feeService.stateFlow.value
    private var memo: String? = null
    private val commentKeyService = TonRecipientCommentKeyService(adapter, viewModelScope, dispatcherProvider)

    // The fee service keeps the previous success while it debounces new inputs.
    private val currentQuote: TonFeeQuote?
        get() {
            val amount = amountState.amount ?: return null
            val address = addressState.tonAddress ?: return null
            return commentKeyService.matchingQuote(feeState.quote, amount, address, memo)
        }

    val memoEncrypted: Boolean
        get() = currentQuote?.encryptFor != null

    override var coinRate by mutableStateOf(xRateService.getRate(sendToken.coin.uid))
        private set
    var feeCoinRate by mutableStateOf(xRateService.getRate(feeToken.coin.uid))
        private set

    override val offlineSignSupported = offlineSignAdapter != null && !wallet.account.isWatchAccount

    private val decimalAmount: BigDecimal
        get() = amountState.amount ?: throw LocalizedException(Res.string.send_error_amount_unavailable)

    private val destinationAddress: Address
        get() = addressState.address ?: throw LocalizedException(Res.string.send_error_address_unavailable)

    private val destinationTonAddress
        get() = addressState.tonAddress ?: throw LocalizedException(Res.string.send_error_address_unavailable)

    override fun getEstimatedFee(): BigDecimal? = (feeState.feeStatus as? FeeStatus.Success)?.fee
    override fun onSendRequested() = onClickSend()

    private val logger: AppLogger = AppLogger("send-ton")

    // Single collector serializes anchor refreshes; DROP_OLDEST coalesces bursts.
    private val anchorRefreshRequests = MutableSharedFlow<Unit>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    init {
        addCloseable(feeService)

        if (offlineSignSupported) {
            viewModelScope.launch {
                anchorRefreshRequests.collect {
                    anchorService.refreshAnchor { isConnectedFlow.value }
                }
            }
            viewModelScope.launch {
                isConnectedFlow.collect { connected ->
                    if (connected) anchorRefreshRequests.tryEmit(Unit)
                }
            }
        }

        viewModelScope.launch(dispatcherProvider.default) {
            amountService.stateFlow.collect {
                handleUpdatedAmountState(it)
            }
        }
        viewModelScope.launch(dispatcherProvider.default) {
            // One collector, so a key result and an address change never race on the fee inputs.
            combine(addressService.stateFlow, commentKeyService.stateFlow) { address, _ -> address }.collect {
                handleUpdatedAddressState(it)
            }
        }
        viewModelScope.launch(dispatcherProvider.default) {
            feeService.stateFlow.collect {
                handleUpdatedFeeState(it)
            }
        }
        viewModelScope.launch(dispatcherProvider.default) {
            xRateService.getRateFlow(sendToken.coin.uid).collect {
                coinRate = it
            }
        }
        viewModelScope.launch(dispatcherProvider.default) {
            xRateService.getRateFlow(feeToken.coin.uid).collect {
                feeCoinRate = it
            }
        }

        addressService.setAddress(address)
    }

    override fun createState(): SendTonUiState {
        val poison = isAddressSuspicious(addressState.address?.hex)
        return SendTonUiState(
            availableBalance = amountState.availableBalance,
            amountCaution = amountState.amountCaution
                ?: if (feeState.feeStatus is FeeStatus.NoEnoughBalance) {
                    HSCaution(
                        TranslatableString.ResString(
                            Res.string.not_enough_ton_for_fee,
                            amountState.availableBalance?.toPlainString() ?: "0"
                        ),
                        HSCaution.Type.Error
                    )
                } else {
                    null
                },
            addressError = addressState.addressError,
            canBeSend = (feeState.feeStatus is FeeStatus.Success) && currentQuote != null &&
                    amountState.canBeSend && addressState.canBeSend && (!poison || riskAccepted),
            showAddressInput = showAddressInput,
            fee = (feeState.feeStatus as? FeeStatus.Success)?.fee,
            requiredTon = (feeState.feeStatus as? FeeStatus.Success)?.requiredTon,
            feeInProgress = feeState.inProgress,
            address = addressState.address,
            isPoisonAddress = poison,
            riskAccepted = riskAccepted,
            encryptComment = commentKeyService.uiState,
        )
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
            fee = (feeState.feeStatus as? FeeStatus.Success)?.fee,
            address = address,
            contact = contact,
            coin = wallet.coin,
            feeCoin = feeToken.coin,
            memo = memo,
        )
    }

    private fun onClickSend() {
        logger.info("click send button")
        if (!startSending()) return

        viewModelScope.launch {
            send()
        }
    }

    fun onEnterMemo(memo: String) {
        viewModelScope.launch(dispatcherProvider.default) {
            val normalized = memo.ifBlank { null }
            this@SendTonViewModel.memo = normalized
            amountService.setMemo(normalized)
            feeService.setMemo(normalized)
            commentKeyService.syncFeeRecipient(feeService, addressState.tonAddress, normalized)
        }
    }

    fun onEncryptCommentChange(enabled: Boolean) {
        commentKeyService.setEncrypt(enabled)
    }

    fun onRetryEncryptCommentCheck() {
        commentKeyService.retry()
    }

    override fun onClickSignOffline(format: OfflineTransactionFormat) {
        offlineSigningController.sign(
            format = format,
            producer = ::signedOfflineTransaction,
            draftBuilder = ::offlineSignedTransactionDraft,
        )
    }

    // The confirmed payment goes through, and its row is settled, even if the screen is left.
    private suspend fun send() = withContext(NonCancellable + dispatcherProvider.io) {
        var pendingTxId: String? = null
        try {
            logger.info("sending tx")
            val quote = currentQuote ?: throw LocalizedException(Res.string.send_error_fee_rate_unavailable)
            // The form stays editable while the payment is checked.
            val recipient = destinationAddress

            val sdkBalance = adapterManager.getBalanceAdapterForWallet(wallet)
                ?.balanceData?.available ?: amountState.availableBalance ?: error("Balance unavailable")
            val draft = PendingTransactionDraft(
                wallet = wallet,
                token = sendToken,
                amount = decimalAmount,
                fee = (feeState.feeStatus as? FeeStatus.Success)?.fee,
                sdkBalanceAtCreation = sdkBalance,
                fromAddress = "",  // TON doesn't require from address
                toAddress = recipient.hex,
                // An encrypted comment is never stored in plain text.
                memo = quote.memo.takeIf { quote.encryptFor == null },
            )

            val message = adapter.sign(decimalAmount, destinationTonAddress, quote.memo, quote.encryptFor)
            pendingTxId = pendingRegistrar.register(draft.copy(txHash = message.messageHash))

            adapter.send(message)

            rememberRecipient(recipient, recentAddressManager)
            sendResult = SendResult.Sent()
            logger.info("success")
        } catch (e: TransactionMaybeSentException) {
            pendingRegistrar.settleFailed(pendingTxId, e)
            onMaybeSent(e)
        } catch (e: Throwable) {
            pendingRegistrar.settleFailed(pendingTxId, e)
            if (e.isHardwareWalletCancelled()) {
                sendResult = null
                logger.info("user cancelled")
                return@withContext
            }
            sendResult = SendResult.Failed(createCaution(e))
            logger.warning("failed", e)
        }
    }

    private suspend fun signedOfflineTransaction(): OfflineSignResult {
        val confirmationData = getConfirmationData()
        val signingAdapter = offlineSignAdapter
            ?: throw LocalizedException(Res.string.offline_broadcast_unsupported_blockchain)
        // Hardware signing runs non-cancellably, so an abandoned attempt can outlive its
        // cancellation. The ownership captured here lets consumeAnchor atomically ignore
        // such a late finish — a replacement attempt owns the seqno by then.
        val ownership = anchorService.ownershipGeneration
        val quote = currentQuote
        val request = anchorService.buildSignRequest(
            amount = confirmationData.amount,
            address = destinationTonAddress,
            memo = confirmationData.memo,
            encryptFor = quote?.encryptFor,
            quote = quote,
        )
        val signed = signingAdapter.signOffline(request)
        if (!anchorService.consumeAnchor(request.seqno, ownership)) {
            // Ownership was bumped mid-signing: the user abandoned this attempt and a
            // replacement may already own the seqno. Cancel instead of returning, or the
            // controller would persist the abandoned signature non-cancellably.
            throw CancellationException("Sign attempt abandoned")
        }
        anchorRefreshRequests.tryEmit(Unit)
        return OfflineSignResult(
            signedTransaction = signed,
            confirmationData = confirmationData,
        )
    }

    override fun resetOfflineSignState() {
        // Bump BEFORE cancelling: once bumped, the in-flight producer can no longer
        // burn the anchor, whatever instant its non-cancellable signing finishes at.
        anchorService.invalidateOwnership()
        super.resetOfflineSignState()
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
            feeToken = feeToken,
            tonRetryMetadata = OfflineTonRetryMetadata(
                validUntil = signed.validUntil,
                senderAddress = signed.senderAddress,
                seqno = signed.seqno,
            ),
        )
    }

    private fun createCaution(error: Throwable) = error.hardwareWalletCaution() ?: when (error) {
        is UnknownHostException -> HSCaution(TranslatableString.ResString(Res.string.Hud_Text_NoInternet))
        is LocalizedException -> HSCaution(TranslatableString.ResString(error.errorTextRes))
        else -> HSCaution(TranslatableString.PlainString(error.message ?: ""))
    }

    private fun handleUpdatedAmountState(amountState: SendTonAmountService.State) {
        this.amountState = amountState

        feeService.setAmount(amountState.amount)
        feeService.setMemo(amountState.memo)

        emitState()
    }

    private fun handleUpdatedAddressState(addressState: SendTonAddressService.State) {
        this.addressState = addressState

        commentKeyService.setAddress(addressState.tonAddress)
        commentKeyService.syncFeeRecipient(feeService, addressState.tonAddress, memo)

        emitState()
    }

    private fun handleUpdatedFeeState(feeState: SendTonFeeService.State) {
        this.feeState = feeState

        emitState()
    }

}

data class SendTonUiState(
    val availableBalance: BigDecimal?,
    val amountCaution: HSCaution?,
    val addressError: Throwable?,
    val canBeSend: Boolean,
    val showAddressInput: Boolean,
    val fee: BigDecimal?,
    val requiredTon: BigDecimal?,
    val feeInProgress: Boolean,
    val address: Address?,
    val isPoisonAddress: Boolean = false,
    val riskAccepted: Boolean = false,
    val encryptComment: EncryptCommentUiState? = null,
)
