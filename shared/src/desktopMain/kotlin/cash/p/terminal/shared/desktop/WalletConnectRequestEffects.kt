package cash.p.terminal.shared.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import cash.p.terminal.core.tryOrNull
import cash.p.terminal.modules.walletconnect.SupportState
import cash.p.terminal.modules.walletconnect.WCDelegate
import cash.p.terminal.modules.walletconnect.WCSessionManager
import cash.p.terminal.modules.walletconnect.WalletConnectEntry
import cash.p.terminal.modules.walletconnect.request.WCRequestPage
import cash.p.terminal.modules.walletconnect.session.WCSessionPage
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.wallet.IAccountManager
import com.reown.walletkit.client.Wallet
import io.horizontalsystems.core.DispatcherProvider
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

/**
 * Opens the WalletConnect pages for what dApps ask of the active account; compose it only while unlocked.
 * Reads the current state on every change, so what arrived under the lock is shown after the unlock.
 */
@Composable
internal fun WalletConnectRequestEffects(navigation: HSNavigation) {
    val entry = koinInject<WalletConnectEntry>()
    val sessionManager = koinInject<WCSessionManager>()
    val accountManager = koinInject<IAccountManager>()
    val dispatcherProvider = koinInject<DispatcherProvider>()

    LaunchedEffect(navigation) {
        var shownProposal: Wallet.Model.SessionProposal? = null
        merge(
            accountManager.activeAccountStateFlow,
            sessionManager.sessionsFlow,
            WCDelegate.walletEvents,
            WCDelegate.pendingRequestEvents,
            snapshotFlow { navigation.backStack.toList() },
        ).conflate().collect {
            if (entry.supportState() != SupportState.Supported) return@collect

            val proposal = WCDelegate.sessionProposalEvent?.first
            if (proposal != null && proposal !== shownProposal) {
                shownProposal = proposal
                navigation.slideFromBottom(WCSessionPage(null))
            }
            // One at a time: the next request waits until the open page is closed.
            if (navigation.isRequestOpen()) return@collect
            val request = withContext(dispatcherProvider.io) { tryOrNull { sessionManager.nextRequestToShow() } }
            if (request != null && !navigation.isRequestOpen()) {
                WCDelegate.sessionRequestEvent = request
                navigation.slideFromBottom(WCRequestPage())
            }
        }
    }
}

private fun HSNavigation.isRequestOpen() = backStack.any { it is WCRequestPage }
