package cash.p.terminal.modules.market.chart

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.ui_compose.theme.ComposeAppTheme

/**
 * [showName] adds the name to the value of a line shown alone, [atBottom] moves the caption of a line
 * shown among others to the bottom.
 */
data class ChartLine(
    val name: String,
    val series: ChartSeries,
    val color: Color,
    val showExtremes: Boolean = true,
    val showName: Boolean = false,
    val atBottom: Boolean = false,
)

data class ChartColors(
    val guide: Color,
    val muted: Color,
    val background: Color,
    val tooltip: Color,
    val tooltipText: Color,
)

private val SidePadding = 6.dp
private val TopPadding = 29.dp
private val BottomPadding = 30.dp
private val RangeStripHeight = 32.dp
private const val RANK_MARKERS = 18
private const val INNER_GUIDES = 3

private class VisibleLine(val line: ChartLine, val plotted: PlottedSeries)

/** [range] is the visible part of the series; [showInnerGuides] adds the guides of a comparison. */
@Composable
fun MarketChart(
    lines: List<ChartLine>,
    range: TimeRange,
    labels: ChartLabels,
    colors: ChartColors,
    valueText: (ChartLine, Double) -> String,
    timeText: (Long) -> String,
    modifier: Modifier = Modifier,
    sharedScale: Boolean = false,
    showCurrent: Boolean = true,
    showInnerGuides: Boolean = false,
) {
    val touch = remember { mutableStateOf<Float?>(null) }
    val visible = remember(lines, range, sharedScale) {
        lines.zip(plotSeriesIn(range, lines.map { it.series }, sharedScale))
            .mapNotNull { (line, plotted) -> plotted?.let { VisibleLine(line, it) } }
    }
    val texts = visible.map { it.texts(valueText) }
    val scrub = touch.value?.let { scrubAt(visible.map(VisibleLine::plotted), ChartViewport(range, 1f, 1f), it) }
    Box(modifier.semantics { contentDescription = texts.describe(labels) }.scrub(touch)) {
        ChartDrawing(visible, range, colors, showCurrent, showInnerGuides, scrub, Modifier.matchParentSize())
        chartCaptions(texts, labels, showCurrent).forEach { caption ->
            CaptionText(caption, caption.line?.let { visible[it].line.color } ?: colors.muted)
        }
        if (scrub != null) {
            val corner = if ((touch.value ?: 0f) > 0.5f) Alignment.TopStart else Alignment.TopEnd
            ScrubTooltip(visible, scrub, colors, valueText, timeText, Modifier.align(corner))
        }
    }
}

private fun VisibleLine.texts(valueText: (ChartLine, Double) -> String) = CaptionLine(
    name = line.name,
    showName = line.showName,
    atBottom = line.atBottom,
    showExtremes = line.showExtremes,
    plotted = plotted,
    highest = valueText(line, plotted.highest),
    lowest = valueText(line, plotted.lowest),
    current = valueText(line, plotted.current),
)

private fun List<CaptionLine>.describe(labels: ChartLabels) = joinToString {
    "${it.name} ${it.current}, ${labels.lowest} ${it.lowest}, ${labels.highest} ${it.highest}"
}

/** Only a horizontal drag or a long press is taken, so the page under the chart keeps its vertical scroll. */
private fun Modifier.scrub(touch: MutableState<Float?>): Modifier = this
    .pointerInput(touch) {
        detectHorizontalDragGestures(
            onDragStart = { touch.value = plotFraction(it.x) },
            onDragEnd = { touch.value = null },
            onDragCancel = { touch.value = null },
            onHorizontalDrag = { change, _ ->
                change.consume()
                touch.value = plotFraction(change.position.x)
            },
        )
    }
    .pointerInput(touch) {
        detectDragGesturesAfterLongPress(
            onDragStart = { touch.value = plotFraction(it.x) },
            onDragEnd = { touch.value = null },
            onDragCancel = { touch.value = null },
            onDrag = { change, _ ->
                change.consume()
                touch.value = plotFraction(change.position.x)
            },
        )
    }

private fun PointerInputScope.plotFraction(x: Float): Float {
    val side = SidePadding.toPx()
    return ((x - side) / (size.width - 2 * side)).coerceIn(0f, 1f)
}

@Composable
private fun BoxScope.CaptionText(caption: ChartCaption, color: Color) {
    val alignment = when (caption.slot) {
        CaptionSlot.TopStart -> Alignment.TopStart
        CaptionSlot.TopEnd -> Alignment.TopEnd
        CaptionSlot.BottomStart -> Alignment.BottomStart
    }
    Text(
        text = caption.text,
        modifier = Modifier.align(alignment).padding(horizontal = 4.dp, vertical = 6.dp),
        style = ComposeAppTheme.typography.captionSB,
        color = color,
        maxLines = 1,
    )
}

