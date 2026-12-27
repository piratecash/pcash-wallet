package cash.p.terminal.modules.walletconnect

import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.wallet.Account
import kotlin.concurrent.Volatile
import kotlinx.coroutines.flow.Flow

/** What common code may ask of WalletConnect: its implementation needs the JVM-only SDK. */
interface WalletConnectEntry {
    val counters: Flow<WalletConnectCounters>

    fun supportState(): SupportState

    /** Pairs only when the active account supports WalletConnect; null when [text] is not a WalletConnect link. */
    suspend fun openConnectionLink(text: String): ConnectionLinkResult?

    /** Opens the connections of the active account or explains why there are none. */
    fun open(navigation: HSNavigation)

    /** Explains why WalletConnect is unavailable; a locked hardware card is left to the caller. */
    fun openNotSupported(navigation: HSNavigation, supportState: SupportState)
}

/** Connections and undecided requests of the active account. */
data class WalletConnectCounters(val sessions: Int = 0, val pendingRequests: Int = 0)

/** Whether the SDK is initialized; when its storage does not open, it stays unavailable. */
class WalletConnectAvailability(available: Boolean) {
    @Volatile
    var isAvailable = available
        private set

    fun onInitialized() {
        isAvailable = true
    }

    fun onClosed() {
        isAvailable = false
    }
}

sealed class SupportState {
    object Supported : SupportState()
    object NotSupportedDueToNoActiveAccount : SupportState()
    object NotSupportedDueToLockedHardwareCard : SupportState()
    data class NotSupportedDueToNonBackedUpAccount(val account: Account) : SupportState()
    object NotSupported : SupportState()
    object Unavailable : SupportState()
}

sealed interface ConnectionLinkResult {
    data object Paired : ConnectionLinkResult
    data object InvalidLink : ConnectionLinkResult
    data class WalletConnectNotSupported(val supportState: SupportState) : ConnectionLinkResult
}
