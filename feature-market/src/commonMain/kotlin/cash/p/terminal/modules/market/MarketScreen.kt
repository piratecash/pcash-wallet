package cash.p.terminal.modules.market

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import cash.p.terminal.modules.coin.CoinPage
import cash.p.terminal.modules.market.MarketModule.Tab
import cash.p.terminal.modules.market.finance.FinancePage
import cash.p.terminal.modules.market.finance.FinanceTab
import cash.p.terminal.modules.market.home.MarketHomeActions
import cash.p.terminal.modules.market.home.MarketHomeScreen
import cash.p.terminal.modules.market.home.MarketHomeViewModel
import cash.p.terminal.modules.market.home.MarketMetricsSheet
import cash.p.terminal.modules.market.home.MarketPeriodSheet
import cash.p.terminal.modules.market.home.MarketPickPage
import cash.p.terminal.modules.market.home.MarketRankLimitSheet
import cash.p.terminal.modules.market.home.MarketSettingsSheet
import cash.p.terminal.modules.market.home.MarketSortSheet
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.PageResumeEffect
import cash.p.terminal.ui.compose.BalanceHideOnFlipHandling
import cash.p.terminal.ui_compose.CoinFragmentInput
import cash.p.terminal.ui_compose.components.HudMessenger
import cash.p.terminal.ui_compose.components.LocalHudMessenger
import cash.p.terminal.wallet.managers.IBalanceHiddenManager
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun MarketScreen(navigation: HSNavigation, paddingValuesParent: PaddingValues, flipAllowed: Boolean = true) {
    val viewModel = koinViewModel<MarketHomeViewModel>()
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val hud = LocalHudMessenger.current
    val balanceHiddenManager = koinInject<IBalanceHiddenManager>()
    val actions = remember(viewModel, navigation, balanceHiddenManager, hud) {
        marketHomeActions(viewModel, navigation, balanceHiddenManager, hud)
    }
    PageResumeEffect(onResume = viewModel::onResume, onPause = {})
    BalanceHideOnFlipHandling(allowed = flipAllowed && state.walletSummary != null)
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = state.search != null,
        onBackCompleted = actions.onCloseSearch,
    )

    MarketHomeScreen(
        state = state,
        actions = actions,
        modifier = Modifier.padding(bottom = paddingValuesParent.calculateBottomPadding()),
    )
}

private fun marketHomeActions(
    viewModel: MarketHomeViewModel,
    navigation: HSNavigation,
    balanceHiddenManager: IBalanceHiddenManager,
    hud: HudMessenger,
) = MarketHomeActions(
    onFinance = { tab -> openFinance(viewModel, navigation, tab) },
    onOpenSearch = { viewModel.onSearchQueryChange("") },
    onCloseSearch = { viewModel.onSearchQueryChange(null) },
    onSearchQuery = viewModel::onSearchQueryChange,
    onClearSearch = { viewModel.onSearchQueryChange("", isReset = true) },
    onOpenSettings = { navigation.slideFromBottom(MarketSettingsSheet()) },
    onSelectTab = viewModel::onSelectTab,
    onToggleBalance = {
        balanceHiddenManager.toggleBalanceHidden()
        hud.vibrate()
    },
    onSelectPick = viewModel::onSelectPick,
    onOpenPeriods = { navigation.slideFromBottom(MarketPeriodSheet(viewModel, withMetrics = false)) },
    onOpenRankLimit = { navigation.slideFromBottom(MarketRankLimitSheet(viewModel)) },
    onOpenAll = {
        val state = viewModel.uiState.value
        val page = MarketPickPage(state.pick, state.rankLimit) { openFinance(viewModel, navigation, FinanceTab.PCash) }
        navigation.slideFromBottom(page)
    },
    onOpenSort = { navigation.slideFromBottom(MarketSortSheet(viewModel)) },
    onOpenMetricMenu = { navigation.slideFromBottom(MarketPeriodSheet(viewModel, withMetrics = true)) },
    onOpenConfigure = { navigation.slideFromBottom(MarketMetricsSheet()) },
    onOpenCoin = { id, period ->
        navigation.slideFromRight(CoinPage(CoinFragmentInput(id, period = period.name)))
    },
    onToggleFavorite = viewModel::onToggleFavorite,
    onSwipeMetric = { next -> viewModel.onSelectMetric(viewModel.uiState.value.neighbourMetric(next)) },
    onShowMore = viewModel::onShowMore,
    onRetry = viewModel::onRetry,
    onRefresh = viewModel::onRefresh,
    onVisibleRows = viewModel::onVisibleRows,
)

private fun openFinance(viewModel: MarketHomeViewModel, navigation: HSNavigation, tab: FinanceTab) {
    navigation.slideFromBottom(FinancePage(tab) { viewModel.onSelectTab(Tab.Wallet) })
}
