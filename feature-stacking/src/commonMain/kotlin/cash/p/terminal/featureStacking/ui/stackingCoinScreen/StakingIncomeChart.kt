package cash.p.terminal.featureStacking.ui.stackingCoinScreen

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cash.p.terminal.featureStacking.ui.StakingChartDisplayMode
import cash.p.terminal.resources.Button_Retry
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.day_period
import cash.p.terminal.resources.month_period
import cash.p.terminal.resources.staking_chart_empty
import cash.p.terminal.resources.staking_chart_mode_both
import cash.p.terminal.resources.staking_chart_no_fiat_estimate
import cash.p.terminal.resources.staking_chart_periods
import cash.p.terminal.resources.staking_chart_slider
import cash.p.terminal.resources.staking_chart_unavailable
import cash.p.terminal.resources.staking_chart_units
import cash.p.terminal.resources.week_period
import cash.p.terminal.resources.year_period
import cash.p.terminal.featureStacking.ui.staking.StackingType
import cash.p.terminal.ui_compose.components.ButtonSecondaryDefault
import cash.p.terminal.ui_compose.components.HSCircularProgressIndicator
import cash.p.terminal.ui_compose.components.plateBackground
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.stringResource
import java.math.BigDecimal
import kotlin.math.roundToInt

private const val DESIGN_PLOT_HEIGHT = 130f
private const val GRID_LINE_COUNT = 3
private val CHART_BOX_HEIGHT = 180.dp
private val PLOT_HEIGHT = DESIGN_PLOT_HEIGHT.dp
private val LABEL_BAND_TOP = 24.dp
private val LABEL_HEIGHT = 20.dp
private val HEADLINE_HEIGHT = 30.dp
private const val DAY_TICKS = 5
private const val OTHER_TICKS = 4
private const val AREA_ALPHA = .42f

@Composable
internal fun StakingIncomeChart(chart: StakingChartUi, actions: StackingCoinActions, modifier: Modifier = Modifier) {
    val window = chart.current
    Column(modifier = modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
        UnitSwitch(chart, actions::onSelectChartUnit)
        when {
            window.status == ChartStatus.LOADING -> ChartMessage { HSCircularProgressIndicator() }
            window.status == ChartStatus.ERROR -> ChartMessage {
                Text(
                    text = stringResource(Res.string.staking_chart_unavailable),
                    style = ComposeAppTheme.typography.subhead2,
                    color = ComposeAppTheme.colors.textSecondary,
                )
                ButtonSecondaryDefault(
                    title = stringResource(Res.string.Button_Retry),
                    onClick = actions::onRetryChart,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }

            window.points.isEmpty() -> ChartMessage { ChartNote(stringResource(Res.string.staking_chart_empty)) }
            chart.unit != StakingChartDisplayMode.COINS && window.noEstimate -> ChartMessage {
                ChartNote(stringResource(Res.string.staking_chart_no_fiat_estimate, chart.labels.currency.code))
            }

            else -> ChartPlot(chart, window.points)
        }
        PeriodSwitch(chart.window, actions::onSelectChartWindow)
    }
}

@Composable
private fun ChartNote(text: String) {
    Text(
        text = text,
        style = ComposeAppTheme.typography.subhead2,
        color = ComposeAppTheme.colors.textSecondary,
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun ChartMessage(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = CHART_BOX_HEIGHT),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) { content() }
}

@Composable
private fun UnitSwitch(chart: StakingChartUi, onSelect: (StakingChartDisplayMode) -> Unit) {
    val modes = StakingChartDisplayMode.entries
    val titles = listOf(
        chart.labels.ticker,
        chart.labels.currency.code,
        stringResource(Res.string.staking_chart_mode_both),
    )
    SlidingSwitch(
        titles = titles,
        selectedIndex = modes.indexOf(chart.unit),
        groupLabel = stringResource(Res.string.staking_chart_units),
        style = SlidingSwitchStyle(
            shape = RoundedCornerShape(10.dp),
            highlight = ComposeAppTheme.colors.surfaceElevated,
            selectedText = ComposeAppTheme.colors.textPrimary,
            elevation = 2.dp,
            gap = 3.dp,
            verticalInset = 4.dp,
        ),
        onSelect = { onSelect(modes[it]) },
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(13.dp))
            .background(plateBackground())
            .padding(horizontal = 4.dp),
    )
}

