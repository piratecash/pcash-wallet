package cash.p.terminal.modules.market.chart

data class RatioPoint(
    val time: Long,
    val ratio: Double,
    val priceA: Double,
    val priceB: Double,
    val interpolated: Boolean,
)

/**
 * [a] and [b] are the single-line series: own real points plus the other side's times that fall
 * inside own range. [ratio] is A/B and is empty when the two have no common data.
 */
data class CompareSeries(
    val a: List<SeriesPoint>,
    val b: List<SeriesPoint>,
    val ratio: List<RatioPoint>,
) {
    val hasCommonData: Boolean get() = ratio.isNotEmpty()

    fun inverted() = CompareSeries(
        a = b,
        b = a,
        ratio = ratio.map { RatioPoint(it.time, 1 / it.ratio, it.priceB, it.priceA, it.interpolated) },
    )

    /** Percent change from the first to the last ratio point; null without common data. */
    fun changePercent(): Double? {
        val first = ratio.firstOrNull() ?: return null
        return 100 * (ratio.last().ratio / first.ratio - 1)
    }
}

fun compareSeries(a: List<SeriesPoint>, b: List<SeriesPoint>): CompareSeries {
    val pointsA = a.cleaned()
    val pointsB = b.cleaned()
    val merged = merge(pointsA, pointsB).filter { it.a.isUsable() && it.b.isUsable() }
    val ratio = merged.mapNotNull { it.toRatioPoint() }
    val hasCommonData = pointsA.size >= 2 && pointsB.size >= 2 && ratio.size >= 2
    return CompareSeries(
        a = merged.mapNotNull { point -> point.a?.let { SeriesPoint(point.time, it) } },
        b = merged.mapNotNull { point -> point.b?.let { SeriesPoint(point.time, it) } },
        ratio = if (hasCommonData) ratio else emptyList(),
    )
}

private class MergedPoint(val time: Long, val a: Double?, val b: Double?, val interpolated: Boolean) {
    fun toRatioPoint(): RatioPoint? =
        if (a == null || b == null) null else RatioPoint(time, a / b, a, b, interpolated)
}

/** Both series at every moment at least one of them has a real point. */
private fun merge(a: List<SeriesPoint>, b: List<SeriesPoint>): List<MergedPoint> = buildList {
    var i = 0
    var j = 0
    while (i < a.size || j < b.size) {
        val time = minOf(a.timeAt(i), b.timeAt(j))
        val realA = a.timeAt(i) == time
        val realB = b.timeAt(j) == time
        add(MergedPoint(time, a.valueAt(i, time), b.valueAt(j, time), interpolated = !realA || !realB))
        if (realA) i++
        if (realB) j++
    }
}

private fun List<SeriesPoint>.timeAt(index: Int) = getOrNull(index)?.time ?: Long.MAX_VALUE

private fun List<SeriesPoint>.cleaned() =
    filter { it.value.isFinite() }.sortedBy { it.time }.distinctBy { it.time }

/** Null (absent) is fine, a zero or negative price is not. */
private fun Double?.isUsable() = this == null || this > 0

/** Real value at [time], a value between the neighbours, or null outside the series range. */
private fun List<SeriesPoint>.valueAt(index: Int, time: Long): Double? = when {
    getOrNull(index)?.time == time -> this[index].value
    index in 1 until size -> interpolate(this[index - 1], this[index], time)
    else -> null
}

/** A zero neighbour makes the in-between value meaningless: 0.0 marks it unusable. */
private fun interpolate(from: SeriesPoint, to: SeriesPoint, time: Long): Double =
    if (from.value <= 0 || to.value <= 0) {
        0.0
    } else {
        from.value + (time - from.time) * (to.value - from.value) / (to.time - from.time)
    }
