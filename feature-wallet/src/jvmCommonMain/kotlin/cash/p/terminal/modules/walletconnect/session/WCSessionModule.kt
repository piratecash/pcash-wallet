package cash.p.terminal.modules.walletconnect.session

import cash.p.terminal.modules.walletconnect.WCVerifyAlert
import cash.p.terminal.modules.walletconnect.request.WCRequest
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.WalletConnect_Status_Connecting
import cash.p.terminal.resources.WalletConnect_Status_Offline
import cash.p.terminal.resources.WalletConnect_Status_Online
import org.jetbrains.compose.resources.StringResource

object WCSessionModule {

    data class Input(val sessionTopic: String)
}

enum class WCButtonState(val visible: Boolean, val enabled: Boolean) {
    Enabled(true, true),
    Disabled(true, false),
    Hidden(false, true)
}

data class WCSessionButtonStates(
    val connect: WCButtonState,
    val disconnect: WCButtonState,
    val cancel: WCButtonState,
    val remove: WCButtonState,
)

data class WCRequestViewItem(
    val title: String,
    val subtitle: String,
    val request: WCRequest
)

data class WCSessionUiState(
    val peerMeta: PeerMetaItem?,
    val closeEnabled: Boolean,
    val connecting: Boolean,
    val buttonStates: WCSessionButtonStates?,
    val hint: String?,
    val showError: String?,
    val status: Status?,
    val pendingRequests: List<WCRequestViewItem>,
    val verifyAlert: WCVerifyAlert? = null,
    val closed: Boolean = false,
)

enum class Status(val value: StringResource) {
    OFFLINE(Res.string.WalletConnect_Status_Offline),
    ONLINE(Res.string.WalletConnect_Status_Online),
    CONNECTING(Res.string.WalletConnect_Status_Connecting)
}

data class PeerMetaItem(
    val name: String,
    val url: String,
    val description: String?,
    val icon: String?,
    val accountName: String?,
)

sealed class WCSessionServiceState {
    object Idle : WCSessionServiceState()
    class Invalid(val error: Throwable) : WCSessionServiceState()
    object WaitingForApproveSession : WCSessionServiceState()
    object Ready : WCSessionServiceState()
    object Killed : WCSessionServiceState()
}