@Composable
private fun PeriodSwitch(selected: StakingChartWindow, onSelect: (StakingChartWindow) -> Unit) {
    val windows = StakingChartWindow.entries
    SlidingSwitch(
        titles = windows.map { stringResource(it.titleRes()) },
        selectedIndex = windows.indexOf(selected),
        groupLabel = stringResource(Res.string.staking_chart_periods),
        style = SlidingSwitchStyle(
            shape = RoundedCornerShape(18.dp),
            highlight = ComposeAppTheme.colors.brandDefault18,
            selectedText = ComposeAppTheme.colors.brandDefault,
            selectedWeight = FontWeight.SemiBold,
            gap = 2.dp,
            verticalInset = 5.dp,
        ),
        onSelect = { onSelect(windows[it]) },
        modifier = Modifier.padding(top = 8.dp).fillMaxWidth(),
    )
}

private fun StakingChartWindow.titleRes() = when (this) {
    StakingChartWindow.DAY -> Res.string.day_period
    StakingChartWindow.WEEK -> Res.string.week_period
    StakingChartWindow.MONTH -> Res.string.month_period
    StakingChartWindow.YEAR -> Res.string.year_period
}

/** Values of the plotted series as doubles: only the shape is drawn, so precision beyond a pixel does not matter. */
private class ChartSeries(points: List<StakingChartPoint>, unit: StakingChartDisplayMode) {
    val primaryIsFiat = unit == StakingChartDisplayMode.FIAT
    val primary = points.map { if (primaryIsFiat) it.fiat.orZero() else it.coins.toDouble() }
    val secondary = points.takeIf { unit == StakingChartDisplayMode.BOTH }?.map { it.fiat.orZero() }
    val count get() = primary.size

    private fun BigDecimal?.orZero() = this?.toDouble() ?: 0.0
}

@Suppress("MultipleEmitters")
@Composable
private fun ChartPlot(chart: StakingChartUi, points: List<StakingChartPoint>) {
    val labels = chart.labels
    val series = remember(points, chart.unit) { ChartSeries(points, chart.unit) }
    val selectedState = remember(chart.window) { mutableIntStateOf(NOTHING_SELECTED) }
    val selected = selectedState.intValue
    val shown = if (selected in points.indices) selected else points.lastIndex
    ChartHeadline(chart, points[shown], chart.changePercent(shown))
    Text(
        text = labels.dateTime(chart.window, points[shown]),
        style = ComposeAppTheme.typography.subhead2,
        color = if (selected >= 0) ComposeAppTheme.colors.textPrimary else ComposeAppTheme.colors.textSecondary,
        modifier = Modifier.padding(top = 5.dp, bottom = 2.dp),
    )
    val sliderLabel = stringResource(Res.string.staking_chart_slider)
    val valueText = labels.dateTime(chart.window, points[shown]) +
        if (chart.hidden) "" else ", ${headlineText(chart, points[shown])}"
    Box(
        modifier = Modifier
            .padding(top = 10.dp)
            .fillMaxWidth()
            .height(CHART_BOX_HEIGHT)
            .semantics {
                contentDescription = sliderLabel
                stateDescription = valueText
                progressBarRangeInfo =
                    ProgressBarRangeInfo(shown.toFloat(), 0f..points.lastIndex.toFloat(), points.size - 2)
                setProgress { value ->
                    selectedState.intValue = value.roundToInt().coerceIn(0, points.lastIndex)
                    true
                }
            },
    ) {
        AxisLabels(chart, points, top = true, modifier = Modifier.align(Alignment.TopStart))
        PlotCanvas(series, selectedState, Modifier.padding(top = LABEL_BAND_TOP).height(PLOT_HEIGHT))
        AxisLabels(chart, points, top = false, modifier = Modifier.align(Alignment.BottomStart).padding(bottom = 2.dp))
    }
    TickRow(chart, points)
}

