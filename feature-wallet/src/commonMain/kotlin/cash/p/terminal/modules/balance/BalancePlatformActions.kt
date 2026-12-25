package cash.p.terminal.modules.balance

import cash.p.terminal.core.managers.TonConnectManager
import cash.p.terminal.modules.walletconnect.ConnectionLinkResult
import cash.p.terminal.modules.walletconnect.WalletConnectEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow

/** Balance-tab actions backed by services only a platform has: dApp connections and rating. */
interface BalancePlatformActions {
    /** Whether the app content is hidden behind the lock screen. */
    val appLocked: StateFlow<Boolean>

    val connectionsSupported: Boolean

    /** Opens a WalletConnect or TON Connect link; null when [text] is neither. */
    suspend fun openConnectionLink(text: String, scope: CoroutineScope): ConnectionLinkResult?

    fun onBalancePageActive()
    fun onBalancePageInactive()
}

/** WalletConnect first, then TON Connect; null when [text] is a link of neither. */
suspend fun openDAppLink(
    text: String,
    scope: CoroutineScope,
    walletConnectEntry: WalletConnectEntry,
    tonConnectManager: TonConnectManager,
): ConnectionLinkResult? = walletConnectEntry.openConnectionLink(text)
    ?: ConnectionLinkResult.Paired.takeIf { tonConnectManager.openConnectionLink(text, scope) }
