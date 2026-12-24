package cash.p.terminal.modules.walletconnect.session

import androidx.lifecycle.viewModelScope
import cash.p.terminal.core.userMessage
import cash.p.terminal.manager.IConnectivityManager
import cash.p.terminal.modules.walletconnect.WCDelegate
import cash.p.terminal.modules.walletconnect.WCManager
import cash.p.terminal.modules.walletconnect.WCSessionManager
import cash.p.terminal.modules.walletconnect.WCSessionManager.RequestDataError.NoSuitableAccount
import cash.p.terminal.modules.walletconnect.WCSessionManager.RequestDataError.NoSuitableEvmKit
import cash.p.terminal.modules.walletconnect.WCSessionManager.RequestDataError.RequestNotFoundError
import cash.p.terminal.modules.walletconnect.WCSessionManager.RequestDataError.UnsupportedChainId
import cash.p.terminal.modules.walletconnect.WCVerifyAlert
import cash.p.terminal.modules.walletconnect.request.WCRequest
import cash.p.terminal.modules.walletconnect.session.WCSessionServiceState.Invalid
import cash.p.terminal.modules.walletconnect.session.WCSessionServiceState.Killed
import cash.p.terminal.modules.walletconnect.session.WCSessionServiceState.Ready
import cash.p.terminal.modules.walletconnect.session.WCSessionServiceState.WaitingForApproveSession
import cash.p.terminal.modules.walletconnect.toAlert
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.WalletConnect_Approve_Hint
import cash.p.terminal.resources.WalletConnect_Error_NoSuitableAccount
import cash.p.terminal.resources.WalletConnect_Error_NoSuitableEvmKit
import cash.p.terminal.resources.WalletConnect_Error_RequestNotFoundError
import cash.p.terminal.resources.WalletConnect_Error_UnsupportedChainId
import cash.p.terminal.resources.WalletConnect_Error_UnsupportedChains
import cash.p.terminal.resources.WalletConnect_Error_UnsupportedEvents
import cash.p.terminal.resources.WalletConnect_Error_UnsupportedMethods
import cash.p.terminal.resources.WalletConnect_Reconnect_Hint
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.ActiveAccountState
import cash.p.terminal.wallet.IAccountManager
import com.reown.walletkit.client.Wallet
import com.reown.walletkit.client.WalletKit
import io.horizontalsystems.core.Translator
import io.horizontalsystems.core.ViewModelUiState
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