private const val NOTHING_SELECTED = -1

@Composable
private fun headlineText(chart: StakingChartUi, point: StakingChartPoint): String = when (chart.unit) {
    StakingChartDisplayMode.COINS -> chart.labels.coins(point.coins)
    StakingChartDisplayMode.FIAT -> chart.labels.fiat(point.fiat).orEmpty()
    StakingChartDisplayMode.BOTH -> "${chart.labels.coins(point.coins)}, ${chart.labels.fiat(point.fiat).orEmpty()}"
}

@Composable
private fun ChartHeadline(chart: StakingChartUi, point: StakingChartPoint, change: BigDecimal?) {
    val labels = chart.labels
    Row(
        modifier = Modifier.padding(top = 18.dp).fillMaxWidth().defaultMinSize(minHeight = HEADLINE_HEIGHT),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (chart.unit == StakingChartDisplayMode.BOTH && !chart.hidden) {
            LegendValue(
                labels.coins(point.coins),
                ComposeAppTheme.colors.statusSuccess,
                CircleShape,
                Modifier.weight(1f),
            )
            LegendValue(
                labels.fiat(point.fiat).orEmpty(),
                ComposeAppTheme.colors.brandDefault,
                RoundedCornerShape(2.dp),
                Modifier.weight(1f),
            )
        } else {
            HeadlineValue(if (chart.hidden) HIDDEN_VALUE else headlineText(chart, point), Modifier.weight(1f))
            change?.let {
                Text(
                    text = labels.change(it),
                    style = ComposeAppTheme.typography.body.copy(fontWeight = FontWeight.Medium),
                    color = if (it.signum() < 0) {
                        ComposeAppTheme.colors.statusError
                    } else {
                        ComposeAppTheme.colors.statusSuccess
                    },
                )
            }
        }
    }
}

@Composable
private fun HeadlineValue(text: String, modifier: Modifier = Modifier) {
    BasicText(
        text = text,
        style = ComposeAppTheme.typography.title3.copy(color = ComposeAppTheme.colors.textPrimary),
        maxLines = 1,
        autoSize = TextAutoSize.StepBased(minFontSize = 14.sp, maxFontSize = 24.sp, stepSize = 1.sp),
        modifier = modifier,
    )
}

@Composable
private fun LegendValue(text: String, color: Color, shape: Shape, modifier: Modifier = Modifier) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(shape).background(color))
        Text(
            text = text,
            style = ComposeAppTheme.typography.subhead1,
            color = ComposeAppTheme.colors.textPrimary,
            maxLines = 1,
            modifier = Modifier.padding(start = 6.dp),
        )
    }
}

@Composable
private fun AxisLabels(
    chart: StakingChartUi,
    points: List<StakingChartPoint>,
    top: Boolean,
    modifier: Modifier = Modifier,
) {
    val labels = chart.labels
    val edge: (List<BigDecimal>) -> BigDecimal = { if (top) it.max() else it.min() }
    val coins = edge(points.map { it.coins })
    val fiat = points.mapNotNull { it.fiat }.takeIf { it.isNotEmpty() }?.let(edge)
    val primary = when (chart.unit) {
        StakingChartDisplayMode.FIAT -> fiat?.let(labels::axisFiat)
        else -> labels.axisCoins(coins)
    }
    val secondary = fiat?.takeIf { chart.unit == StakingChartDisplayMode.BOTH }?.let(labels::axisFiat)
    Row(
        modifier = modifier.fillMaxWidth().height(LABEL_HEIGHT),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AxisLabel(primary.orEmpty())
        Box(Modifier.weight(1f))
        AxisLabel(secondary.orEmpty())
    }
}

