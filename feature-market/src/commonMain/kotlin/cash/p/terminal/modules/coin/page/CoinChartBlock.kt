package cash.p.terminal.modules.coin.page

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.modules.market.chart.ChartColors
import cash.p.terminal.modules.market.chart.ChartLabels
import cash.p.terminal.modules.market.chart.ChartLine
import cash.p.terminal.modules.market.chart.ChartRangeStrip
import cash.p.terminal.modules.market.chart.ChartTimeLabels
import cash.p.terminal.modules.market.chart.MarketChart
import cash.p.terminal.modules.market.chart.PlottedSeries
import cash.p.terminal.modules.market.chart.plotSeriesIn
import cash.p.terminal.modules.market.home.LoadStatus
import cash.p.terminal.modules.market.home.MarketIcon
import cash.p.terminal.modules.market.home.MarketIconButton
import cash.p.terminal.modules.market.home.MarketText
import cash.p.terminal.modules.market.home.PillSegments
import cash.p.terminal.modules.market.home.itemBounds
import cash.p.terminal.modules.market.home.rememberItemBounds
import cash.p.terminal.modules.market.home.selectionTint
import cash.p.terminal.modules.market.home.slidingSelection
import cash.p.terminal.modules.market.home.color
import cash.p.terminal.modules.market.home.segmentRes
import cash.p.terminal.modules.market.home.textActionClickable
import cash.p.terminal.modules.market.home.topDivider
import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.resources.Button_Retry
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.coin_axis_note
import cash.p.terminal.resources.coin_best
import cash.p.terminal.resources.coin_best_rank
import cash.p.terminal.resources.coin_chart_collapse
import cash.p.terminal.resources.coin_chart_expand
import cash.p.terminal.resources.coin_chart_hybrid
import cash.p.terminal.resources.coin_chart_price
import cash.p.terminal.resources.coin_chart_rank
import cash.p.terminal.resources.coin_chart_settings
import cash.p.terminal.resources.coin_chart_unavailable
import cash.p.terminal.resources.coin_compare
import cash.p.terminal.resources.coin_end_compare
import cash.p.terminal.resources.coin_how_calculated
import cash.p.terminal.resources.coin_no_common_data
import cash.p.terminal.resources.coin_no_data
import cash.p.terminal.resources.coin_pair_rate
import cash.p.terminal.resources.coin_range_max
import cash.p.terminal.resources.coin_range_min
import cash.p.terminal.resources.coin_rank_by_cap
import cash.p.terminal.resources.coin_rank_unchanged
import cash.p.terminal.resources.coin_scale_joined
import cash.p.terminal.resources.coin_scale_separate
import cash.p.terminal.resources.coin_select_lines
import cash.p.terminal.resources.coin_swap_sides
import cash.p.terminal.resources.coin_table_period
import cash.p.terminal.resources.coin_toggle_bounds
import cash.p.terminal.resources.coin_unchanged
import cash.p.terminal.resources.coin_worst
import cash.p.terminal.resources.coin_worst_rank
import cash.p.terminal.resources.ic_manage_2_24
import cash.p.terminal.resources.ic_market_arrow_left_right
import cash.p.terminal.resources.ic_market_chart_line
import cash.p.terminal.resources.ic_market_chevron_down
import cash.p.terminal.resources.ic_market_circle_plus
import cash.p.terminal.resources.ic_market_eye
import cash.p.terminal.resources.ic_market_eye_off
import cash.p.terminal.resources.ic_market_info
import cash.p.terminal.resources.ic_market_link
import cash.p.terminal.resources.ic_market_maximize
import cash.p.terminal.resources.ic_market_minimize
import cash.p.terminal.resources.ic_market_unlink
import cash.p.terminal.resources.ic_market_x
import cash.p.terminal.resources.img_pcash_wordmark
import cash.p.terminal.resources.market_price_change_section
import cash.p.terminal.ui_compose.components.ButtonSecondaryDefault
import cash.p.terminal.ui_compose.components.HSCircularProgressIndicator
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private val ChartTypes = ChartMode.entries