@Composable
private fun ScrubTooltip(
    lines: List<VisibleLine>,
    scrub: ScrubPoint,
    colors: ChartColors,
    valueText: (ChartLine, Double) -> String,
    timeText: (Long) -> String,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(6.dp)
    Column(
        modifier = modifier
            .padding(start = 3.dp, top = 26.dp, end = 3.dp)
            .background(colors.tooltip, shape)
            .border(1.dp, colors.guide, shape)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(timeText(scrub.time), style = ComposeAppTheme.typography.captionSB, color = colors.tooltipText)
        lines.forEachIndexed { index, visible ->
            val line = visible.line
            scrub.values[index]?.let { value ->
                val text = "${line.name} · ${valueText(line, value)}"
                Text(text, style = ComposeAppTheme.typography.captionSB, color = line.color)
            }
        }
    }
}

@Composable
private fun ChartDrawing(
    lines: List<VisibleLine>,
    range: TimeRange,
    colors: ChartColors,
    showCurrent: Boolean,
    showInnerGuides: Boolean,
    scrub: ScrubPoint?,
    modifier: Modifier = Modifier,
) {
    val transparent = ComposeAppTheme.colors.transparent
    Canvas(modifier) {
        // inset() throws when the paddings do not fit.
        if (size.width <= 2 * SidePadding.toPx() || size.height <= (TopPadding + BottomPadding).toPx()) return@Canvas
        drawGuides(colors.guide, showInnerGuides)
        inset(SidePadding.toPx(), TopPadding.toPx(), SidePadding.toPx(), BottomPadding.toPx()) {
            val viewport = ChartViewport(range, size.width, size.height)
            lines.forEach { drawSeries(it, viewport, isSingle = lines.size == 1, transparent) }
            lines.forEach { drawMarks(it, viewport, colors.background, showCurrent, isSingle = lines.size == 1) }
            scrub?.let { drawScrub(it, lines, viewport, colors) }
        }
    }
}

private fun DrawScope.drawGuides(color: Color, showInner: Boolean) {
    val top = TopPadding.toPx()
    val bottom = size.height - BottomPadding.toPx()
    val dash = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))
    listOf(top, bottom).forEach { y ->
        drawLine(color, Offset(0f, y), Offset(size.width, y), 1.dp.toPx(), pathEffect = dash)
    }
    if (!showInner) return
    for (index in 1..INNER_GUIDES) {
        val y = top + (bottom - top) * index / (INNER_GUIDES + 1)
        drawLine(color, Offset(0f, y), Offset(size.width, y), 1.dp.toPx(), alpha = 0.6f)
    }
}

private fun DrawScope.drawSeries(
    visible: VisibleLine,
    viewport: ChartViewport,
    isSingle: Boolean,
    transparent: Color,
) {
    val plotted = visible.plotted
    val color = visible.line.color
    val offsets = plotSeries(plotted.points, plotted.shape, viewport, plotted.scale).map { Offset(it.x, it.y) }
    val path = offsets.toPath()
    if (isSingle && !plotted.isFlat) {
        val area = Path().apply {
            addPath(path)
            lineTo(offsets.last().x, size.height)
            lineTo(offsets.first().x, size.height)
            close()
        }
        drawPath(area, Brush.verticalGradient(listOf(color, transparent)), alpha = 0.24f)
    }
    drawPath(path, color, style = Stroke(1.85.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    if (!plotted.isRank) return
    evenTimes(viewport.time, RANK_MARKERS).forEach { time ->
        plotted.valueAt(time)?.let { drawCircle(color, 2.35.dp.toPx(), plotted.offsetAt(time, it, viewport)) }
    }
}

private fun List<Offset>.toPath() = Path().also { path ->
    forEachIndexed { index, point -> if (index == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y) }
}

private fun PlottedSeries.offsetAt(time: Long, value: Double, viewport: ChartViewport) =
    Offset(viewport.xOf(time), scale.yOf(value, viewport.height))

private fun DrawScope.drawMarks(
    visible: VisibleLine,
    viewport: ChartViewport,
    background: Color,
    showCurrent: Boolean,
    isSingle: Boolean,
) {
    val plotted = visible.plotted
    val color = visible.line.color
    if (visible.line.showExtremes && !plotted.isFlat) {
        extremesOf(plotted.points)?.let { listOf(it.min, it.max) }.orEmpty().forEach { point ->
            val center = plotted.offsetAt(point.time, point.value, viewport)
            drawCircle(background, 3.5.dp.toPx(), center)
            drawCircle(color, 3.5.dp.toPx(), center, style = Stroke(1.7.dp.toPx()))
        }
    }
    if (!showCurrent) return
    val current = plotted.offsetAt(plotted.points.last().time, plotted.current, viewport)
    if (isSingle) {
        val dash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.dp.toPx()))
        val end = Offset(size.width, current.y)
        drawLine(color, Offset(0f, current.y), end, 1.dp.toPx(), pathEffect = dash, alpha = 0.55f)
    }
    drawCircle(color, 5.dp.toPx(), current, alpha = 0.21f)
    drawCircle(color, 3.dp.toPx(), current)
}

