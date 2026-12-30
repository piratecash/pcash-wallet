package cash.p.terminal.modules.send.solana

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewModelScope
import cash.p.terminal.resources.Error
import cash.p.terminal.resources.Hud_Text_NoInternet
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Swap_ErrorInsufficientBalance
import cash.p.terminal.resources.send_error_address_unavailable
import cash.p.terminal.resources.send_error_amount_unavailable
import io.horizontalsystems.core.collectWith
import cash.p.terminal.modules.send.hardwareWalletCaution
import cash.p.terminal.modules.send.isHardwareWalletCancelled
import cash.p.terminal.core.EvmError
import cash.p.terminal.core.HSCaution
import cash.p.terminal.core.ISendSolanaAdapter
import cash.p.terminal.core.LocalizedException
import cash.p.terminal.core.OfflineSolanaSignRequest
import cash.p.terminal.core.OfflineTransactionAdapter
import cash.p.terminal.core.SignedOfflineSolanaTransaction
import cash.p.terminal.core.TransactionMaybeSentException
import cash.p.terminal.core.adapters.SplAdapter
import cash.p.terminal.manager.IConnectivityManager
import cash.p.terminal.core.managers.OfflineSignedTransactionRepository
import cash.p.terminal.core.managers.OfflineTransactionPayloadEncoder
import cash.p.terminal.core.managers.PendingTransactionRegistrar
import cash.p.terminal.core.managers.RecentAddressManager
import cash.p.terminal.core.managers.settleFailed
import cash.p.terminal.core.providers.SharedAppConfig
import cash.p.terminal.entities.Address
import cash.p.terminal.entities.OfflineSignedTransactionDraft
import cash.p.terminal.entities.OfflineSolanaRetryMetadata
import cash.p.terminal.entities.PendingTransactionDraft
import cash.p.terminal.modules.amount.SendAmountService
import cash.p.terminal.modules.contacts.ContactsRepository
import cash.p.terminal.modules.send.SendConfirmationData
import cash.p.terminal.modules.send.SendErrorInsufficientBalance
import cash.p.terminal.modules.send.SendResult
import cash.p.terminal.modules.send.TokenFeeStatus
import cash.p.terminal.modules.send.tokenFeeStatus
import cash.p.terminal.modules.xrate.XRateService
import cash.p.terminal.modules.send.offline.OfflineSignCapableViewModel
import cash.p.terminal.modules.send.offline.OfflineSigningController
import cash.p.terminal.modules.send.offline.OfflineTransactionFormat
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.modules.send.BaseSendViewModel
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.solanakit.SolanaKit
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import co.touchlab.kermit.Logger
import java.math.BigDecimal
import java.net.UnknownHostException
import kotlin.getValue

private val logger = Logger.withTag("SendSolanaViewModel")

