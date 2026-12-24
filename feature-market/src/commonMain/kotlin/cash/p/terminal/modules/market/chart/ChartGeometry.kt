package cash.p.terminal.modules.market.chart

import kotlin.math.abs

enum class ChartShape { Line, Step }

data class PlotPoint(val x: Float, val y: Float)

data class TimeRange(val start: Long, val end: Long)

/** Min and max of a series; for [inverted] scales the smaller value is drawn on top (rank #1). */
data class ValueScale(val min: Double, val max: Double, val inverted: Boolean = false) {
    /** A flat series (min == max) sits in the middle. */
    fun yOf(value: Double, height: Float): Float {
        val fraction = if (max == min) 0.5 else (value - min) / (max - min)
        return (height * if (inverted) fraction else 1 - fraction).toFloat()
    }
}

data class ChartViewport(val time: TimeRange, val width: Float, val height: Float) {
    /** A single moment (one point) sits in the middle. */
    fun xOf(moment: Long): Float {
        val span = time.end - time.start
        return if (span <= 0) width / 2 else width * (moment - time.start).toFloat() / span
    }

    fun timeAt(x: Float): Long {
        val span = time.end - time.start
        return time.start + (span * (x / width).coerceIn(0f, 1f).toDouble()).toLong()
    }
}

data class Extremes(val min: SeriesPoint, val max: SeriesPoint)

fun timeRangeOf(series: List<List<SeriesPoint>>): TimeRange? {
    val times = series.flatten().map { it.time }
    return if (times.isEmpty()) null else TimeRange(times.min(), times.max())
}

/** One scale per series (null for an empty one), or the same scale over all points when [shared]. */
fun valueScales(series: List<List<SeriesPoint>>, shared: Boolean, inverted: Boolean = false): List<ValueScale?> {
    val sharedScale = scaleOf(series.flatten(), inverted)
    return series.map { if (shared) sharedScale else scaleOf(it, inverted) }
}

private fun scaleOf(points: List<SeriesPoint>, inverted: Boolean): ValueScale? {
    val values = points.map { it.value }
    return if (values.isEmpty()) null else ValueScale(values.min(), values.max(), inverted)
}

/** Screen points of a series; the step shape holds the previous value until the next point's x. */
fun plotSeries(
    points: List<SeriesPoint>,
    shape: ChartShape,
    viewport: ChartViewport,
    scale: ValueScale,
): List<PlotPoint> {
    val plotted = points.map { PlotPoint(viewport.xOf(it.time), scale.yOf(it.value, viewport.height)) }
    if (shape == ChartShape.Line) return plotted
    return plotted.flatMapIndexed { index, point ->
        if (index == 0) listOf(point) else listOf(PlotPoint(point.x, plotted[index - 1].y), point)
    }
}

fun extremesOf(points: List<SeriesPoint>): Extremes? {
    val min = points.minByOrNull { it.value } ?: return null
    return Extremes(min, points.maxBy { it.value })
}

/** The point closest in time to the touch at [touchX]. */
fun nearestPoint(points: List<SeriesPoint>, viewport: ChartViewport, touchX: Float): SeriesPoint? {
    val touchTime = viewport.timeAt(touchX)
    return points.minByOrNull { abs(it.time - touchTime) }
}

enum class RangeHandle { Start, End }

/** Two handles as fractions 0..1 of the full time range. */
data class RangeSelection(val start: Float = 0f, val end: Float = 1f) {
    val isFull get() = start == 0f && end == 1f

    /** Moves one handle to [fraction] without crossing the other one nearer than [minSpan]. */
    fun move(handle: RangeHandle, fraction: Float, minSpan: Float): RangeSelection = when (handle) {
        RangeHandle.Start -> copy(start = fraction.coerceIn(0f, maxOf(0f, end - minSpan)))
        RangeHandle.End -> copy(end = fraction.coerceIn(minOf(1f, start + minSpan), 1f))
    }

    fun toTimeRange(full: TimeRange): TimeRange {
        val span = (full.end - full.start).toDouble()
        return TimeRange(full.start + (span * start).toLong(), full.start + (span * end).toLong())
    }
}

fun List<SeriesPoint>.within(range: TimeRange) = filter { it.time in range.start..range.end }
