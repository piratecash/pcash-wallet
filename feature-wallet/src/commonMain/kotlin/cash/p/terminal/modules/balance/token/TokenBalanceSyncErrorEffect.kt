package cash.p.terminal.modules.balance.token

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import cash.p.terminal.modules.balance.BalanceViewItem
import cash.p.terminal.modules.syncerror.SyncErrorSheet
import cash.p.terminal.modules.syncerror.closeSyncErrorDialogUnlessFailing
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.ui_compose.ScreenSecurityState

@Composable
internal fun TokenBalanceSyncErrorEffect(
    failedIconVisible: Boolean,
    balanceViewItem: BalanceViewItem?,
    isLocked: Boolean,
    navigation: HSNavigation,
    onSyncErrorClick: (BalanceViewItem) -> Unit,
) {
    val currentOnSyncErrorClick by rememberUpdatedState(onSyncErrorClick)
    // Every automatic retry may fail again: one sheet per visit of the page is enough.
    var autoShown by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(failedIconVisible) {
        val appLocked = isLocked || ScreenSecurityState.isAppLocked
        if (!failedIconVisible) {
            navigation.closeSyncErrorDialogUnlessFailing(emptyList())
        } else if (!autoShown && shouldAutoShowSyncError(failedIconVisible, appLocked)) {
            balanceViewItem?.let(currentOnSyncErrorClick)
            autoShown = navigation.lastOrNull() is SyncErrorSheet
        }
    }
}

// Never auto-open the wallet sync-error sheet while the app is locked: it lives in its
// own Window and would leak wallet UI above the calculator/PIN disguise (deanonymization).
internal fun shouldAutoShowSyncError(failedIconVisible: Boolean, appLocked: Boolean): Boolean =
    failedIconVisible && !appLocked
