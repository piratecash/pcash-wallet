package cash.p.terminal.modules.walletconnect.request.sendtransaction

import androidx.lifecycle.viewModelScope
import cash.p.terminal.core.OfflineEvmSignRequest
import cash.p.terminal.core.ethereum.CautionViewItem
import cash.p.terminal.core.ethereum.evmSendErrorMessage
import cash.p.terminal.core.hexToByteArray
import cash.p.terminal.core.managers.EvmKitWrapper
import cash.p.terminal.core.managers.PreparedEvmTransaction
import cash.p.terminal.core.toRawHexString
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionData
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionServiceState
import cash.p.terminal.modules.multiswap.sendtransaction.services.SendTransactionServiceEvm
import cash.p.terminal.modules.offline.OfflineOperationBlockedException
import cash.p.terminal.modules.multiswap.ui.DataField
import cash.p.terminal.modules.send.SendModule
import cash.p.terminal.modules.send.signingErrorText
import cash.p.terminal.modules.sendevmtransaction.SectionViewItem
import cash.p.terminal.modules.sendevmtransaction.SendEvmTransactionViewItemFactory
import cash.p.terminal.modules.sendevmtransaction.ValueType
import cash.p.terminal.modules.sendevmtransaction.ViewItem
import cash.p.terminal.modules.walletconnect.WCDelegate
import cash.p.terminal.modules.walletconnect.WCSessionManager
import cash.p.terminal.modules.walletconnect.WCSessionManager.RequestDataError
import cash.p.terminal.modules.walletconnect.handling
import cash.p.terminal.modules.walletconnect.request.WCChainData
import cash.p.terminal.modules.walletconnect.request.WCRequest
import cash.p.terminal.modules.walletconnect.request.isExpired
import cash.p.terminal.modules.walletconnect.request.sendtransaction.WCSentTransactionStatusProvider.Status
import cash.p.terminal.modules.walletconnect.storage.WCSentTransactionStorage
import cash.p.terminal.modules.walletconnect.storage.WalletConnectSentTransaction
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.WalletConnect_SignMessageRequest_dApp
import cash.p.terminal.wallet.Token
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.Translator
import io.horizontalsystems.core.ViewModelUiState
import io.horizontalsystems.ethereumkit.models.Address
import io.horizontalsystems.ethereumkit.models.GasPrice
import io.horizontalsystems.ethereumkit.models.TransactionData
import java.math.BigInteger
import kotlin.concurrent.Volatile
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

