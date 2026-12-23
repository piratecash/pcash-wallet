package cash.p.terminal.modules.tonconnect

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cash.p.terminal.core.managers.DAppRequest
import cash.p.terminal.core.managers.TonConnectManager
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.rememberResultLauncher
import cash.p.terminal.wallet.ActiveAccountState
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.hardware.HardwareCardVerificationManager
import org.koin.compose.koinInject

/** Opens the TON Connect sheets for requests arriving from dApps; compose it at the root of a signed-in session. */
@Composable
fun TonConnectRequestEffects(
    navigation: HSNavigation,
    onConnectResult: (request: DAppRequest, approved: Boolean) -> Unit,
) {
    val tonConnectManager = koinInject<TonConnectManager>()
    val accountManager = koinInject<IAccountManager>()
    val hardwareCardVerificationManager = koinInject<HardwareCardVerificationManager>()

    val pendingSendRequest by tonConnectManager.pendingSendRequest.collectAsStateWithLifecycle()
    // A request waits until its owning account is visible, active, and unlocked.
    val accounts by accountManager.accountsFlow.collectAsStateWithLifecycle(emptyList())
    val activeAccountState by accountManager.activeAccountStateFlow
        .collectAsStateWithLifecycle(ActiveAccountState.NotLoaded)
    val activeAccountId = (activeAccountState as? ActiveAccountState.ActiveAccount)?.account?.id
    val lockState by hardwareCardVerificationManager.activeAccountLockStateFlow.collectAsStateWithLifecycle()
    LaunchedEffect(pendingSendRequest, accounts, activeAccountId, lockState) {
        tonConnectManager.takeShowableSendRequest()?.let {
            navigation.slideFromBottom(TonConnectSendRequestPage(it))
        }
    }

    val launcher = navigation.rememberResultLauncher<TonConnectNewPage.Result, DAppRequest> { result, request ->
        onConnectResult(request, result.approved)
    }
    LaunchedEffect(Unit) {
        tonConnectManager.dappRequestFlow.collect {
            if (!hardwareCardVerificationManager.isActiveAccountLocked) {
                launcher.slideFromBottom(TonConnectNewPage(it.uri), it)
            }
        }
    }
}