@Suppress("LongParameterList")
class SendSolanaViewModel(
    wallet: Wallet,
    private val sendToken: Token,
    override val feeToken: Token,
    val solBalance: BigDecimal,
    val adapter: ISendSolanaAdapter,
    xRateService: XRateService,
    private val amountService: SendAmountService,
    private val addressService: SendSolanaAddressService,
    override val coinMaxAllowedDecimals: Int,
    private val showAddressInput: Boolean,
    address: Address?,
    private val contactsRepo: ContactsRepository,
    private val connectivityManager: IConnectivityManager,
    private val pendingRegistrar: PendingTransactionRegistrar,
    private val adapterManager: IAdapterManager,
    private val dispatcherProvider: DispatcherProvider,
    private val recentAddressManager: RecentAddressManager,
    private val offlineTransactionPayloadEncoder: OfflineTransactionPayloadEncoder,
    private val offlineSignedTransactionRepository: OfflineSignedTransactionRepository,
) : BaseSendViewModel<SendSolanaModule.SendUiState>(wallet, adapterManager), OfflineSignCapableViewModel {
    data class OfflineSignResult(
        val signedTransaction: SignedOfflineSolanaTransaction,
        val confirmationData: SendConfirmationData,
    )

    val blockchainType = wallet.token.blockchainType
    val feeTokenMaxAllowedDecimals = feeToken.decimals
    override val feeCoinMaxAllowedDecimals get() = feeTokenMaxAllowedDecimals
    val fiatMaxAllowedDecimals = SharedAppConfig.fiatDecimal

    @Suppress("UNCHECKED_CAST")
    private val offlineSignAdapter = adapter as? OfflineTransactionAdapter<SignedOfflineSolanaTransaction>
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

    override var coinRate by mutableStateOf(xRateService.getRate(sendToken.coin.uid))
        private set
    var feeCoinRate by mutableStateOf(xRateService.getRate(feeToken.coin.uid))
        private set
    private val decimalAmount: BigDecimal
        get() = amountState.amount ?: throw LocalizedException(Res.string.send_error_amount_unavailable)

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
    }

    override fun createState(): SendSolanaModule.SendUiState {
        val poison = isAddressSuspicious(addressState.address?.hex)
        val feeStatus = tokenTransferFeeStatus()
        return SendSolanaModule.SendUiState(
            availableBalance = amountState.availableBalance,
            amountCaution = amountState.amountCaution,
            addressError = addressState.addressError,
            canBeSend = amountState.canBeSend && addressState.canBeSend && (!poison || riskAccepted) &&
                feeStatus != TokenFeeStatus.CertainlyShort,
            insufficientFeeBalance = feeStatus == TokenFeeStatus.CertainlyShort,
            feeBalanceRequired = SplAdapter.TRANSFER_REQUIRED_BALANCE.takeIf { feeStatus == TokenFeeStatus.MaybeShort },
            showAddressInput = showAddressInput,
            address = addressState.address,
            isPoisonAddress = poison,
            riskAccepted = riskAccepted,
        )
    }

    // Native SOL is checked against the amount in send(); a token transfer pays only SOL fees and rent.
    private fun tokenTransferFeeStatus(): TokenFeeStatus =
        if (sendToken.type == TokenType.Native) {
            TokenFeeStatus.Sufficient
        } else {
            tokenFeeStatus(
                transferAlwaysCostsNative = true,
                nativeBalance = feeCoinBalance,
                nativeBalanceLoaded = feeCoinBalanceLoaded,
                fee = SolanaKit.fee,
                requiredBalance = SplAdapter.TRANSFER_REQUIRED_BALANCE,
            )
        }

    // The confirmation can stay open while another transaction spends either balance.
    private fun checkBalancesAtSend() {
        if (sendToken.type == TokenType.Native) {
            if (decimalAmount + SolanaKit.fee > availableSolBalance()) throw EvmError.InsufficientBalanceWithFee
            return
        }
        val available = adapterManager.getAdjustedBalanceData(wallet)?.available
        if (available != null && decimalAmount > available) {
            throw LocalizedException(Res.string.Swap_ErrorInsufficientBalance)
        }
        refreshFeeCoinBalance(feeToken)
        if (tokenTransferFeeStatus() == TokenFeeStatus.CertainlyShort) {
            throw EvmError.InsufficientBalanceWithFee
        }
    }

    fun onEnterAmount(amount: BigDecimal?) {
        amountService.setAmount(amount)
    }

    fun onEnterAddress(address: Address?) {
        resetRiskAccepted()
        addressService.setAddress(address)
    }

    override fun getConfirmationData(): SendConfirmationData {
        val address = addressState.address
            ?: throw LocalizedException(Res.string.send_error_address_unavailable)
        val contact = contactsRepo.getContactsFiltered(
            blockchainType,
            addressQuery = address.hex
        ).firstOrNull()
        return SendConfirmationData(
            amount = decimalAmount,
            fee = SolanaKit.fee,
            address = address,
            contact = contact,
            coin = wallet.coin,
            feeCoin = feeToken.coin,
            memo = null
        )
    }

    fun onClickSend() {
        if (!startSending()) return
        viewModelScope.launch {
            send()
        }
    }

    override fun onClickSignOffline(format: OfflineTransactionFormat) {
        offlineSigningController.sign(
            format = format,
            producer = ::signedOfflineTransaction,
            draftBuilder = ::offlineSignedTransactionDraft,
        )
    }

    private fun availableSolBalance(): BigDecimal = if (sendToken.type == TokenType.Native) {
        adapterManager.getAdjustedBalanceData(wallet)?.available ?: solBalance
    } else {
        feeCoinBalance ?: BigDecimal.ZERO
    }

    fun hasConnection(): Boolean {
        return connectivityManager.isConnected.value
    }

    // The confirmed payment goes through, and its row is settled, even if the screen is left.
    private suspend fun send() = withContext(NonCancellable + dispatcherProvider.io) {
        if (!hasConnection()) {
            sendResult = SendResult.Failed(createCaution(UnknownHostException()))
            return@withContext
        }

        var pendingTxId: String? = null
        try {
            val address = addressState.address
                ?: throw LocalizedException(Res.string.send_error_address_unavailable)
            val solanaAddress = addressState.solanaAddress
                ?: throw LocalizedException(Res.string.send_error_address_unavailable)

            // The form stays editable while the draft is saved.
            val amount = decimalAmount

            checkBalancesAtSend()

            // 1. Create pending transaction draft BEFORE sending
            val sdkBalance = adapterManager.getBalanceAdapterForWallet(wallet)
                ?.balanceData?.available ?: solBalance
            val draft = PendingTransactionDraft(
                wallet = wallet,
                token = sendToken,
                amount = amount,
                fee = SolanaKit.fee,
                sdkBalanceAtCreation = sdkBalance,
                fromAddress = "",
                toAddress = address.hex
            )

            // 2. Register pending transaction
            pendingTxId = pendingRegistrar.register(draft)

            // 3. Broadcast transaction
            val transaction = adapter.send(amount, solanaAddress)
            pendingRegistrar.updateTxId(pendingTxId, transaction.transaction.hash)

            rememberRecipient(address, recentAddressManager)
            sendResult = SendResult.Sent()
        } catch (e: TransactionMaybeSentException) {
            pendingRegistrar.settleFailed(pendingTxId, e)
            onMaybeSent(e)
        } catch (e: Throwable) {
            pendingRegistrar.settleFailed(pendingTxId, e)
            if (e.isHardwareWalletCancelled()) {
                sendResult = null
                logger.i { "user cancelled" }
                return@withContext
            }
            sendResult = SendResult.Failed(createCaution(e))
        }
    }

    private suspend fun signedOfflineTransaction(): OfflineSignResult {
        val confirmationData = getConfirmationData()
        val signingAdapter = offlineSignAdapter ?: throw LocalizedException(Res.string.Error)
        return OfflineSignResult(
            signedTransaction = signingAdapter.signOffline(
                OfflineSolanaSignRequest(
                    amount = confirmationData.amount,
                    address = confirmationData.address.hex,
                )
            ),
            confirmationData = confirmationData,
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
            feeToken = feeToken,
            solanaRetryMetadata = OfflineSolanaRetryMetadata(
                blockHash = signed.blockHash,
                lastValidBlockHeight = signed.lastValidBlockHeight,
            ),
        )
    }

    private fun createCaution(error: Throwable) = error.hardwareWalletCaution() ?: when (error) {
        is UnknownHostException -> HSCaution(TranslatableString.ResString(Res.string.Hud_Text_NoInternet))
        is LocalizedException -> HSCaution(TranslatableString.ResString(error.errorTextRes, *error.formatArgs))
        is EvmError.InsufficientBalanceWithFee -> SendErrorInsufficientBalance(
            feeToken.coin.code, availableSolBalance().toPlainString()
        )

        else -> HSCaution(TranslatableString.PlainString(error.cause?.message ?: error.message ?: ""))
    }

    private fun handleUpdatedAmountState(amountState: SendAmountService.State) {
        this.amountState = amountState

        emitState()
    }

    private fun handleUpdatedAddressState(addressState: SendSolanaAddressService.State) {
        this.addressState = addressState

        emitState()
    }

}
