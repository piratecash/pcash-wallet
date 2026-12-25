package cash.p.terminal.modules.market.home

import cash.p.terminal.modules.market.data.CexVolumeUsd
import cash.p.terminal.modules.market.data.DayRange
import cash.p.terminal.modules.market.data.RankChangeCalculator
import cash.p.terminal.modules.market.data.RankChangeWindow
import cash.p.terminal.modules.market.data.UsdRate
import cash.p.terminal.modules.market.settings.MarketMetric
import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.network.pirate.domain.market.RankPoint
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.entities.Currency
import io.horizontalsystems.core.entities.Value
import java.math.BigDecimal
import kotlin.math.abs
import kotlin.time.Instant

/** A value that was asked for: [value] is `null` when the answer is a gap. */
internal data class Settled<T>(val value: T?)

internal data class RankKey(val id: String, val window: RankChangeWindow)

/** Metrics that `/api/coins` does not carry. A missing key means "not asked yet", a null value means "no data". */
internal data class LazyData(
    val volumes: Map<String, CexVolumeUsd>? = null,
    val rate: Settled<UsdRate>? = null,
    val dayRanges: Map<String, DayRange?> = emptyMap(),
    /** Kept as fetched: the change is counted when drawn, so the window keeps moving. */
    val rankJournals: Map<RankKey, List<RankPoint>?> = emptyMap(),
)

/** [now] is when the cells are drawn: the rank change window ends there. */
internal data class CellContext(val currency: Currency, val period: ChartPeriod, val lazy: LazyData, val now: Instant) {
    val code: String = currency.code.lowercase()
}

internal fun Double.toBigDecimalOrGap(): BigDecimal? = if (isFinite()) BigDecimal(toString()) else null

internal class MarketCellFactory(private val formatter: IAppNumberFormatter) {

    fun price(value: BigDecimal?, currency: Currency): String =
        value?.let { formatter.formatFiatFull(it, currency.symbol) } ?: GAP

    fun short(value: BigDecimal?, currency: Currency): String =
        value?.let { formatter.formatFiatShort(it, currency.symbol, SHORT_DECIMALS) } ?: GAP

    /** From a thousand on the number is shortened, or it does not fit its cell: +52.09K%. */
    fun percent(value: BigDecimal?): String? {
        if (value == null || value.abs() < SHORT_PERCENT_FROM) {
            return value?.let { formatter.formatValueAsDiff(Value.Percent(it)) }
        }
        val sign = if (value.signum() > 0) "+" else "-"
        return sign + formatter.formatNumberShort(value.abs(), SHORT_DECIMALS) + "%"
    }

    /** A part of a whole, without a sign. */
    fun share(percent: BigDecimal?, decimals: Int = 2): String =
        percent?.let { formatter.format(it, 0, decimals, suffix = "%") } ?: GAP

    fun trend(value: BigDecimal?): Trend = when (value?.signum()) {
        1 -> Trend.Up
        -1 -> Trend.Down
        else -> Trend.Neutral
    }

    /** Cells of the metrics that can be shown now; the lazy ones appear when their data arrives. */
    fun cells(entry: MarketEntry, metrics: List<MarketMetric>, ctx: CellContext): Map<MarketMetric, MetricCell> =
        buildMap { metrics.forEach { metric -> cell(entry, metric, ctx)?.let { put(metric, it) } } }

    private fun cell(entry: MarketEntry, metric: MarketMetric, ctx: CellContext): MetricCell? {
        metric.changePeriod?.let { return priceWithChange(entry, ctx, it) }
        return when (metric) {
            MarketMetric.PriceWithChange -> priceWithChange(entry, ctx, ctx.period)
            MarketMetric.Volume24h -> MetricCell(short(entry.volume(ctx.code), ctx.currency))
            MarketMetric.MarketCap -> marketCap(entry, ctx)
            MarketMetric.PriceBtc -> inCoin(entry, "btc")
            MarketMetric.PriceEth -> inCoin(entry, "eth")
            MarketMetric.High24h -> dayRange(entry, ctx) { it.high }
            MarketMetric.Low24h -> dayRange(entry, ctx) { it.low }
            MarketMetric.Volume7d -> cexVolume(entry, ctx) { it.days7 }
            MarketMetric.Volume30d -> cexVolume(entry, ctx) { it.days30 }
            MarketMetric.RankChange24h -> rankChange(entry, ctx, RankChangeWindow.Day)
            MarketMetric.RankChange30d -> rankChange(entry, ctx, RankChangeWindow.Month)
            else -> null
        }
    }

    private fun marketCap(entry: MarketEntry, ctx: CellContext): MetricCell {
        val change = entry.change(ctx.period, ctx.code)
        return MetricCell(short(entry.marketCap(ctx.code), ctx.currency), percent(change), trend(change))
    }

    private fun priceWithChange(entry: MarketEntry, ctx: CellContext, period: ChartPeriod): MetricCell {
        val change = entry.change(period, ctx.code)
        return MetricCell(price(entry.price(ctx.code), ctx.currency), percent(change) ?: GAP, trend(change))
    }

    private fun inCoin(entry: MarketEntry, coin: String): MetricCell {
        val value = entry.coin?.prices?.get(coin)
        return MetricCell(value?.let { formatter.formatCoinFull(it, null, COIN_DECIMALS) } ?: GAP, coin.uppercase())
    }

    private fun dayRange(entry: MarketEntry, ctx: CellContext, pick: (DayRange) -> Double): MetricCell? {
        val rate = ctx.lazy.rate ?: return null
        if (entry.id !in ctx.lazy.dayRanges) return null
        val usd = ctx.lazy.dayRanges[entry.id]?.let { pick(it).toBigDecimalOrGap() }
        val value = usd?.let { rate.value?.fromUsd(it) }
        return MetricCell(price(value, ctx.currency), price(entry.price(ctx.code), ctx.currency))
    }

    private fun cexVolume(entry: MarketEntry, ctx: CellContext, pick: (CexVolumeUsd) -> BigDecimal?): MetricCell? {
        val volumes = ctx.lazy.volumes ?: return null
        val rate = ctx.lazy.rate ?: return null
        val value = volumes[entry.id]?.let(pick)?.let { rate.value?.fromUsd(it) }
        return MetricCell(short(value, ctx.currency), short(entry.volume(ctx.code), ctx.currency))
    }

    private fun rankChange(entry: MarketEntry, ctx: CellContext, window: RankChangeWindow): MetricCell? {
        val key = RankKey(entry.id, window)
        if (key !in ctx.lazy.rankJournals) return null
        val journal = ctx.lazy.rankJournals[key] ?: return MetricCell(GAP)
        val place = entry.rank ?: journal.lastOrNull()?.rank
        val startMs = (ctx.now - window.length).toEpochMilliseconds()
        val placeText = place?.let { "#$it" } ?: GAP
        val delta = RankChangeCalculator.calculate(journal, startMs, place) ?: return MetricCell(placeText)
        val trend = when {
            delta > 0 -> Trend.Up
            delta < 0 -> Trend.Down
            else -> Trend.Neutral
        }
        return MetricCell(placeText, abs(delta).toString(), trend)
    }

    private companion object {
        const val SHORT_DECIMALS = 2
        const val COIN_DECIMALS = 8
        val SHORT_PERCENT_FROM = BigDecimal(1000)
    }
}
