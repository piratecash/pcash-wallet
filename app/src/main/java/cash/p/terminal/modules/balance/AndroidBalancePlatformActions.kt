package cash.p.terminal.modules.balance

import cash.p.terminal.core.managers.TonConnectManager
import cash.p.terminal.modules.walletconnect.ConnectionLinkResult
import cash.p.terminal.modules.walletconnect.WalletConnectEntry
import io.horizontalsystems.core.IPinComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow

class AndroidBalancePlatformActions(
    private val walletConnectEntry: WalletConnectEntry,
    private val tonConnectManager: TonConnectManager,
    pinComponent: IPinComponent,
) : BalancePlatformActions {

    override val appLocked: StateFlow<Boolean> = pinComponent.isLockedFlow

    override val connectionsSupported = true

    override suspend fun openConnectionLink(text: String, scope: CoroutineScope): ConnectionLinkResult? =
        openDAppLink(text, scope, walletConnectEntry, tonConnectManager)
}
