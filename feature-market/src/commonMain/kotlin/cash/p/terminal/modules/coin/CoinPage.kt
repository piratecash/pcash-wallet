package cash.p.terminal.modules.coin

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import cash.p.terminal.modules.coin.page.CoinPageScreen
import cash.p.terminal.modules.coin.page.CoinPageUi
import cash.p.terminal.modules.coin.page.CoinPageViewModel
import cash.p.terminal.modules.coin.page.CoinTabContent
import cash.p.terminal.modules.coin.page.rememberCoinPageActions
import cash.p.terminal.modules.coin.page.toPageKey
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.PageResumeEffect
import cash.p.terminal.ui_compose.CoinFragmentInput
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

class CoinPage(val input: CoinFragmentInput) : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel = koinViewModel<CoinPageViewModel> { parametersOf(input.toPageKey()) }
        val ui = remember { CoinPageUi() }
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        val converter by viewModel.converter.uiState.collectAsStateWithLifecycle()
        val actions = rememberCoinPageActions(navigation, viewModel, ui, state.coin.id)
        val key = state.key
        LaunchedEffect(key.coinA, key.coinB, key.period) { ui.resetRange() }
        viewModel.walletActions.Dialogs(navigation)
        PageResumeEffect(onResume = viewModel.converter::onResume, onPause = {})
        NavigationBackHandler(
            state = rememberNavigationEventState(NavigationEventInfo.None),
            isBackEnabled = ui.isExpanded,
            onBackCompleted = { ui.isExpanded = false },
        )
        CoinPageScreen(state, converter, ui, viewModel, actions) { CoinTabContent(it, state, actions) }
    }
}
