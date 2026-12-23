package cash.p.terminal.modules.market.chart

import kotlin.math.abs

/** A rank line is stepped and has the smaller value on top; a price line is plain. */
data class ChartSeries(val points: List<SeriesPoint>, val isRank: Boolean = false)

/** What a chart shows of one series in the chosen time range; [points] is never empty. */
data class PlottedSeries(val points: List<SeriesPoint>, val scale: ValueScale, val isRank: Boolean) {
    val lowest = points.minOf { it.value }
    val highest = points.maxOf { it.value }
    val current = points.last().value
    val isFlat get() = lowest == highest

    /** Where the current value sits between the lowest and the highest one, 0..1. */
    val position: Float get() = if (isFlat) 0.5f else ((current - lowest) / (highest - lowest)).toFloat()

    val shape get() = if (isRank) ChartShape.Step else ChartShape.Line

    /** Null when the series has nothing to say about [time]. */
    fun valueAt(time: Long): Double? = when {
        time !in points.first().time..points.last().time -> null
        isRank -> points.last { it.time <= time }.value
        else -> points.minBy { abs(it.time - time) }.value
    }
}

private const val UPPER_FLAT_LINE = 0.28
private const val LOWER_FLAT_LINE = 0.72

/** Keeps the order of [series]; a series without points in [range] is null. */
fun plotSeriesIn(range: TimeRange, series: List<ChartSeries>, sharedScale: Boolean): List<PlottedSeries?> {
    val windows = series.map { if (it.isRank) rankSteps(it.points, null, range) else it.points.within(range) }
    val scales = if (sharedScale) {
        valueScales(windows, shared = true, inverted = series.all { it.isRank })
    } else {
        ownScales(windows, series)
    }
    return series.mapIndexed { index, line ->
        scales[index]?.takeIf { windows[index].isNotEmpty() }?.let { PlottedSeries(windows[index], it, line.isRank) }
    }
}

/** Two unchanged ranks would lie on top of each other in the middle, so each gets its own height. */
private fun ownScales(windows: List<List<SeriesPoint>>, series: List<ChartSeries>): List<ValueScale?> {
    val scales = series.mapIndexed { index, line ->
        valueScales(listOf(windows[index]), shared = false, inverted = line.isRank).single()
    }
    if (series.size != 2 || !series.all { it.isRank }) return scales
    return scales.mapIndexed { index, scale ->
        val height = if (index == 0) UPPER_FLAT_LINE else LOWER_FLAT_LINE
        scale?.takeIf { it.min == it.max }?.let { ValueScale(it.min - height, it.max + 1 - height, true) } ?: scale
    }
}

/** [values] follow the order of the lines; null where a line has no value at [time]. */
data class ScrubPoint(val time: Long, val values: List<Double?>)

/** Snaps to the nearest real point of all price lines, ranks alone hold their value at any moment. */
fun scrubAt(lines: List<PlottedSeries?>, viewport: ChartViewport, touchX: Float): ScrubPoint? {
    if (lines.all { it == null }) return null
    val prices = lines.filterNotNull().filterNot { it.isRank }.flatMap { it.points }
    val time = nearestPoint(prices, viewport, touchX)?.time ?: viewport.timeAt(touchX)
    return ScrubPoint(time, lines.map { it?.valueAt(time) })
}

/** [count] moments spread evenly from the start to the end of [range], both included. */
fun evenTimes(range: TimeRange, count: Int): List<Long> =
    List(count) { range.start + (range.end - range.start) * it / (count - 1) }

private const val MIN_RANGE_SPAN = 1f / 12

/** Never narrower than two steps of a price line, so there is always a line to draw; a rank holds between changes. */
fun minRangeSpan(series: ChartSeries): Float = when {
    series.isRank -> MIN_RANGE_SPAN
    series.points.size < 3 -> 1f
    else -> maxOf(MIN_RANGE_SPAN, 2f / (series.points.size - 1))
}

/** The handle a touch at [fraction] of the strip takes. */
fun RangeSelection.handleNear(fraction: Float): RangeHandle =
    if (fraction - start < end - fraction) RangeHandle.Start else RangeHandle.End
