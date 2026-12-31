package cash.p.terminal.modules.walletconnect

import cash.p.terminal.core.getKoinInstance
import cash.p.terminal.core.utils.Utils
import cash.p.terminal.modules.walletconnect.request.WCRequest
import cash.p.terminal.modules.walletconnect.request.WCRequestKey
import cash.p.terminal.modules.walletconnect.request.WCRequestTracker
import cash.p.terminal.network.data.WalletConnectAppMetaData
import co.touchlab.kermit.Logger
import com.reown.android.Core
import com.reown.android.CoreClient
import com.reown.walletkit.client.Wallet
import com.reown.walletkit.client.WalletKit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

object WCDelegate : WalletKit.WalletDelegate, CoreClient.CoreDelegate {
    private val logger = Logger.withTag("WCDelegate")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _coreEvents: MutableSharedFlow<Core.Model> = MutableSharedFlow()
    val coreEvents: SharedFlow<Core.Model> = _coreEvents.asSharedFlow()

    private val _walletEvents: MutableSharedFlow<Wallet.Model> = MutableSharedFlow()
    val walletEvents: SharedFlow<Wallet.Model> = _walletEvents.asSharedFlow()

    private val _pendingRequestEvents: MutableSharedFlow<Unit> = MutableSharedFlow()
    val pendingRequestEvents: SharedFlow<Unit> = _pendingRequestEvents.asSharedFlow()

    private val _connectionAvailableEvent: MutableStateFlow<Boolean?> = MutableStateFlow(null)
    val connectionAvailableEvent: StateFlow<Boolean?> = _connectionAvailableEvent.asStateFlow()

    var sessionProposalEvent: Pair<Wallet.Model.SessionProposal, Wallet.Model.VerifyContext>? = null
    var sessionRequestEvent: WCRequest? = null

    val appMetaData
        get() = Core.Model.AppMetaData(
            name = WalletConnectAppMetaData.NAME,
            description = "",
            url = WalletConnectAppMetaData.URL,
            icons = listOf(WalletConnectAppMetaData.ICON),
            redirect = null,
        )

    private val tracker get() = getKoinInstance<WCRequestTracker>()

    fun initialize() {
        scope.launch {
            Utils.waitUntil(5_000, 100) {
                try {
                    CoreClient.setDelegate(this@WCDelegate)
                    WalletKit.setWalletDelegate(this@WCDelegate)
                    true
                } catch (e: Exception) {
                    false
                }
            }
        }
    }

    override fun onConnectionStateChange(state: Wallet.Model.ConnectionState) {
        logger.d { "onConnectionStateChange" }
        if (state.isAvailable) tracker.retryFailedRejections()
        // Not from a coroutine: it could come after [onSdkClosed].
        _connectionAvailableEvent.value = state.isAvailable
        scope.launch {
            _walletEvents.emit(state)
        }
    }


    override fun onError(error: Wallet.Model.Error) {
        logger.d { "onError: ${error.throwable::class.simpleName}" }
        scope.launch {
            _walletEvents.emit(error)
        }
    }

    override fun onSessionDelete(sessionDelete: Wallet.Model.SessionDelete) {
        logger.d { "onSessionDelete" }
        scope.launch {
            _walletEvents.emit(sessionDelete)
        }
    }

    override fun onSessionExtend(session: Wallet.Model.Session) {
        logger.d { "onSessionExtend" }
    }

    override fun onSessionProposal(
        sessionProposal: Wallet.Model.SessionProposal,
        verifyContext: Wallet.Model.VerifyContext
    ) {
        logger.d { "onSessionProposal" }
        sessionProposalEvent = Pair(sessionProposal, verifyContext)

        scope.launch {
            _walletEvents.emit(sessionProposal)
        }
    }

    override fun onSessionRequest(
        sessionRequest: Wallet.Model.SessionRequest,
        verifyContext: Wallet.Model.VerifyContext
    ) {
        logger.d { "onSessionRequest: ${sessionRequest.request.method} ${sessionRequest.request.id}" }

        // Also for a request that is already listed: only now its site is checked and it may be shown.
        refreshPendingRequests()

        // Don't reset the presented request: the SDK re-delivers the oldest pending one after every response.
        val newRequest = getKoinInstance<WCSessionManager>().takeNewRequest(sessionRequest) ?: return
        sessionRequestEvent = newRequest

        scope.launch {
            _walletEvents.emit(newRequest.sessionRequest)
        }
    }

    override fun onRequestExpired(request: Wallet.Model.ExpiredRequest) {
        logger.d { "onRequestExpired: ${request.id}" }
        refreshPendingRequests()
    }

    override fun onProposalExpired(proposal: Wallet.Model.ExpiredProposal) {
        logger.d { "onProposalExpired" }
        if (sessionProposalEvent?.first?.proposerPublicKey == proposal.proposerPublicKey) {
            sessionProposalEvent = null
        }
        scope.launch { _walletEvents.emit(proposal) }
    }

    override fun onSessionSettleResponse(settleSessionResponse: Wallet.Model.SettledSessionResponse) {
        scope.launch {
            _walletEvents.emit(settleSessionResponse)
        }
    }

    override fun onSessionUpdateResponse(sessionUpdateResponse: Wallet.Model.SessionUpdateResponse) {
        scope.launch {
            _walletEvents.emit(sessionUpdateResponse)
        }
    }

