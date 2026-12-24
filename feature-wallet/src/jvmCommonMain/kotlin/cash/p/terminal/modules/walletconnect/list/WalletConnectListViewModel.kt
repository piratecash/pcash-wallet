package cash.p.terminal.modules.walletconnect.list

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.p.terminal.modules.walletconnect.ConnectionLinkResult
import cash.p.terminal.modules.walletconnect.WCDelegate
import cash.p.terminal.modules.walletconnect.WCManager
import cash.p.terminal.modules.walletconnect.WCSessionManager
import cash.p.terminal.modules.walletconnect.WalletConnectEntry
import com.reown.walletkit.client.Wallet
import io.horizontalsystems.core.DispatcherProvider
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class WalletConnectListViewModel(
    private val wcSessionManager: WCSessionManager,
    private val wcManager: WCManager,
    private val walletConnectEntry: WalletConnectEntry,
    private val dispatcherProvider: DispatcherProvider,
    deepLinkUri: String?,
) : ViewModel() {
    enum class ConnectionResult {
        Success, Error
    }

    private var pendingRequestCountMap = mutableMapOf<String, Int>()
    private var showError: String? = null
    private var _refreshFlow: MutableSharedFlow<Unit> =
        MutableSharedFlow(replay = 0, extraBufferCapacity = 1, BufferOverflow.DROP_OLDEST)
    private var refreshFlow: SharedFlow<Unit> = _refreshFlow.asSharedFlow()
    private val uiStateFlow = merge(WCDelegate.walletEvents, refreshFlow).map {
        getUiState()
    }

    val uiState: StateFlow<WalletConnectListUiState> =
        uiStateFlow.stateIn(viewModelScope, SharingStarted.Eagerly, getUiState())

    var connectionResult by mutableStateOf<ConnectionResult?>(null)
        private set

    init {
        deepLinkUri?.let(::setConnectionUri)

        viewModelScope.launch {
            launch { syncPendingRequestsCountMap() }
            WCDelegate.pendingRequestEvents.collect {
                launch { syncPendingRequestsCountMap() }
            }
        }
    }

    fun refreshList() {
        _refreshFlow.tryEmit(Unit)
    }

    fun setConnectionUri(uri: String) {
        if (uri.contains("requestId")) {
            //wc also creates deeplinks for Pending Request
            //we should ignore these deeplinks
            return
        }
        connectionResult = null
        viewModelScope.launch {
            if (walletConnectEntry.openConnectionLink(uri) != ConnectionLinkResult.Paired) {
                connectionResult = ConnectionResult.Error
            }
        }
    }

    fun onDelete(topic: String) {
        WCDelegate.deleteSession(
            topic = topic,
            onSuccess = {
                _refreshFlow.tryEmit(Unit)
            },
            onError = {
                showError = it.message
                _refreshFlow.tryEmit(Unit)
            }
        )
    }

    fun onRouteHandled() {
        connectionResult = null
    }

    fun errorShown() {
        showError = null
        _refreshFlow.tryEmit(Unit)
    }

    private fun getUiState(): WalletConnectListUiState {
        return WalletConnectListUiState(
            sessionViewItems = getSessions(wcSessionManager.sessions),
        )
    }

    private fun getSessions(sessions: List<Wallet.Model.Session>): List<WalletConnectListModule.SessionViewItem> {
        val sessionItems = sessions.map { session ->
            WalletConnectListModule.SessionViewItem(
                sessionTopic = session.topic,
                title = session.metaData?.name ?: "",
                subtitle = wcManager.getChainNames(session.namespaces).joinToString(),
                url = session.metaData?.url ?: "",
                imageUrl = session.metaData?.icons?.lastOrNull(),
                pendingRequestsCount = pendingRequestCountMap[session.topic] ?: 0,
            )
        }
        return sessionItems
    }

    private suspend fun syncPendingRequestsCountMap() = withContext(dispatcherProvider.io) {
        wcSessionManager.sessions.forEach { session ->
            pendingRequestCountMap[session.topic] = wcSessionManager.pendingRequests(session.topic).size
        }
        _refreshFlow.tryEmit(Unit)
    }
}

data class WalletConnectListUiState(
    val sessionViewItems: List<WalletConnectListModule.SessionViewItem> = emptyList(),
    val showError: String? = null,
)
