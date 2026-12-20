package cash.p.terminal.modules.balance.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import org.koin.compose.viewmodel.koinViewModel
import cash.p.terminal.modules.balance.BalanceAccountsViewModel
import cash.p.terminal.modules.balance.BalanceScreenState
import cash.p.terminal.modules.balance.BalanceViewModel
import cash.p.terminal.navigation.HSNavigation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

@Composable
fun BalanceScreen(
    navigation: HSNavigation,
    paddingValues: PaddingValues,
    refreshRequests: Flow<Unit> = emptyFlow(),
    onReorderModeChange: (Boolean) -> Unit = {},
) {
    val viewModel = koinViewModel<BalanceAccountsViewModel>()

    when (val tmpAccount = viewModel.balanceScreenState) {
        BalanceScreenState.NoAccount -> BalanceNoAccount(navigation, paddingValues)
        is BalanceScreenState.HasAccount -> {
            ReportReorderMode(onReorderModeChange)
            BalanceForAccount(
                navigation = navigation,
                accountViewItem = tmpAccount.accountViewItem,
                paddingValuesParent = paddingValues,
                refreshRequests = refreshRequests,
            )
        }

        else -> {}
    }
}

@Composable
private fun ReportReorderMode(onReorderModeChange: (Boolean) -> Unit) {
    val reordering = koinViewModel<BalanceViewModel>().uiState.reordering
    val report by rememberUpdatedState(onReorderModeChange)
    LaunchedEffect(reordering) { report(reordering) }
    DisposableEffect(Unit) { onDispose { report(false) } }
}