private fun ChartMode.title(): StringResource = when (this) {
    ChartMode.Price -> Res.string.coin_chart_price
    ChartMode.Rank -> Res.string.coin_chart_rank
    ChartMode.Hybrid -> Res.string.coin_chart_hybrid
}

/** Type and period controls, the chart with its range and legend, the cards of the lines, the comparison table. */
@Composable
internal fun CoinChartBlock(
    state: CoinPageState,
    ui: CoinPageUi,
    actions: CoinPageActions,
    texts: CoinPageTexts,
) {
    val key = state.key
    val isPair = state.comparison != null
    val isSimplePrice = key.mode == ChartMode.Price && !isPair && !ui.isExpanded
    Column(Modifier.fillMaxWidth().padding(top = 9.dp).testTag("plotbox")) {
        ChartTypeSegments(key.mode, actions.onSelectMode)
        Spacer(Modifier.height(if (isSimplePrice) 9.dp else 4.dp))
        if (isSimplePrice) PeriodChangeRow(state, actions) else PeriodSegments(key, actions.onSelectPeriod)
        Spacer(Modifier.height(if (isSimplePrice) 3.dp else 2.dp))
        state.comparison?.let { PairCoinsRow(state, it, actions) }
        ChartToolsRow(state, ui, actions)
        ChartPlot(state, ui, actions, texts)
        if (ui.hasRangeStrip) ChartStrip(state, ui)
        ChartAxis(state, ui)
        if (isPair && key.mode != ChartMode.Hybrid) {
            ChartLegend(state, ui, actions)
            Spacer(Modifier.height(4.dp))
        }
        if (!isSimplePrice) ChartCards(state, ui, texts)
        state.comparison?.let { ChangeTable(state, it, actions) }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun ChartTypeSegments(selected: ChartMode, onSelect: (ChartMode) -> Unit) {
    val bounds = rememberItemBounds(ChartTypes.size)
    Row(
        modifier = Modifier.padding(horizontal = 12.dp).fillMaxWidth().height(46.dp).testTag("types")
            .clip(RoundedCornerShape(16.dp)).background(ComposeAppTheme.colors.surfacePrimary).padding(3.dp)
            .slidingSelection(bounds.getOrNull(ChartTypes.indexOf(selected)), 12.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        ChartTypes.forEachIndexed { index, mode ->
            val isSelected = mode == selected
            Box(
                modifier = Modifier.testTag("cmpmode:${mode.ordinal}")
                    .weight(if (mode == ChartMode.Hybrid) 1.35f else 1f).fillMaxHeight()
                    .itemBounds(bounds, index)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onSelect(mode) },
                contentAlignment = Alignment.Center,
            ) {
                MarketText(
                    text = stringResource(mode.title()),
                    style = ComposeAppTheme.typography.subhead1,
                    color = selectionTint(isSelected),
                    lineHeight = 17,
                )
            }
        }
    }
}

@Composable
private fun PeriodSegments(key: CoinPageKey, onSelect: (ChartPeriod) -> Unit) {
    PillSegments(
        options = ChartPeriod.entries,
        selected = key.period,
        label = { stringResource(it.segmentRes()) },
        onSelect = onSelect,
        itemTag = { "period:${it.ordinal}" },
        modifier = Modifier.padding(horizontal = 12.dp).fillMaxWidth().testTag("timebar"),
        spacing = 2.dp,
        isEnabled = key::canSelect,
    )
}

/** The six periods with the change over each of them. */
@Composable
private fun PeriodChangeRow(state: CoinPageState, actions: CoinPageActions) {
    val bounds = rememberItemBounds(state.changes.size)
    Row(
        modifier = Modifier.padding(horizontal = 7.dp).fillMaxWidth().height(54.dp).testTag("timebar")
            .slidingSelection(bounds.getOrNull(state.changes.indexOfFirst { it.period == state.key.period }), 12.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        state.changes.forEachIndexed { index, row ->
            val isSelected = row.period == state.key.period
            Column(
                modifier = Modifier.testTag("period:${row.period.ordinal}").weight(1f).fillMaxHeight()
                    .itemBounds(bounds, index)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { actions.onSelectPeriod(row.period) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
            ) {
                MarketText(
                    text = stringResource(row.period.segmentRes()),
                    style = ComposeAppTheme.typography.subhead1,
                    color = selectionTint(isSelected),
                    lineHeight = 17,
                )
                MarketText(
                    text = row.coinA.text,
                    style = ComposeAppTheme.typography.captionSB,
                    color = row.coinA.trend.color(),
                    lineHeight = 15,
                    modifier = Modifier.testTag("periodChange:${row.period.ordinal}"),
                )
            }
        }
    }
}

@Composable
private fun PairCoinsRow(state: CoinPageState, comparison: ComparisonState, actions: CoinPageActions) {
    Row(
        modifier = Modifier.padding(start = 12.dp, end = 7.dp).fillMaxWidth().height(44.dp).testTag("pairCoins"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SideButton(state.coin, PairSide.A, actions, Modifier.weight(1f))
        MarketIconButton(
            icon = Res.drawable.ic_market_arrow_left_right,
            label = stringResource(Res.string.coin_swap_sides),
            tint = ComposeAppTheme.colors.brandDefault,
            size = 44.dp, iconSize = 20.dp,
            onClick = actions.onSwapSides,
            modifier = Modifier.testTag("swap"),
        )
        SideButton(comparison.coinB, PairSide.B, actions, Modifier.weight(1f))
        MarketIconButton(
            icon = Res.drawable.ic_market_x,
            label = stringResource(Res.string.coin_end_compare),
            tint = ComposeAppTheme.colors.iconSecondary,
            size = 42.dp, height = 44.dp, iconSize = 19.dp,
            onClick = actions.onCloseComparison,
            modifier = Modifier.testTag("remove"),
        )
    }
}

@Composable
private fun SideButton(coin: CoinHeader, side: PairSide, actions: CoinPageActions, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.testTag("compare:${side.ordinal}").height(44.dp)
            .clip(RoundedCornerShape(12.dp)).background(ComposeAppTheme.colors.surfacePrimary)
            .clickable { actions.onReplaceSide(side) }.padding(horizontal = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        CoinAvatar(coin.imageUrl, 21)
        MarketText(
            text = coin.symbol,
            style = ComposeAppTheme.typography.subhead1,
            color = ComposeAppTheme.colors.textPrimary,
            lineHeight = 17,
        )
        MarketIcon(Res.drawable.ic_market_chevron_down, ComposeAppTheme.colors.textSecondary, 14.dp)
    }
}

@Composable
private fun ChartToolsRow(state: CoinPageState, ui: CoinPageUi, actions: CoinPageActions) {
    Row(
        modifier = Modifier.padding(start = 12.dp, end = 4.dp).fillMaxWidth().height(44.dp).testTag("tools"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) { ToolsSummary(state, actions) }
        MarketIconButton(
            icon = Res.drawable.ic_manage_2_24,
            label = stringResource(Res.string.coin_chart_settings),
            tint = ComposeAppTheme.colors.iconSecondary,
            size = 44.dp, iconSize = 22.dp,
            onClick = actions.onOpenChartSettings,
            modifier = Modifier.testTag("chartsettings"),
        )
        MarketIconButton(
            icon = if (ui.isExpanded) Res.drawable.ic_market_minimize else Res.drawable.ic_market_maximize,
            label = stringResource(if (ui.isExpanded) Res.string.coin_chart_collapse else Res.string.coin_chart_expand),
            tint = ComposeAppTheme.colors.iconSecondary,
            size = 44.dp, iconSize = 19.dp,
            onClick = { ui.isExpanded = !ui.isExpanded },
            modifier = Modifier.testTag("expand"),
        )
    }
}

@Composable
private fun ToolsSummary(state: CoinPageState, actions: CoinPageActions) {
    val colors = ComposeAppTheme.colors
    val comparison = state.comparison
    when {
        state.key.mode == ChartMode.Hybrid -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            KeyDot(stringResource(Res.string.coin_chart_price), state.coin.change.trend.color())
            KeyDot(stringResource(Res.string.coin_chart_rank), colors.chartSeriesB)
        }

        comparison != null && state.key.mode == ChartMode.Rank -> MarketText(
            text = stringResource(Res.string.coin_rank_by_cap),
            style = ComposeAppTheme.typography.subhead1,
            color = colors.textPrimary,
            lineHeight = 17,
        )

        comparison != null -> Row(
            modifier = Modifier.height(23.dp).testTag("unitValue"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            MarketText(
                text = stringResource(
                    Res.string.coin_pair_rate, state.coin.symbol, comparison.rate, comparison.coinB.symbol,
                ),
                style = ComposeAppTheme.typography.subhead1,
                color = colors.textPrimary,
                lineHeight = 17,
                modifier = Modifier.weight(1f, fill = false),
            )
            MarketText(
                text = comparison.change.text,
                style = ComposeAppTheme.typography.captionSB,
                color = comparison.change.trend.color(),
                lineHeight = 16,
            )
        }

        else -> Row(
            modifier = Modifier.testTag("compare").height(44.dp).textActionClickable(onClick = actions.onCompare),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            MarketIcon(Res.drawable.ic_market_circle_plus, colors.brandDefault, 19.dp)
            MarketText(
                text = stringResource(Res.string.coin_compare),
                style = ComposeAppTheme.typography.headline2,
                color = colors.brandDefault,
                lineHeight = 20,
            )
        }
    }
}

@Composable
private fun KeyDot(text: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(8.dp).background(color, CircleShape))
        MarketText(text, ComposeAppTheme.typography.subhead1, ComposeAppTheme.colors.textPrimary, 17)
    }
}

private fun plotHeight(state: CoinPageState, ui: CoinPageUi) = when {
    ui.isExpanded -> 392
    state.comparison != null -> 224
    else -> 246
}

@Composable
private fun chartColors() = with(ComposeAppTheme.colors) {
    ChartColors(
        guide = borderDivider, muted = textSecondary, background = backgroundBase,
        tooltip = surfaceElevated, tooltipText = textPrimary,
    )
}

@Composable
private fun chartLabels() = ChartLabels(
    highest = stringResource(Res.string.coin_range_max),
    lowest = stringResource(Res.string.coin_range_min),
    bestRank = stringResource(Res.string.coin_best_rank),
    worstRank = stringResource(Res.string.coin_worst_rank),
    rankUnchanged = stringResource(Res.string.coin_rank_unchanged),
)

@Composable
private fun ChartPlot(
    state: CoinPageState,
    ui: CoinPageUi,
    actions: CoinPageActions,
    texts: CoinPageTexts,
) {
    val chart = state.chart
    Box(
        modifier = Modifier.padding(horizontal = 12.dp).fillMaxWidth().height(plotHeight(state, ui).dp).testTag("plot"),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(Res.drawable.img_pcash_wordmark),
            contentDescription = null,
            modifier = Modifier.align(Alignment.TopCenter)
                .offset(y = (plotHeight(state, ui) * WATERMARK_TOP_FRACTION).dp)
                .fillMaxWidth(WATERMARK_WIDTH_FRACTION).aspectRatio(WATERMARK_RATIO).testTag("watermark"),
            colorFilter = ColorFilter.tint(ComposeAppTheme.colors.textPrimary, BlendMode.Modulate),
            alpha = WATERMARK_ALPHA,
        )
        val range = ui.visibleRange(chart.range)
        when {
            chart.notice == ChartNotice.SelectLines -> ChartMessage(stringResource(Res.string.coin_select_lines))
            chart.notice == ChartNotice.NoData -> ChartMessage(stringResource(Res.string.coin_no_data))
            chart.lines.isNotEmpty() && range != null -> {
                val lines = chartLines(state, ui)
                MarketChart(
                    lines = lines,
                    range = range,
                    labels = chartLabels(),
                    colors = chartColors(),
                    valueText = { line, value -> texts.chartText(chart.lines[lines.indexOf(line)].kind, value) },
                    timeText = { chartTimeText(state.key.period, it) },
                    modifier = Modifier.fillMaxSize(),
                    sharedScale = ui.isScaleJoined && state.key.mode == ChartMode.Rank,
                    showCurrent = ui.showCurrent,
                    showInnerGuides = state.comparison != null,
                )
                if (chart.notice == ChartNotice.NoCommonData) {
                    ChartMessage(stringResource(Res.string.coin_no_common_data), Modifier.align(Alignment.BottomCenter))
                }
            }

            chart.status == LoadStatus.Error -> ChartError(actions.onRetry)
            else -> HSCircularProgressIndicator()
        }
        if (chart.status == LoadStatus.Error && chart.lines.isNotEmpty()) {
            ChartError(actions.onRetry, Modifier.align(Alignment.BottomCenter))
        }
    }
}

private const val WATERMARK_ALPHA = 0.065f
private const val WATERMARK_WIDTH_FRACTION = 0.42f
private const val WATERMARK_RATIO = 440f / 104f
private const val WATERMARK_TOP_FRACTION = 0.43f

@Composable
private fun ChartMessage(text: String, modifier: Modifier = Modifier) {
    Column(modifier.padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        MarketIcon(Res.drawable.ic_market_chart_line, ComposeAppTheme.colors.textSecondary, 24.dp)
        Spacer(Modifier.height(8.dp))
        MarketText(
            text, ComposeAppTheme.typography.subhead2, ComposeAppTheme.colors.textSecondary, 18,
            textAlign = TextAlign.Center, maxLines = 2,
        )
    }
}

@Composable
private fun ChartError(onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.testTag("chartError"), horizontalAlignment = Alignment.CenterHorizontally) {
        MarketText(
            stringResource(Res.string.coin_chart_unavailable), ComposeAppTheme.typography.subhead2,
            ComposeAppTheme.colors.textSecondary, 18,
        )
        Spacer(Modifier.height(8.dp))
        ButtonSecondaryDefault(stringResource(Res.string.Button_Retry), onRetry)
    }
}

@Composable
private fun lineColor(state: CoinPageState, kind: ChartLineKind): Color = with(ComposeAppTheme.colors) {
    val isPair = state.comparison != null
    when (kind) {
        ChartLineKind.PriceA -> if (isPair) chartSeriesA else state.coin.change.trend.color()
        ChartLineKind.PriceB -> chartSeriesB
        ChartLineKind.Ratio -> chartRatio
        ChartLineKind.RankA -> if (isPair) chartSeriesA else chartSeriesB
        ChartLineKind.RankB -> chartSeriesB
    }
}

@Composable
private fun lineName(state: CoinPageState, line: CoinChartLine): String = when {
    state.key.mode != ChartMode.Hybrid -> line.name
    line.kind == ChartLineKind.PriceA -> stringResource(Res.string.coin_chart_price)
    else -> stringResource(Res.string.coin_chart_rank)
}

@Composable
private fun chartLines(state: CoinPageState, ui: CoinPageUi): List<ChartLine> = state.chart.lines.map { line ->
    ChartLine(
        name = lineName(state, line),
        series = line.series,
        color = lineColor(state, line.kind),
        showExtremes = ui.showExtremes && line.kind !in ui.hiddenBounds,
        showName = state.comparison != null && line.kind != ChartLineKind.Ratio,
        atBottom = line.kind == ChartLineKind.Ratio,
    )
}

@Composable
private fun ChartStrip(state: CoinPageState, ui: CoinPageUi) {
    val series = state.chart.lines.firstOrNull()?.series ?: return
    ChartRangeStrip(
        series = series,
        selection = ui.selection,
        colors = chartColors(),
        onSelectionChange = { ui.selection = it },
        modifier = Modifier.padding(start = 12.dp, top = 5.dp, end = 12.dp, bottom = 8.dp).testTag("strip"),
    )
}

@Composable
private fun ChartAxis(state: CoinPageState, ui: CoinPageUi) {
    val range = ui.visibleRange(state.chart.range) ?: return
    Box(Modifier.padding(horizontal = 12.dp).fillMaxWidth().height(20.8.dp).testTag("times").padding(top = 5.dp)) {
        ChartTimeLabels(
            range = range,
            color = ComposeAppTheme.colors.textSecondary,
            timeText = { chartTimeText(state.key.period, it) },
        )
    }
}

@Composable
private fun ChartLegend(state: CoinPageState, ui: CoinPageUi, actions: CoinPageActions) = Column(
    Modifier.padding(top = 8.dp),
) {
    Row(
        modifier = Modifier.padding(horizontal = 12.dp).fillMaxWidth().height(44.dp).testTag("legend"),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        state.chart.legend.forEachIndexed { index, item ->
            val weight = if (item.kind == ChartLineKind.Ratio) 1.28f else 1f
            LegendChip(item, index, actions, Modifier.weight(weight))
        }
        if (state.key.mode == ChartMode.Rank) {
            val isJoined = ui.isScaleJoined
            Row(
                modifier = Modifier.testTag("join").weight(1.28f).height(44.dp)
                    .clickable { ui.isScaleJoined = !isJoined },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                MarketIcon(
                    if (isJoined) Res.drawable.ic_market_link else Res.drawable.ic_market_unlink,
                    ComposeAppTheme.colors.brandDefault, 14.dp,
                )
                Spacer(Modifier.width(6.dp))
                MarketText(
                    stringResource(if (isJoined) Res.string.coin_scale_joined else Res.string.coin_scale_separate),
                    ComposeAppTheme.typography.caption, ComposeAppTheme.colors.brandDefault, 16,
                )
            }
        }
    }
    if (state.key.mode == ChartMode.Price && state.chart.lines.size > 1) {
        MarketText(
            text = stringResource(Res.string.coin_axis_note),
            style = ComposeAppTheme.typography.caption,
            color = ComposeAppTheme.colors.textSecondary,
            lineHeight = 16,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().testTag("axisNote"),
        )
    }
}

@Composable
private fun LegendChip(item: LegendItem, index: Int, actions: CoinPageActions, modifier: Modifier = Modifier) {
    val colors = ComposeAppTheme.colors
    val (tint, wash) = when (item.kind) {
        ChartLineKind.PriceA, ChartLineKind.RankA -> colors.chartSeriesA to colors.chartSeriesA12
        ChartLineKind.PriceB, ChartLineKind.RankB -> colors.chartSeriesB to colors.chartSeriesB12
        ChartLineKind.Ratio -> colors.chartRatio to colors.chartRatio12
    }
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = modifier.testTag("line:$index").fillMaxHeight().clip(shape)
            .background(if (item.isVisible) wash else colors.surfacePrimary)
            .then(if (item.isVisible) Modifier.border(1.dp, tint, shape) else Modifier)
            .clickable { actions.onToggleLine(item.kind) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        val dot = Modifier.size(8.dp)
        Box(if (item.isVisible) dot.background(tint, CircleShape) else dot.border(1.6.dp, tint, CircleShape))
        Spacer(Modifier.width(7.dp))
        MarketText(
            text = item.name,
            style = if (item.isVisible) ComposeAppTheme.typography.captionSB else ComposeAppTheme.typography.caption,
            color = if (item.isVisible) colors.textPrimary else colors.textSecondary,
            lineHeight = 16,
        )
    }
}

@Composable
private fun ChartCards(
    state: CoinPageState,
    ui: CoinPageUi,
    texts: CoinPageTexts,
) {
    val range = ui.visibleRange(state.chart.range) ?: return
    val lines = state.chart.lines
    val plotted = plotSeriesIn(range, lines.map { it.series }, sharedScale = false)
    Column(Modifier.padding(horizontal = 12.dp).padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        lines.zip(plotted).forEach { (line, series) ->
            if (series != null) LineCard(state, ui, line, series, texts)
        }
    }
}

@Composable
private fun LineCard(
    state: CoinPageState,
    ui: CoinPageUi,
    line: CoinChartLine,
    plotted: PlottedSeries,
    texts: CoinPageTexts,
) {
    val colors = ComposeAppTheme.colors
    val isRank = plotted.isRank
    val isSteady = plotted.isFlat
    val color = lineColor(state, line.kind)
    Column(
        Modifier.fillMaxWidth().testTag("range").clip(RoundedCornerShape(12.dp)).background(colors.surfacePrimary)
            .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 12.dp),
    ) {
        CardTitle(state, ui, line, texts.chartText(line.kind, plotted.current), !isSteady && ui.showExtremes)
        if (isSteady) {
            Spacer(Modifier.height(2.dp))
            MarketText(
                stringResource(if (isRank) Res.string.coin_rank_unchanged else Res.string.coin_unchanged),
                ComposeAppTheme.typography.subhead2, colors.textSecondary, 17,
            )
        } else {
            RangeTrack(plotted, color, isRank)
            Row(
                Modifier.fillMaxWidth().padding(end = 6.dp).height(18.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                // The best rank is the lowest number.
                RangeEnd(texts.chartText(line.kind, plotted.lowest))
                RangeEnd(texts.chartText(line.kind, plotted.highest))
            }
        }
    }
}

@Composable
private fun RangeEnd(text: String) =
    MarketText(text, ComposeAppTheme.typography.subhead2, ComposeAppTheme.colors.textPrimary, 18)

@Composable
private fun CardTitle(
    state: CoinPageState,
    ui: CoinPageUi,
    line: CoinChartLine,
    value: String,
    hasEye: Boolean,
) {
    val color = lineColor(state, line.kind)
    val isRatio = line.kind == ChartLineKind.Ratio
    val titleHeight = if (hasEye) 44.dp else 21.dp
    Row(
        Modifier.fillMaxWidth().height(titleHeight),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (isRatio) {
            Box(Modifier.size(30.dp, 21.dp)) {
                CoinAvatar(state.coin.imageUrl, 21)
                CoinAvatar(state.comparison?.coinB?.imageUrl, 21, Modifier.padding(start = 10.dp))
            }
        } else {
            val isSideB = line.kind == ChartLineKind.PriceB || line.kind == ChartLineKind.RankB
            CoinAvatar(if (isSideB) state.comparison?.coinB?.imageUrl else state.coin.imageUrl, 21)
        }
        Spacer(Modifier.width(8.dp))
        val name = lineName(state, line)
        if (isRatio) {
            Column(Modifier.weight(1f)) {
                CardName(name, color)
                MarketText(value, ComposeAppTheme.typography.subhead2, ComposeAppTheme.colors.textPrimary, 18)
            }
        } else {
            CardName(name, color, Modifier.weight(1f))
            MarketText(value, ComposeAppTheme.typography.subhead2, ComposeAppTheme.colors.textPrimary, 18)
        }
        if (hasEye) {
            val isHidden = line.kind in ui.hiddenBounds
            MarketIconButton(
                icon = if (isHidden) Res.drawable.ic_market_eye else Res.drawable.ic_market_eye_off,
                label = stringResource(Res.string.coin_toggle_bounds, name),
                tint = ComposeAppTheme.colors.iconSecondary,
                size = 44.dp, iconSize = 16.dp,
                onClick = { ui.toggleBounds(line.kind) },
                modifier = Modifier.testTag("eye:${line.kind.ordinal}"),
            )
        }
    }
}

@Composable
private fun CardName(name: String, color: Color, modifier: Modifier = Modifier) {
    MarketText(name, ComposeAppTheme.typography.subhead1, color, 18, modifier)
}

@Composable
private fun RangeTrack(plotted: PlottedSeries, color: Color, isRank: Boolean) {
    val colors = ComposeAppTheme.colors
    Row(Modifier.fillMaxWidth().padding(end = 6.dp).height(18.dp), verticalAlignment = Alignment.CenterVertically) {
        MarketText(
            stringResource(if (isRank) Res.string.coin_best else Res.string.coin_range_min),
            ComposeAppTheme.typography.caption, colors.textSecondary, 18,
        )
        Box(
            Modifier.weight(1f).padding(horizontal = 8.dp).height(4.dp).clip(RoundedCornerShape(2.dp))
                .background(colors.borderDivider),
        ) {
            Box(
                Modifier.fillMaxHeight().fillMaxWidth(plotted.position.coerceIn(0.02f, 1f))
                    .background(Brush.horizontalGradient(listOf(colors.transparent, color))),
            )
        }
        MarketText(
            stringResource(if (isRank) Res.string.coin_worst else Res.string.coin_range_max),
            ComposeAppTheme.typography.caption, colors.textSecondary, 18,
        )
    }
}

@Composable
private fun ChangeTable(state: CoinPageState, comparison: ComparisonState, actions: CoinPageActions) = Column(
    Modifier.padding(start = 12.dp, top = 17.dp, end = 12.dp, bottom = 15.dp),
) {
    val colors = ComposeAppTheme.colors
    val names = listOf(state.coin.symbol, comparison.coinB.symbol, "${state.coin.symbol}/${comparison.coinB.symbol}")
    val tints = listOf(colors.chartSeriesA, colors.chartSeriesB, colors.chartRatio)
    Row(
        modifier = Modifier.fillMaxWidth().height(44.dp).testTag("tableTitle"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MarketText(
            stringResource(Res.string.market_price_change_section), ComposeAppTheme.typography.headline2,
            colors.textPrimary, 21, Modifier.weight(1f),
        )
        MarketIconButton(
            icon = Res.drawable.ic_market_info,
            label = stringResource(Res.string.coin_how_calculated),
            tint = colors.iconSecondary,
            size = 44.dp, iconSize = 18.dp,
            onClick = actions.onExplainChange,
            modifier = Modifier.testTag("explain"),
        )
    }
    Column(
        Modifier.fillMaxWidth().testTag("table").clip(RoundedCornerShape(12.dp))
            .background(colors.surfacePrimary).padding(horizontal = 5.dp, vertical = 1.dp),
    ) {
        TableRow(
            cells = listOf(stringResource(Res.string.coin_table_period)) + names,
            colors = listOf(colors.textSecondary) + tints,
            isHeader = true,
            isCurrent = false,
            modifier = Modifier.testTag("tableHead"),
        )
        state.changes.forEach { row ->
            val period = stringResource(row.period.segmentRes())
            val texts = listOf(period, row.coinA.text, row.coinB?.text, row.ratio?.text)
            val trends = listOf(null, row.coinA.trend, row.coinB?.trend, row.ratio?.trend)
            TableRow(
                cells = texts.map { it ?: "" },
                colors = trends.map { it?.color() ?: colors.textSecondary },
                isHeader = false,
                isCurrent = row.period == state.key.period,
                modifier = Modifier.testTag("pickperiod:${row.period.ordinal}").topDivider(colors.borderDivider)
                    .clickable(enabled = row.canSelect) { actions.onSelectPeriod(row.period) },
            )
        }
    }
}

@Composable
private fun TableRow(
    cells: List<String>,
    colors: List<Color>,
    isHeader: Boolean,
    isCurrent: Boolean,
    modifier: Modifier = Modifier,
) {
    val theme = ComposeAppTheme.colors
    Row(
        modifier = modifier.fillMaxWidth().height(44.dp)
            .background(if (isCurrent) theme.brandDefault15 else theme.transparent),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        cells.forEachIndexed { index, text ->
            val tint = if (isCurrent && index == 0) theme.brandDefault else colors[index]
            MarketText(
                text = text,
                style = if (isHeader || isCurrent && index == 0) ComposeAppTheme.typography.captionSB
                else ComposeAppTheme.typography.caption,
                color = tint,
                lineHeight = 16,
                textAlign = if (index == 0) TextAlign.Start else TextAlign.End,
                modifier = (if (index == 0) Modifier.width(36.dp) else Modifier.weight(if (index == 3) 1.3f else 1f)),
            )
        }
    }
}

@Preview
@Composable
private fun CoinChartBlockPreview() {
    ComposeAppTheme {
        CoinChartBlock(CoinPageSamples.pair, CoinPageUi(), CoinPageActions(), CoinPageSamples.texts)
    }
}
