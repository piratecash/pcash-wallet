package cash.p.terminal.modules.market.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cash.p.terminal.modules.market.settings.MarketMetric
import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.resources.Button_Done
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ic_market_chevron_right
import cash.p.terminal.resources.market_configure_metrics
import cash.p.terminal.resources.market_list_metric_section
import cash.p.terminal.resources.market_periods_title
import cash.p.terminal.resources.market_price_change_section
import cash.p.terminal.resources.market_rank_limit_title
import cash.p.terminal.resources.market_sort_asc
import cash.p.terminal.resources.market_sort_desc
import cash.p.terminal.resources.market_sort_order
import cash.p.terminal.resources.market_sort_title
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.stringResource

@Composable
private fun PeriodSegments(selected: ChartPeriod, isMaxAvailable: Boolean, onSelect: (ChartPeriod) -> Unit) {
    SheetSectionTitle(stringResource(Res.string.market_price_change_section))
    SegmentedControl(
        options = ChartPeriod.entries,
        selected = selected,
        label = { stringResource(it.segmentRes()) },
        onSelect = onSelect,
        isEnabled = { it != ChartPeriod.MAX || isMaxAvailable },
    )
}

/** Period of the dynamics only: opened from the caption of the picks. */
@Composable
fun PeriodSheetContent(
    period: ChartPeriod,
    isMaxAvailable: Boolean,
    onSelectPeriod: (ChartPeriod) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    MarketSheetFrame(
        title = stringResource(Res.string.market_periods_title),
        onClose = onClose,
        modifier = modifier,
        footer = { MarketSheetButton(stringResource(Res.string.Button_Done), onClose) },
    ) {
        PeriodSegments(period, isMaxAvailable, onSelectPeriod)
    }
}

/** Period and the metric of the list column: opened from the list bar. */
@Composable
fun MetricMenuSheetContent(
    state: MarketHomeState,
    onSelectPeriod: (ChartPeriod) -> Unit,
    onSelectMetric: (MarketMetric) -> Unit,
    onConfigure: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    MarketSheetFrame(
        title = stringResource(Res.string.market_periods_title),
        onClose = onClose,
        modifier = modifier,
        footer = { MarketSheetButton(stringResource(Res.string.Button_Done), onClose) },
    ) {
        PeriodSegments(state.period, state.maxPeriodAvailable, onSelectPeriod)
        SheetSectionTitle(stringResource(Res.string.market_list_metric_section))
        state.metrics.forEach { metric ->
            SheetOption(stringResource(metric.titleRes()), metric == state.activeMetric, { onSelectMetric(metric) })
        }
        ConfigureOption(onConfigure)
    }
}

@Composable
internal fun ConfigureOption(onClick: () -> Unit) {
    SheetOption(
        text = stringResource(Res.string.market_configure_metrics),
        selected = false,
        onClick = onClick,
        trailing = {
            MarketIcon(Res.drawable.ic_market_chevron_right, ComposeAppTheme.colors.textPrimary, 19.dp)
        },
    )
}

@Composable
fun RankLimitSheetContent(
    selected: RankLimit,
    onSelect: (RankLimit) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    MarketSheetFrame(
        title = stringResource(Res.string.market_rank_limit_title),
        onClose = onClose,
        modifier = modifier,
    ) {
        RankLimit.entries.forEach { limit ->
            SheetOption(limit.label(), limit == selected, { onSelect(limit) })
        }
    }
}

@Composable
fun SortSheetContent(
    choice: SortChoice,
    periodLabel: String,
    onSelect: (SortChoice) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    MarketSheetFrame(
        title = stringResource(Res.string.market_sort_title),
        onClose = onClose,
        modifier = modifier,
        footer = { MarketSheetButton(stringResource(Res.string.Button_Done), onClose) },
    ) {
        SortKind.entries.forEach { kind ->
            val next = choice.copy(kind = kind)
            SheetOption(next.label(periodLabel), choice.kind == kind, { onSelect(next) })
        }
        SheetSectionTitle(stringResource(Res.string.market_sort_order))
        SegmentedControl(
            options = listOf(true, false),
            selected = choice.descending,
            label = {
                stringResource(if (it) Res.string.market_sort_desc else Res.string.market_sort_asc)
            },
            onSelect = { onSelect(choice.copy(descending = it)) },
        )
    }
}