class WCSendEthereumTransactionRequestViewModel(
    private val sendEvmTransactionViewItemFactory: SendEvmTransactionViewItemFactory,
    transaction: WalletConnectTransaction,
    feeToken: Token,
    private val evmKitWrapper: EvmKitWrapper,
    private val request: WCRequest,
    private val sessionManager: WCSessionManager,
    private val sentTransactions: WCSentTransactionStorage,
    private val statusProvider: WCSentTransactionStatusProvider,
    private val dispatcherProvider: DispatcherProvider,
) : ViewModelUiState<WCSendEthereumTransactionRequestUiState>() {
    val sendTransactionService: SendTransactionServiceEvm = SendTransactionServiceEvm(
        token = feeToken,
        initialGasPrice = transaction.getGasPriceObj(),
        initialNonce = transaction.nonce,
        ignoreMevErrors = true,
        evmKitWrapper = evmKitWrapper,
        broadcastGuard = ::recordBeforeBroadcast,
    )

    private val transactionData = TransactionData(
        transaction.to,
        transaction.value,
        transaction.data
    )

    private val logger = Logger.withTag("WCSendEthereumTransaction")
    private var sendTransactionState: SendTransactionServiceState
    private var stage = WCSendStage.Checking
    private var inProgress = false
    private var expired = false
    private var errorText: String? = null

    /** Once it exists, this is the only transaction the request may put on the chain. */
    @Volatile
    private var sentTransaction: WalletConnectSentTransaction? = null

    init {
        sendTransactionState = sendTransactionService.stateFlow.value

        viewModelScope.launch {
            sendTransactionService.stateFlow.collect { transactionState ->
                sendTransactionState = transactionState
                emitState()
            }
        }

        viewModelScope.launch {
            showStoredStage()
            if (stage == WCSendStage.Ready) startEstimate()
        }
    }

    // The estimate describes a transaction that is still to be sent, not the recorded one.
    override fun createState() = WCSendEthereumTransactionRequestUiState(
        networkFee = sendTransactionState.networkFee.takeIf { sentTransaction == null },
        cautions = sendTransactionState.cautions.takeIf { sentTransaction == null }.orEmpty(),
        sendEnabled = sendTransactionState.sendable,
        transactionFields = sendTransactionState.fields.takeIf { sentTransaction == null }.orEmpty(),
        sectionViewItems = getSectionViewItems(),
        retryAvailable = sendTransactionState.retryAvailable,
        stage = stage,
        inProgress = inProgress,
        expired = expired,
        errorText = errorText,
    )

    private suspend fun startEstimate() {
        sendTransactionService.start(viewModelScope)
        sendTransactionService.setSendTransactionData(SendTransactionData.Evm(transactionData, null))
    }

    private suspend fun showStoredStage() {
        try {
            stage = withContext(dispatcherProvider.io) {
                loadSentTransaction()
                currentStage()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.w { "Failed to read the sent transaction: ${e::class.simpleName}" }
            errorText = e.evmSendErrorMessage()
        }
        emitState()
    }

    private fun loadSentTransaction() {
        sentTransaction = sentTransactions.find(request) ?: sentTransaction
    }

    private fun currentStage(): WCSendStage {
        val sent = sentTransaction
        return when {
            sent != null -> if (sent.broadcastAccepted) WCSendStage.AnswerNotDelivered else WCSendStage.StatusUnknown
            sentTransactions.isFromPreviousVersion(request) -> WCSendStage.Outdated
            else -> WCSendStage.Ready
        }
    }

    private fun getSectionViewItems(): List<SectionViewItem> {
        // The signed amount is smaller than the requested one when the fee is taken from it.
        val shownData = sentTransaction?.toTransactionData() ?: transactionData
        val items = sendEvmTransactionViewItemFactory.getItems(
            shownData,
            sendTransactionService.decorate(shownData)
        ) + SectionViewItem(
            buildList {
                add(
                    ViewItem.Value(
                        Translator.getString(Res.string.WalletConnect_SignMessageRequest_dApp),
                        request.sessionRequest.peerMetaData?.name.orEmpty(),
                        ValueType.Regular
                    )
                )

                val chain: WCChainData? = null // todo: need to implement it
                chain?.let {
                    add(
                        ViewItem.Value(
                            it.name,
                            it.address ?: "",
                            ValueType.Regular
                        )
                    )
                }
            }
        )

        return items
    }

    /** Sends the transaction and answers with its hash, or finishes what an earlier attempt has left undone. */
    fun submit() {
        if (inProgress || expired || !stage.canSubmit) return
        inProgress = true
        errorText = null
        emitState()

        viewModelScope.launch {
            try {
                withContext(dispatcherProvider.default) {
                    sessionManager.handling(request) { sendAndAnswer() }
                }
                stage = WCSendStage.Completed
            } catch (e: Throwable) {
                currentCoroutineContext().ensureActive()
                onSubmitFailed(e)
            }
            inProgress = false
            emitState()
        }
    }

    private suspend fun sendAndAnswer() {
        loadSentTransaction()
        if (sentTransaction?.broadcastAccepted != true) {
            send(sentTransaction)
            sentTransactions.setBroadcastAccepted(request)
            sentTransaction = sentTransaction?.copy(broadcastAccepted = true)
        }
        // Never the hash the node returned: it may belong to another transaction.
        answer(checkNotNull(sentTransaction).txHash)
    }

    private suspend fun send(recorded: WalletConnectSentTransaction?) {
        if (recorded == null) {
            sendTransactionService.send()
            return
        }
        sendTransactionService.requireOnline()
        when (statusProvider.getStatus(recorded, evmKitWrapper)) {
            Status.Sent -> Unit
            Status.NotSent -> sendTransactionService.resend(recorded.toSignRequest())
            Status.Unknown -> error("The transaction status is unknown")
        }
    }

    private fun recordBeforeBroadcast(prepared: PreparedEvmTransaction) {
        sessionManager.ensureRequestValid(request)
        val recorded = sentTransaction
        if (recorded == null) {
            sentTransaction = prepared.toSentTransaction(request).also(sentTransactions::insert)
        } else {
            check(prepared.hash == recorded.txHash) { "The signed transaction differs from the recorded one" }
        }
    }

    private suspend fun answer(transactionHash: String) = suspendCancellableCoroutine { continuation ->
        WCDelegate.respondPendingRequest(
            requestId = request.id,
            topic = request.topic,
            data = transactionHash,
            onSuccessResult = { continuation.resume(Unit) },
            onErrorResult = { continuation.resumeWithException(it) },
        )
    }

    private fun onSubmitFailed(e: Throwable) {
        logger.w { "Request ${request.id} was not completed: ${e::class.simpleName}" }
        // With a recorded transaction the stage tells its status, and an error would read as "not sent".
        if (sentTransaction == null || e is RequestDataError || e is OfflineOperationBlockedException) {
            errorText = e.signingErrorText(e.evmSendErrorMessage())
        }
        if (sentTransaction != null) stage = currentStage()
        expired = request.sessionRequest.isExpired
    }

    fun onErrorShown() {
        errorText = null
        emitState()
    }

    fun retry() {
        viewModelScope.launch { sendTransactionService.retry() }
    }

    fun reject() {
        sessionManager.reject(request)
    }
}

data class WCSendEthereumTransactionRequestUiState(
    val networkFee: SendModule.AmountData?,
    val cautions: List<CautionViewItem>,
    val sendEnabled: Boolean,
    val transactionFields: List<DataField>,
    val sectionViewItems: List<SectionViewItem>,
    val retryAvailable: Boolean,
    val stage: WCSendStage,
    val inProgress: Boolean = false,
    val expired: Boolean = false,
    val errorText: String? = null,
)

enum class WCSendStage {
    /** Whether a transaction was already sent is not known yet. */
    Checking,
    Ready,
    StatusUnknown,
    AnswerNotDelivered,

    /** Left by the previous version, which kept no record of what it had sent. */
    Outdated,
    Completed;

    val canSubmit get() = this == Ready || this == StatusUnknown || this == AnswerNotDelivered
}

private fun PreparedEvmTransaction.toSentTransaction(request: WCRequest): WalletConnectSentTransaction {
    val gasPrice = rawTransaction.gasPrice
    return WalletConnectSentTransaction(
        topic = request.topic,
        requestId = request.id,
        accountId = request.ownerAccountId,
        chainId = request.sessionRequest.chainId.orEmpty(),
        to = rawTransaction.to.hex,
        value = rawTransaction.value.toString(),
        data = rawTransaction.data.toRawHexString(),
        nonce = rawTransaction.nonce,
        gasLimit = rawTransaction.gasLimit,
        legacyGasPrice = (gasPrice as? GasPrice.Legacy)?.legacyGasPrice,
        maxFeePerGas = (gasPrice as? GasPrice.Eip1559)?.maxFeePerGas,
        maxPriorityFeePerGas = (gasPrice as? GasPrice.Eip1559)?.maxPriorityFeePerGas,
        txHash = hash,
        broadcastAccepted = false,
    )
}

private fun WalletConnectSentTransaction.toTransactionData() =
    TransactionData(Address(to), BigInteger(value), data.hexToByteArray())

private fun WalletConnectSentTransaction.toSignRequest() = OfflineEvmSignRequest(
    transactionData = toTransactionData(),
    gasPrice = legacyGasPrice?.let { GasPrice.Legacy(it) }
        ?: GasPrice.Eip1559(checkNotNull(maxFeePerGas), checkNotNull(maxPriorityFeePerGas)),
    gasLimit = gasLimit,
    nonce = nonce,
)