@Composable
private fun AxisLabel(text: String) {
    Text(
        text = text,
        style = ComposeAppTheme.typography.caption,
        color = ComposeAppTheme.colors.textSecondary,
        maxLines = 1,
    )
}

@Composable
private fun TickRow(chart: StakingChartUi, points: List<StakingChartPoint>) {
    val indices = chartTickIndices(chart.window, points.size)
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 5.dp, bottom = 3.dp),
        horizontalArrangement = if (indices.size == 1) Arrangement.Center else Arrangement.SpaceBetween,
    ) {
        indices.forEach { AxisLabel(chart.labels.tick(chart.window, points[it])) }
    }
}

@Composable
private fun PlotCanvas(series: ChartSeries, selectedState: MutableIntState, modifier: Modifier = Modifier) {
    val colors = ComposeAppTheme.colors
    val primaryColor = if (series.primaryIsFiat) colors.brandDefault else colors.statusSuccess
    val secondaryColor = colors.brandDefault
    Box(
        modifier = modifier
            .fillMaxWidth()
            .pointerInput(series) {
                detectTapGestures { offset ->
                    val index = series.indexAt(offset.x, size.width.toFloat(), size.height / DESIGN_PLOT_HEIGHT)
                    selectedState.intValue = if (selectedState.intValue == index) NOTHING_SELECTED else index
                }
            }
            .pointerInput(series) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    val scale = size.height / DESIGN_PLOT_HEIGHT
                    selectedState.intValue = series.indexAt(change.position.x, size.width.toFloat(), scale)
                }
            }
            .drawWithCache {
                val scale = size.height / DESIGN_PLOT_HEIGHT
                val primaryXy = series.coordinates(series.primary, size.width, scale)
                val secondaryXy = series.secondary?.let { series.coordinates(it, size.width, scale) }
                val area = Brush.verticalGradient(listOf(primaryColor, colors.transparent), 0f, size.height)
                val primaryPath = primaryXy.linePath()
                val areaPath = primaryXy.areaPath(size.height)
                val secondaryPath = secondaryXy?.linePath()
                onDrawBehind {
                    drawGrid(colors.borderDivider, scale)
                    if (primaryXy.size == 1) {
                        drawCircle(primaryColor, radius = 3.5f * scale, center = primaryXy.first())
                    } else {
                        drawPath(areaPath, area, alpha = AREA_ALPHA)
                        drawPath(primaryPath, primaryColor, style = Stroke(1.85f * scale, join = StrokeJoin.Round))
                        secondaryPath?.let {
                            val dash = PathEffect.dashPathEffect(floatArrayOf(5 * scale, 3 * scale))
                            val stroke = Stroke(1.7f * scale, join = StrokeJoin.Round, pathEffect = dash)
                            drawPath(it, secondaryColor, style = stroke)
                        }
                    }
                    selectedState.intValue.takeIf { it in primaryXy.indices }?.let { index ->
                        drawMarker(primaryXy[index], primaryColor, colors.textSecondary, colors.backgroundBase, scale)
                        secondaryXy?.let { drawDot(it[index], secondaryColor, colors.backgroundBase, scale) }
                    }
                }
            },
    )
}

private fun ChartSeries.coordinates(values: List<Double>, width: Float, scale: Float): List<Offset> {
    val min = values.min()
    val range = (values.max() - min).takeIf { it != 0.0 } ?: 1.0
    return values.mapIndexed { index, value ->
        Offset(xAt(index, width, scale), ((126 - (value - min) / range * 122) * scale).toFloat())
    }
}

private fun ChartSeries.xAt(index: Int, width: Float, scale: Float) =
    if (count == 1) width / 2 else 4 * scale + (width - 8 * scale) * index / (count - 1)

