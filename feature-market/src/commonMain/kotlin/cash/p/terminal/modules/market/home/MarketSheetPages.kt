package cash.p.terminal.modules.market.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cash.p.terminal.modules.coin.CoinPage
import cash.p.terminal.modules.market.settings.MarketMetricsViewModel
import cash.p.terminal.modules.market.settings.MarketSettingsSheetContent
import cash.p.terminal.modules.market.settings.MarketSettingsViewModel
import cash.p.terminal.modules.market.settings.MetricsDraftActions
import cash.p.terminal.modules.market.settings.MetricsSheetContent
import cash.p.terminal.navigation.DesktopPresentation
import cash.p.terminal.navigation.HSBottomSheet
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.navigation.slideFromRightSafely
import cash.p.terminal.ui_compose.CoinFragmentInput
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

private val SheetPresentation = DesktopPresentation.Window(closeOnClickOutside = true)

/** Period of the dynamics, alone or together with the list metric. */
class MarketPeriodSheet(
    private val viewModel: MarketHomeViewModel,
    private val withMetrics: Boolean,
) : HSBottomSheet(SheetPresentation) {
    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        ComposeAppTheme {
            if (withMetrics) {
                MetricMenuSheetContent(
                    state = state,
                    onSelectPeriod = viewModel::onSelectPeriod,
                    onSelectMetric = viewModel::onSelectMetric,
                    onConfigure = { navigation.slideFromBottom(MarketMetricsSheet()) },
                    onClose = navigation::navigateUpSafely,
                )
            } else {
                PeriodSheetContent(
                    period = state.period,
                    isMaxAvailable = state.maxPeriodAvailable,
                    onSelectPeriod = viewModel::onSelectPeriod,
                    onClose = navigation::navigateUpSafely,
                )
            }
        }
    }
}

class MarketRankLimitSheet(private val viewModel: MarketHomeViewModel) : HSBottomSheet(SheetPresentation) {
    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        ComposeAppTheme {
            RankLimitSheetContent(
                selected = state.rankLimit,
                onSelect = {
                    viewModel.onSelectRankLimit(it)
                    navigation.navigateUpSafely()
                },
                onClose = navigation::navigateUpSafely,
            )
        }
    }
}

class MarketSortSheet(private val viewModel: MarketHomeViewModel) : HSBottomSheet(SheetPresentation) {
    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        ComposeAppTheme {
            SortSheetContent(
                choice = state.sorting.toChoice(),
                periodLabel = stringResource(state.period.labelRes()),
                onSelect = viewModel::onSelectSorting,
                onClose = navigation::navigateUpSafely,
            )
        }
    }
}

class MarketSettingsSheet : HSBottomSheet(SheetPresentation) {
    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel = koinViewModel<MarketSettingsViewModel>()
        val settings by viewModel.uiState.collectAsStateWithLifecycle()
        ComposeAppTheme {
            MarketSettingsSheetContent(
                settings = settings,
                onCollectionsChange = viewModel::onCollectionsChange,
                onSparklinesChange = viewModel::onSparklinesChange,
                onConfigure = { navigation.slideFromBottom(MarketMetricsSheet()) },
                onClose = navigation::navigateUpSafely,
            )
        }
    }
}

/** The draft of the list metrics: closing drops it, "Apply" saves it. */
class MarketMetricsSheet : HSBottomSheet(SheetPresentation) {
    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel = koinViewModel<MarketMetricsViewModel>()
        val draft by viewModel.uiState.collectAsStateWithLifecycle()
        ComposeAppTheme {
            MetricsSheetContent(
                draft = draft,
                actions = MetricsDraftActions(
                    onPageSize = viewModel::onPageSizeSelect,
                    onPreset = viewModel::onPresetSelect,
                    onReset = viewModel::onReset,
                    onMoveUp = viewModel::onMoveUp,
                    onMoveDown = viewModel::onMoveDown,
                    onRemove = viewModel::onRemove,
                    onAdd = viewModel::onAdd,
                    onApply = {
                        viewModel.apply()
                        navigation.navigateUpSafely()
                    },
                    onClose = navigation::navigateUpSafely,
                ),
            )
        }
    }
}

/** The whole pick behind "All N"; [onOpenFinance] is the way to the finance section for the P.CASH pick. */
class MarketPickPage(
    private val pick: PickKind,
    private val rankLimit: RankLimit,
    private val onOpenFinance: () -> Unit,
) : HSBottomSheet(SheetPresentation) {
    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel = koinViewModel<MarketPickViewModel> { parametersOf(pick, rankLimit) }
        val state by viewModel.uiState.collectAsStateWithLifecycle()
        ComposeAppTheme {
            MarketPickContent(
                state = state,
                actions = MarketPickActions(
                    onOpenCoin = { id, period ->
                        navigation.slideFromRightSafely(CoinPage(CoinFragmentInput(id, period = period.name)))
                    },
                    onSelectPeriod = viewModel::onSelectPeriod,
                    onSelectRankLimit = viewModel::onSelectRankLimit,
                    onShowMore = viewModel::onShowMore,
                    onRetry = viewModel::onRetry,
                    onOpenFinance = {
                        if (navigation.navigateUpSafely()) onOpenFinance()
                    },
                    onClose = navigation::navigateUpSafely,
                ),
            )
        }
    }
}