class WCSessionViewModel(
    private val sessionManager: WCSessionManager,
    private val connectivityManager: IConnectivityManager,
    private val accountManager: IAccountManager,
    private val topic: String?,
    private val wcManager: WCManager
) : ViewModelUiState<WCSessionUiState>() {

    // Conflated: keeps an event sent before the page subscribes and merges repeated ones.
    private val _errorEvents = Channel<String?>(Channel.CONFLATED)
    val errorEvents = _errorEvents.receiveAsFlow()

    private val _noInternetEvents = Channel<Unit>(Channel.CONFLATED)
    val noInternetEvents = _noInternetEvents.receiveAsFlow()

    private val account: Account? = accountManager.activeAccount
    private var peerMeta: PeerMetaItem? = null
    private var closeEnabled = false
    private var connecting = false
    private var buttonStates: WCSessionButtonStates? = null
    private var hint: String? = null
    private var showError: String? = null
    private var status: Status? = null
    private var pendingRequests = listOf<WCRequestViewItem>()
    private var verifyAlert: WCVerifyAlert? = null
    private var closed = false

    override fun createState() = WCSessionUiState(
        peerMeta = peerMeta,
        closeEnabled = closeEnabled,
        connecting = connecting,
        buttonStates = buttonStates,
        hint = hint,
        showError = showError,
        status = status,
        pendingRequests = pendingRequests,
        verifyAlert = verifyAlert,
        closed = closed,
    )

    private var sessionServiceState: WCSessionServiceState = WCSessionServiceState.Idle
        set(value) {
            field = value

            sync(state = value, connection = WCDelegate.connectionAvailableEvent.value)
        }

    private var proposal: Wallet.Model.SessionProposal? = null
    private var session: Wallet.Model.Session? = null
    private var awaitingSettlement = false

    init {
        viewModelScope.launch {
            WCDelegate.connectionAvailableEvent.collect {
                sync(state = sessionServiceState, connection = it)
            }
        }

        viewModelScope.launch {
            WCDelegate.pendingRequestEvents.collect {
                session?.let { existingSession ->
                    pendingRequests = getPendingRequestViewItems(existingSession.topic)
                    emitState()
                }
            }
        }

        viewModelScope.launch {
            WCDelegate.walletEvents.collect(::onWalletEvent)
        }

        viewModelScope.launch { closeWithAccount() }

        loadSessionProposal(topic)
    }

    // A reset or another PIN replaces the account under an open page, and the SDK sends no event about it.
    private suspend fun closeWithAccount() {
        accountManager.activeAccountStateFlow.filterIsInstance<ActiveAccountState.ActiveAccount>().collect {
            if (it.account?.id != account?.id) sessionServiceState = Killed
        }
    }

    // The events are shared by all sessions and accounts, so everything that is not about this page is skipped.
    private fun onWalletEvent(event: Wallet.Model) {
        when (event) {
            is Wallet.Model.SessionDelete.Success ->
                if (event.topic == session?.topic) sessionServiceState = Killed

            is Wallet.Model.ExpiredProposal ->
                if (session == null && event.proposerPublicKey == proposal?.proposerPublicKey) {
                    sessionServiceState = Killed
                }

            is Wallet.Model.SettledSessionResponse.Result ->
                if (isOwnSettlement(event.session)) showSession(event.session)

            // Carries no topic: only the page that is waiting for a settlement may take it as its own.
            is Wallet.Model.SettledSessionResponse.Error -> if (awaitingSettlement) {
                awaitingSettlement = false
                sessionServiceState = Invalid(Throwable(event.errorMessage))
            }

            else -> Unit
        }
    }

    private fun isOwnSettlement(settled: Wallet.Model.Session): Boolean =
        settled.pairingTopic == proposal?.pairingTopic && account != null && settled.ownerAccountId == account.id

    private fun showSession(session: Wallet.Model.Session) {
        peerMeta = session.metaData?.let {
            PeerMetaItem(
                it.name,
                it.url,
                it.description,
                it.icons.lastOrNull()?.toString(),
                account?.name,
            )
        }

        this.session = session
        awaitingSettlement = false
        pendingRequests = getPendingRequestViewItems(session.topic)
        sessionServiceState = Ready
    }

    private fun loadSessionProposal(topic: String?) {
        if (topic != null) {
            sessionManager.sessions.firstOrNull { it.topic == topic }?.let(::showSession)
        } else {
            WCDelegate.sessionProposalEvent?.let { (sessionProposal, verifyContext) ->
                peerMeta = PeerMetaItem(
                    sessionProposal.name,
                    sessionProposal.url,
                    sessionProposal.description,
                    sessionProposal.icons.lastOrNull()?.toString(),
                    account?.name,
                )
                proposal = sessionProposal
                verifyAlert = verifyContext.toAlert(reportUnverified = true)

                sessionServiceState = try {
                    wcManager.validate(sessionProposal.requiredNamespaces)

                    WaitingForApproveSession
                } catch (e: Throwable) {
                    Invalid(e)
                }
            } ?: run {
                sessionServiceState = Invalid(RequestNotFoundError)
            }
        }
    }

    private fun getPendingRequestViewItems(topic: String): List<WCRequestViewItem> {
        return sessionManager.pendingRequests(topic).map { request ->
            val methodData = wcManager.getMethodData(request.sessionRequest)

            WCRequestViewItem(
                title = methodData?.title ?: "Unsupported",
                subtitle = methodData?.network ?: "",
                request = request
            )
        }
    }

    private fun sync(
        state: WCSessionServiceState,
        connection: Boolean?
    ) {
        if (state == Killed) closed = true
        if (closed) {
            emitState()
            return
        }

        connecting = connection == null
        closeEnabled = state == Ready
        status = getStatus(connection)
        hint = getHint(connection, state)

        setButtons(state, connection)
        setError(state)

        emitState()
    }

    fun rejectProposal() {
        val proposal = proposal ?: return

        if (!connectivityManager.isConnected.value) {
            _noInternetEvents.trySend(Unit)
            return
        }

        viewModelScope.launch {
            try {
                reject(proposal.proposerPublicKey)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                // Dismiss anyway: the dApp times the proposal out by itself
            }
            sessionServiceState = Killed
        }
    }

    fun connect() {
        val proposal = proposal ?: return

        if (!connectivityManager.isConnected.value) {
            _noInternetEvents.trySend(Unit)
            return
        }

        if (account == null) {
            sessionServiceState = Invalid(NoSuitableAccount)
            return
        }

        viewModelScope.launch {
            try {
                approve(proposal.proposerPublicKey)
            } catch (e: CancellationException) {
                throw e
            } catch (e: RequestNotFoundError) {
                sessionServiceState = Invalid(e)
            } catch (t: Throwable) {
                WCDelegate.sessionProposalEvent = null
                _errorEvents.trySend(getErrorMessage(t) ?: t.message)
            }
        }
    }

    fun disconnect() {
        if (!connectivityManager.isConnected.value) {
            _noInternetEvents.trySend(Unit)
            return
        }

        val sessionNonNull = session ?: return

        WCDelegate.deleteSession(
            topic = sessionNonNull.topic,
            onSuccess = {
                sessionServiceState = Killed
            }
        )
    }

    suspend fun approve(proposalPublicKey: String) {
        val accountNonNull = account ?: return
        return suspendCoroutine { continuation ->
            val sessionProposal = findProposal(proposalPublicKey)
            if (sessionProposal == null) {
                continuation.resumeWithException(RequestNotFoundError)
                WCDelegate.sessionProposalEvent = null
                return@suspendCoroutine
            }
            val namespaces = wcManager.getSupportedNamespaces(accountNonNull)
            val sessionNamespaces = WalletKit.generateApprovedNamespaces(
                sessionProposal = sessionProposal,
                supportedNamespaces = namespaces
            )
            val approveProposal = Wallet.Params.SessionApprove(
                proposerPublicKey = sessionProposal.proposerPublicKey,
                namespaces = sessionNamespaces,
                ownerAccountId = accountNonNull.id,
            )

            awaitingSettlement = true
            WalletKit.approveSession(
                approveProposal,
                onError = { error ->
                    awaitingSettlement = false
                    continuation.resumeWithException(error.throwable)
                    WCDelegate.sessionProposalEvent = null
                },
                onSuccess = {
                    continuation.resume(Unit)
                    WCDelegate.sessionProposalEvent = null
                })
        }
    }

    suspend fun reject(proposalPublicKey: String) {
        return suspendCoroutine { continuation ->
            val sessionProposal = findProposal(proposalPublicKey)
            if (sessionProposal == null) {
                continuation.resumeWithException(RequestNotFoundError)
                return@suspendCoroutine
            }
            val reject = Wallet.Params.SessionReject(
                proposerPublicKey = sessionProposal.proposerPublicKey,
                reason = "Reject Session"
            )

            WalletKit.rejectSession(
                reject,
                onSuccess = {
                    continuation.resume(Unit)
                    WCDelegate.sessionProposalEvent = null
                },
                onError = { error ->
                    continuation.resumeWithException(error.throwable)
                    WCDelegate.sessionProposalEvent = null
                })
        }
    }

    private fun findProposal(proposalPublicKey: String) =
        WalletKit.getSessionProposals().find { it.proposerPublicKey == proposalPublicKey }

    private fun getStatus(connectionState: Boolean?): Status {
        return when (connectionState) {
            null -> Status.CONNECTING
            true -> Status.ONLINE
            false -> Status.OFFLINE
        }
    }

    private fun setButtons(
        state: WCSessionServiceState,
        connection: Boolean?
    ) {
        buttonStates = WCSessionButtonStates(
            connect = getConnectButtonState(state, connection),
            disconnect = getDisconnectButtonState(state, connection),
            cancel = getCancelButtonState(state),
            remove = getRemoveButtonState(state, connection),
        )
    }

    private fun getCancelButtonState(state: WCSessionServiceState): WCButtonState {
        return if (state != Ready) {
            WCButtonState.Enabled
        } else {
            WCButtonState.Hidden
        }
    }

    private fun getConnectButtonState(
        state: WCSessionServiceState,
        connectionState: Boolean?
    ): WCButtonState {
        return when {
            state == WaitingForApproveSession && connectionState == true -> WCButtonState.Enabled
            else -> WCButtonState.Hidden
        }
    }

    private fun getDisconnectButtonState(
        state: WCSessionServiceState,
        connectionState: Boolean?
    ): WCButtonState {
        return when {
            state == Ready && connectionState == true -> WCButtonState.Enabled
            else -> WCButtonState.Hidden
        }
    }

    private fun getRemoveButtonState(
        state: WCSessionServiceState,
        connectionState: Boolean?
    ): WCButtonState {
        return when {
            state is Invalid -> WCButtonState.Hidden
            connectionState == false && state is Ready -> WCButtonState.Enabled
            else -> WCButtonState.Hidden
        }
    }

    private fun setError(
        state: WCSessionServiceState
    ) {
        val error: String? = when {
            state is Invalid && (state.error !is ValidationError) -> getErrorMessage(state.error)
                ?: state.error.userMessage

            else -> null
        }

        showError = error
    }

    private fun getHint(connection: Boolean?, state: WCSessionServiceState): String? {
        when {
            connection == false
                    && (state == WaitingForApproveSession || state is Ready) -> {
                return Translator.getString(Res.string.WalletConnect_Reconnect_Hint)
            }

            connection == null -> return null
            state is Invalid -> return getErrorMessage(state.error)
            state == WaitingForApproveSession -> Translator.getString(Res.string.WalletConnect_Approve_Hint)
        }
        return null
    }

    private fun getErrorMessage(error: Throwable): String? {
        return when (error) {
            is UnsupportedChainId -> Translator.getString(Res.string.WalletConnect_Error_UnsupportedChainId)
            is NoSuitableAccount -> Translator.getString(Res.string.WalletConnect_Error_NoSuitableAccount)
            is NoSuitableEvmKit -> Translator.getString(Res.string.WalletConnect_Error_NoSuitableEvmKit)
            is RequestNotFoundError -> Translator.getString(Res.string.WalletConnect_Error_RequestNotFoundError)
            is ValidationError.UnsupportedChainNamespace -> Translator.getString(
                Res.string.WalletConnect_Error_UnsupportedChains,
                error.chainNamespace
            )

            is ValidationError.UnsupportedChains -> Translator.getString(
                Res.string.WalletConnect_Error_UnsupportedChains,
                error.chains.joinToString()
            )

            is ValidationError.UnsupportedMethods -> Translator.getString(
                Res.string.WalletConnect_Error_UnsupportedMethods,
                error.methods.joinToString()
            )

            is ValidationError.UnsupportedEvents -> Translator.getString(
                Res.string.WalletConnect_Error_UnsupportedEvents,
                error.events.joinToString()
            )

            else -> null
        }
    }

    fun setRequestToOpen(request: WCRequest) {
        WCDelegate.sessionRequestEvent = request
    }

}

sealed class ValidationError : Throwable() {
    class UnsupportedChainNamespace(val chainNamespace: String) : ValidationError()
    class UnsupportedChains(val chains: List<String>) : ValidationError()
    class UnsupportedMethods(val methods: List<String>) : ValidationError()
    class UnsupportedEvents(val events: List<String>) : ValidationError()
}