private fun ChartSeries.indexAt(x: Float, width: Float, scale: Float) = chartIndexAt(x, width, scale, count)

/** Point nearest to [x] on a plot whose points sit between 4 and `width - 4` design units. */
internal fun chartIndexAt(x: Float, width: Float, scale: Float, count: Int): Int {
    if (count == 1) return 0
    return ((x - 4 * scale) / (width - 8 * scale) * (count - 1)).roundToInt().coerceIn(0, count - 1)
}

/** Evenly spread labelled points; a short series gets fewer labels instead of repeated ones. */
internal fun chartTickIndices(window: StakingChartWindow, count: Int): List<Int> {
    val tickCount = if (window == StakingChartWindow.DAY) DAY_TICKS else OTHER_TICKS
    return List(tickCount) { ((count - 1) * it / (tickCount - 1).toFloat()).roundToInt() }.distinct()
}

private fun List<Offset>.linePath() = Path().also { path ->
    forEachIndexed { index, point -> if (index == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y) }
}

private fun List<Offset>.areaPath(bottom: Float) = linePath().also {
    it.lineTo(last().x, bottom)
    it.lineTo(first().x, bottom)
    it.close()
}

private fun DrawScope.drawGrid(color: Color, scale: Float) {
    val dash = PathEffect.dashPathEffect(floatArrayOf(4 * scale, 4 * scale))
    repeat(GRID_LINE_COUNT) {
        val y = size.height / (GRID_LINE_COUNT - 1) * it
        drawLine(color, Offset(0f, y), Offset(size.width, y), strokeWidth = scale, pathEffect = dash)
    }
}

private fun DrawScope.drawMarker(
    point: Offset,
    color: Color,
    lineColor: Color,
    paper: Color,
    scale: Float,
) {
    val dash = PathEffect.dashPathEffect(floatArrayOf(4 * scale, 4 * scale))
    drawLine(lineColor, Offset(point.x, 0f), Offset(point.x, size.height), strokeWidth = scale, pathEffect = dash)
    drawDot(point, color, paper, scale)
}

private fun DrawScope.drawDot(
    point: Offset,
    color: Color,
    paper: Color,
    scale: Float,
) {
    drawCircle(color, radius = 4.6f * scale, center = point)
    drawCircle(paper, radius = 4.6f * scale, center = point, style = Stroke(1.7f * scale))
}

@Preview(widthDp = 360, heightDp = 520)
@Composable
private fun StakingIncomeChartPreview() {
    StakingPreviewFrame {
        StakingIncomeChart(previewChart(StackingType.WDASH), NoOpStackingCoinActions)
    }
}

@Preview(widthDp = 360, heightDp = 520)
@Composable
private fun StakingIncomeChartBothPreview() {
    StakingPreviewFrame {
        StakingIncomeChart(
            previewChart(StackingType.WDASH, StakingChartWindow.WEEK, StakingChartDisplayMode.BOTH),
            NoOpStackingCoinActions,
        )
    }
}

@Preview(widthDp = 360, heightDp = 520)
@Composable
private fun StakingIncomeChartLightPreview() {
    StakingPreviewFrame(dark = false) {
        StakingIncomeChart(previewChart(StackingType.PCASH, StakingChartWindow.MONTH), NoOpStackingCoinActions)
    }
}

@Preview(widthDp = 360, heightDp = 360)
@Composable
private fun StakingIncomeChartHiddenPreview() {
    StakingPreviewFrame {
        StakingIncomeChart(previewChart(StackingType.WDASH, hidden = true), NoOpStackingCoinActions)
    }
}

@Preview(widthDp = 360, heightDp = 360)
@Composable
private fun StakingIncomeChartEmptyPreview() {
    StakingPreviewFrame {
        StakingIncomeChart(previewChart(StackingType.WDASH, empty = true), NoOpStackingCoinActions)
    }
}
