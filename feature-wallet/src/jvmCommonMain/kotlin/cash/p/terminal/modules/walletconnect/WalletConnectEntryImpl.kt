package cash.p.terminal.modules.walletconnect

import cash.p.terminal.modules.walletconnect.list.WalletConnectListModule
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.wallet.ActiveAccountState
import cash.p.terminal.wallet.IAccountManager
import com.reown.walletkit.client.Wallet
import com.reown.walletkit.client.WalletKit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

class WalletConnectEntryImpl(
    private val wcManager: WCManager,
    private val accountManager: IAccountManager,
    private val sessionManager: WCSessionManager,
) : WalletConnectEntry {
    // Filtered again: right after an account switch both flows still hold the previous account's values.
    override val counters: Flow<WalletConnectCounters>
        get() = combine(
            accountManager.activeAccountStateFlow,
            sessionManager.sessionsFlow,
            sessionManager.pendingRequestCountFlow,
        ) { state, sessions, pendingRequests ->
            val accountId = (state as? ActiveAccountState.ActiveAccount)?.account?.id
            val ownSessions = sessions.count { accountId != null && it.ownerAccountId == accountId }
            WalletConnectCounters(ownSessions, if (ownSessions == 0) 0 else pendingRequests)
        }

    override fun supportState(): SupportState = wcManager.getWalletConnectSupportState()

    override suspend fun openConnectionLink(text: String): ConnectionLinkResult? {
        if (!WalletConnectListModule.isConnectionUri(text)) return null

        val supportState = supportState()
        if (supportState != SupportState.Supported) return ConnectionLinkResult.WalletConnectNotSupported(supportState)

        val result = CompletableDeferred<ConnectionLinkResult>()
        WalletKit.pair(
            Wallet.Params.Pair(text.trim()),
            onSuccess = { result.complete(ConnectionLinkResult.Paired) },
            onError = { result.complete(ConnectionLinkResult.InvalidLink) },
        )
        return result.await()
    }

    override fun open(navigation: HSNavigation) = navigation.openWalletConnect(supportState())

    override fun openNotSupported(navigation: HSNavigation, supportState: SupportState) =
        navigation.openWalletConnectNotSupported(supportState)
}
