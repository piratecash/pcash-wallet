package cash.p.terminal.modules.coin.page

import cash.p.terminal.modules.market.chart.ChartSeries
import cash.p.terminal.modules.market.chart.CompareSeries
import cash.p.terminal.modules.market.chart.SeriesPoint
import cash.p.terminal.modules.market.chart.TimeRange
import cash.p.terminal.modules.market.chart.compareSeries
import cash.p.terminal.modules.market.chart.rankSteps
import cash.p.terminal.modules.market.chart.recordsIn
import cash.p.terminal.modules.market.chart.timeRangeOf
import cash.p.terminal.modules.market.home.LoadStatus
import cash.p.terminal.network.data.entity.ChartPeriod
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours

private val PRICE_KINDS = listOf(ChartLineKind.PriceA, ChartLineKind.PriceB, ChartLineKind.Ratio)
private val RANK_KINDS = listOf(ChartLineKind.RankA, ChartLineKind.RankB)

internal class CoinChartProjector {
    private val memo = CompareMemo()

    fun project(m: CoinPageModel): CoinChartState {
        val lines = when (m.key.mode) {
            ChartMode.Price -> priceLines(m)
            ChartMode.Rank -> rankLines(m).filter { !m.key.isComparing || it.kind in m.visibleLines }
            ChartMode.Hybrid -> priceLines(m) + rankLines(m)
        }
        val status = status(m)
        return CoinChartState(
            lines = lines,
            range = timeRangeOf(lines.map { it.series.points }),
            status = status,
            notice = notice(m, lines, status),
            legend = legend(m),
        )
    }

    /** The pair over [period]; null outside a comparison and until both sides are loaded. */
    fun comparison(m: CoinPageModel, period: ChartPeriod): CompareSeries? =
        m.key.coinB?.takeIf { m.key.isComparing }?.let { memo.compare(m, it, period) }

    private fun priceLines(m: CoinPageModel): List<CoinChartLine> {
        if (!m.key.isComparing) return listOfNotNull(priceLine(m, ChartLineKind.PriceA, m.pricePoints(m.key.coinA)))
        val compared = comparison(m, m.key.period)
        val ratio = compared?.ratio.orEmpty().map { SeriesPoint(it.time, it.ratio) }
        val shown = m.shownPrices(hasRatio = compared?.hasCommonData == true)
        return PRICE_KINDS.filter { it in shown }.mapNotNull { kind ->
            when (kind) {
                ChartLineKind.PriceA -> priceLine(m, kind, compared?.a ?: m.pricePoints(m.key.coinA))
                ChartLineKind.PriceB -> priceLine(m, kind, compared?.b ?: m.pricePoints(m.key.coinB))
                else -> ratio.takeIf { it.isNotEmpty() }?.let { CoinChartLine(kind, m.name(kind), ChartSeries(it)) }
            }
        }
    }

    /** When the ratio is asked for but cannot be drawn, the prices that are available take its place. */
    private fun CoinPageModel.shownPrices(hasRatio: Boolean): Set<ChartLineKind> {
        val isSettled = key.chartSeries().all { it in series }
        val replacesRatio = ChartLineKind.Ratio in visibleLines && !hasRatio && isSettled
        return if (replacesRatio) visibleLines + ChartLineKind.PriceA + ChartLineKind.PriceB else visibleLines
    }

    private fun priceLine(m: CoinPageModel, kind: ChartLineKind, usd: List<SeriesPoint>): CoinChartLine? {
        val rate = m.rates[m.code]?.getOrNull() ?: return null
        val points = usd.withPrice().map { it.copy(value = rate.fromUsd(it.value)) }
        return if (points.isEmpty()) null else CoinChartLine(kind, m.name(kind), ChartSeries(points))
    }

    private fun CoinPageModel.pricePoints(id: String?) =
        id?.let { chartAnswer(SeriesKey(it, key.period))?.getOrNull()?.points }.orEmpty()

    private fun rankLines(m: CoinPageModel): List<CoinChartLine> {
        val keys = m.key.chartSeries().filter { it.isRank }
        val range = rankRange(m, keys) ?: return emptyList()
        return RANK_KINDS.zip(keys).mapNotNull { (kind, key) ->
            val journal = m.points(key)?.takeUnless { it.hasUnknownRankIn(range) } ?: return@mapNotNull null
            val steps = rankSteps(journal, m.coin(key.id).merged?.rank?.toDouble(), range)
            if (steps.isEmpty()) null else CoinChartLine(kind, m.name(kind), ChartSeries(steps, isRank = true))
        }
    }

    /** The hybrid chart lays the rank over the time of its price line. */
    private fun rankRange(m: CoinPageModel, keys: List<SeriesKey>): TimeRange? {
        val price = if (m.key.mode == ChartMode.Hybrid) m.pricePoints(m.key.coinA).withPrice() else emptyList()
        timeRangeOf(listOf(price))?.let { return it }
        val loaded = keys.mapNotNull { m.series[it]?.getOrNull() }
        val end = loaded.maxOfOrNull { it.loadedAt } ?: return null
        val first = loaded.mapNotNull { it.points.firstOrNull()?.time }.minOrNull()
        val start = if (m.key.period == ChartPeriod.MAX && first != null) first else end - m.key.period.seconds
        return TimeRange(start, end)
    }