private fun DrawScope.drawScrub(
    scrub: ScrubPoint,
    lines: List<VisibleLine>,
    viewport: ChartViewport,
    colors: ChartColors,
) {
    val x = viewport.xOf(scrub.time)
    val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))
    drawLine(colors.muted, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx(), pathEffect = dash)
    lines.forEachIndexed { index, visible ->
        scrub.values[index]?.let { value ->
            val center = visible.plotted.offsetAt(scrub.time, value, viewport)
            drawCircle(visible.line.color, 4.dp.toPx(), center)
            drawCircle(colors.background, 4.dp.toPx(), center, style = Stroke(2.dp.toPx()))
        }
    }
}

/** The whole period in miniature with two handles; a drag takes the handle nearest to its start. */
@Composable
fun ChartRangeStrip(
    series: ChartSeries,
    selection: RangeSelection,
    colors: ChartColors,
    onSelectionChange: (RangeSelection) -> Unit,
    modifier: Modifier = Modifier,
) {
    val current by rememberUpdatedState(selection)
    val onChange by rememberUpdatedState(onSelectionChange)
    val minSpan by rememberUpdatedState(minRangeSpan(series))
    Canvas(
        modifier.fillMaxWidth().height(RangeStripHeight).pointerInput(Unit) {
            var handle = RangeHandle.Start
            detectHorizontalDragGestures(
                onDragStart = { handle = current.handleNear(it.x / size.width) },
            ) { change, _ ->
                change.consume()
                onChange(current.move(handle, change.position.x / size.width, minSpan))
            }
        }
    ) {
        timeRangeOf(listOf(series.points))?.let { drawMiniature(series, it, colors.muted) }
        drawSelection(selection, colors)
    }
}

private fun DrawScope.drawMiniature(series: ChartSeries, range: TimeRange, color: Color) {
    val plotted = plotSeriesIn(range, listOf(series), sharedScale = false).single() ?: return
    inset(0f, 2.dp.toPx()) {
        val viewport = ChartViewport(range, size.width, size.height)
        val offsets = plotSeries(plotted.points, plotted.shape, viewport, plotted.scale).map { Offset(it.x, it.y) }
        drawPath(offsets.toPath(), color, alpha = 0.38f, style = Stroke(1.dp.toPx()))
    }
}

private fun DrawScope.drawSelection(selection: RangeSelection, colors: ChartColors) {
    val left = size.width * selection.start
    val right = size.width * selection.end
    val radius = CornerRadius(3.dp.toPx())
    val outline = Stroke(1.dp.toPx())
    val window = Size(right - left, size.height)
    drawRoundRect(colors.muted, Offset(left, 0f), window, radius, alpha = 0.13f)
    drawRoundRect(colors.muted, Offset(left, 0f), window, radius, style = outline)
    val handle = Size(11.dp.toPx(), 28.dp.toPx())
    listOf(left, right - handle.width).forEach { x ->
        val corner = Offset(x, (size.height - handle.height) / 2)
        drawRoundRect(colors.background, corner, handle, radius)
        drawRoundRect(colors.muted, corner, handle, radius, style = outline)
    }
}

/** Start, middle and end of the visible range. */
@Composable
fun ChartTimeLabels(range: TimeRange, color: Color, timeText: (Long) -> String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        evenTimes(range, count = 3).forEach { time ->
            Text(timeText(time), style = ComposeAppTheme.typography.caption, color = color)
        }
    }
}

@Preview
@Composable
private fun MarketChartPreview() {
    ComposeAppTheme {
        val theme = ComposeAppTheme.colors
        val colors = ChartColors(
            guide = theme.borderDivider,
            muted = theme.textSecondary,
            background = theme.backgroundBase,
            tooltip = theme.surfaceElevated,
            tooltipText = theme.textPrimary,
        )
        val price = ChartSeries(listOf(SeriesPoint(0, 5.0), SeriesPoint(60, 8.0), SeriesPoint(180, 7.0)))
        val rank = ChartSeries(listOf(SeriesPoint(0, 12.0), SeriesPoint(90, 10.0)), isRank = true)
        val range = TimeRange(0, 180)
        Column {
            listOf(
                listOf(ChartLine("BTC", price, theme.statusSuccess)),
                listOf(ChartLine("BTC", price, theme.statusSuccess), ChartLine("#", rank, theme.brandDefault)),
            ).forEach { lines ->
                MarketChart(
                    lines = lines,
                    range = range,
                    labels = ChartLabels("Max", "Min", "Best", "Worst", "Unchanged"),
                    colors = colors,
                    valueText = { _, value -> value.toString() },
                    timeText = { "$it s" },
                    modifier = Modifier.fillMaxWidth().height(252.dp),
                )
            }
            ChartRangeStrip(price, RangeSelection(0.2f, 0.8f), colors, onSelectionChange = {})
            ChartTimeLabels(range, theme.textSecondary, timeText = { "$it s" })
        }
    }
}