    override fun onPairingDelete(deletedPairing: Core.Model.DeletedPairing) {
        // not working during pairing delete
        scope.launch {
            _coreEvents.emit(deletedPairing)
        }
    }

    /** The proposal was shown for an account that is locked or no longer active, so nobody may approve it now. */
    fun dropPendingProposal() {
        val proposal = sessionProposalEvent?.first ?: return
        onProposalExpired(Wallet.Model.ExpiredProposal(proposal.pairingTopic, proposal.proposerPublicKey))
        WalletKit.rejectSession(
            Wallet.Params.SessionReject(proposal.proposerPublicKey, "User disconnected"),
            onSuccess = {},
            onError = { error ->
                logger.w { "Failed to reject the dropped proposal: ${error.throwable::class.simpleName}" }
            },
        )
    }

    /** In memory only: the SDK is stopped, and nobody waits for an answer. */
    fun onSdkClosed() {
        sessionProposalEvent = null
        sessionRequestEvent = null
        _connectionAvailableEvent.value = null
    }

    fun getActiveSessions(): List<Wallet.Model.Session> {
        return WalletKit.getListOfActiveSessions()
    }

    fun deletePairing(topic: String, onError: (Throwable) -> Unit = {}) {
        val params = Core.Params.Disconnect(topic)
        CoreClient.Pairing.disconnect(params, onError = {
            onError.invoke(it.throwable)
        })
    }

    fun deleteAllPairings(onError: (Throwable) -> Unit = {}) {
        try {
            CoreClient.Pairing.getPairings().forEach {
                deletePairing(it.topic)
            }
        } catch (e: Exception) {
            onError.invoke(e)
        }
    }

    fun deleteSession(
        topic: String,
        onSuccess: () -> Unit = {},
        onError: (Throwable) -> Unit = {}
    ) {
        WalletKit.disconnectSession(Wallet.Params.SessionDisconnect(topic),
            onSuccess = {
                scope.launch {
                    _walletEvents.emit(Wallet.Model.SessionDelete.Success(it.sessionTopic, ""))
                }
                onSuccess.invoke()
            },
            onError = {
                onError.invoke(it.throwable)
            })
    }

    fun respondPendingRequest(
        requestId: Long,
        topic: String,
        data: String,
        onSuccessResult: () -> Unit = {},
        onErrorResult: (Throwable) -> Unit = {},
    ) {
        val jsonRpcResponse = Wallet.Model.JsonRpcResponse.JsonRpcResult(requestId, data)

        respondSessionRequest(topic, jsonRpcResponse, onSuccessResult, onErrorResult)
    }

    fun rejectRequest(
        topic: String,
        requestId: Long,
        onSuccessResult: () -> Unit = {},
        onErrorResult: (Throwable) -> Unit = {},
    ) {
        val jsonRpcResponse = Wallet.Model.JsonRpcResponse.JsonRpcError(
            id = requestId,
            code = 500,
            message = "Rejected by user"
        )

        respondSessionRequest(topic, jsonRpcResponse, onSuccessResult, onErrorResult)
    }

    fun respondError(
        topic: String,
        requestId: Long,
        message: String,
        onSuccessResult: () -> Unit = {},
        onErrorResult: (Throwable) -> Unit = {},
    ) {
        val jsonRpcResponse = Wallet.Model.JsonRpcResponse.JsonRpcError(
            id = requestId,
            code = 4200,
            message = message
        )

        respondSessionRequest(topic, jsonRpcResponse, onSuccessResult, onErrorResult)
    }

    /** For an answer the user did not give: a failure is retried on reconnect and never shown. */
    fun respondAutomatically(topic: String, jsonRpcResponse: Wallet.Model.JsonRpcResponse) {
        val key = WCRequestKey(topic, jsonRpcResponse.id)
        if (!tracker.startAnswering(key)) return

        WalletKit.respondSessionRequest(
            Wallet.Params.SessionRequestResponse(topic, jsonRpcResponse),
            onSuccess = { onAnswered(key) },
            onError = { error ->
                logger.w { "Failed to answer request ${key.id}: ${error.throwable::class.simpleName}" }
                tracker.onRejectionFailed(key)
            },
        )
    }

    private fun respondSessionRequest(
        topic: String,
        jsonRpcResponse: Wallet.Model.JsonRpcResponse,
        onSuccessResult: () -> Unit,
        onErrorResult: (Throwable) -> Unit,
    ) {
        val key = WCRequestKey(topic, jsonRpcResponse.id)
        if (!tracker.startAnswering(key)) {
            onErrorResult(WCSessionManager.RequestDataError.RequestAlreadyAnswered)
            return
        }

        WalletKit.respondSessionRequest(
            Wallet.Params.SessionRequestResponse(topic, jsonRpcResponse),
            onSuccess = {
                onAnswered(key)
                onSuccessResult.invoke()
            },
            onError = { error ->
                tracker.onAnswerFailed(key)
                forgetPresentedRequest(key)
                refreshPendingRequests()
                onErrorResult.invoke(error.throwable)
                onError(error)
            })
    }

    private fun onAnswered(key: WCRequestKey) {
        tracker.onAnswered(key)
        forgetPresentedRequest(key)
        refreshPendingRequests()
    }

    /** For everyone who shows the pending requests or their number. */
    fun refreshPendingRequests() {
        scope.launch { _pendingRequestEvents.emit(Unit) }
    }

    private fun forgetPresentedRequest(key: WCRequestKey) {
        if (sessionRequestEvent?.key == key) sessionRequestEvent = null
    }

}