    private fun status(m: CoinPageModel): LoadStatus {
        val answers = m.key.chartSeries().map(m::chartAnswer)
        val needsRate = needsRate(m)
        val rate = m.rates[m.code]
        return when {
            answers.any { it?.isFailure == true } -> LoadStatus.Error
            needsRate && rate != null && rate.getOrNull() == null -> LoadStatus.Error
            answers.any { it == null } || (needsRate && rate == null) -> LoadStatus.Loading
            else -> LoadStatus.Content
        }
    }

    /** Ranks and the ratio do not depend on the currency. */
    private fun needsRate(m: CoinPageModel): Boolean = when {
        m.key.mode == ChartMode.Rank -> false
        !m.key.isComparing -> true
        else -> m.shownPrices(hasRatio = comparison(m, m.key.period)?.hasCommonData == true)
            .any { it == ChartLineKind.PriceA || it == ChartLineKind.PriceB }
    }

    private fun notice(m: CoinPageModel, lines: List<CoinChartLine>, status: LoadStatus): ChartNotice? {
        val isRatioAsked = m.key.mode == ChartMode.Price && ChartLineKind.Ratio in m.visibleLines
        return when {
            m.key.isComparing && m.kinds().none { it in m.visibleLines } -> ChartNotice.SelectLines
            status != LoadStatus.Content -> null
            lines.isEmpty() -> ChartNotice.NoData
            m.key.isComparing && isRatioAsked && lines.none { it.kind == ChartLineKind.Ratio } ->
                ChartNotice.NoCommonData
            else -> null
        }
    }

    private fun legend(m: CoinPageModel): List<LegendItem> =
        if (m.key.isComparing) m.kinds().map { LegendItem(it, m.name(it), it in m.visibleLines) } else emptyList()

    private fun CoinPageModel.kinds() = if (key.mode == ChartMode.Rank) RANK_KINDS else PRICE_KINDS

    private fun CoinPageModel.name(kind: ChartLineKind): String = when (kind) {
        ChartLineKind.PriceA, ChartLineKind.RankA -> symbol(key.coinA)
        ChartLineKind.PriceB, ChartLineKind.RankB -> symbol(key.coinB.orEmpty())
        ChartLineKind.Ratio -> "${symbol(key.coinA)}/${symbol(key.coinB.orEmpty())}"
    }
}

internal fun CoinPageModel.points(key: SeriesKey) = series[key]?.getOrNull()?.points

/** A rank unknown at any moment of [range] leaves the whole line without data: no part of it can be trusted. */
private fun List<SeriesPoint>.hasUnknownRankIn(range: TimeRange) = recordsIn(range).any { it.value.isNaN() }

/** The server writes a missing price as zero: it is not shown, though a comparison still needs it as a gap. */
internal fun List<SeriesPoint>.withPrice() = filter { it.value > 0 }

/** A ticker as the screen writes it; the id until the coin is loaded. */
internal fun CoinPageModel.symbol(id: String): String = symbolOrNull(id) ?: id

internal fun CoinPageModel.symbolOrNull(id: String): String? = coin(id).merged?.symbol?.uppercase()

private val ChartPeriod.seconds: Long
    get() = when (this) {
        ChartPeriod.HOUR -> 1.hours
        ChartPeriod.DAY -> 1.days
        ChartPeriod.WEEK -> 7.days
        ChartPeriod.MONTH -> 30.days
        ChartPeriod.YEAR, ChartPeriod.MAX -> 365.days
    }.inWholeSeconds

/**
 * Merging long series is the costly part of a projection, so it is repeated only for new points. Merges of series the
 * page no longer holds are dropped, so a replaced comparison coin does not keep its history alive.
 */
internal class CompareMemo {
    private class Entry(val a: List<SeriesPoint>, val b: List<SeriesPoint>, val result: CompareSeries)

    private val entries = mutableMapOf<SeriesKey, Entry>()

    /** The coin of the page against [coinB]; null until both series are loaded. */
    fun compare(m: CoinPageModel, coinB: String, period: ChartPeriod): CompareSeries? {
        entries.entries.removeAll { (key, entry) -> !entry.isOf(m, key) }
        val key = SeriesKey(coinB, period)
        entries[key]?.let { return it.result }
        val a = m.points(SeriesKey(m.key.coinA, period)) ?: return null
        val b = m.points(key) ?: return null
        return compareSeries(a, b).also { entries[key] = Entry(a, b, it) }
    }

    private fun Entry.isOf(m: CoinPageModel, key: SeriesKey) =
        a === m.points(SeriesKey(m.key.coinA, key.period)) && b === m.points(key)
}
