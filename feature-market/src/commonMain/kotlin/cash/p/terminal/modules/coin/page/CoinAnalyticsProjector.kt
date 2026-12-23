package cash.p.terminal.modules.coin.page

import cash.p.terminal.modules.market.chart.extremesOf
import cash.p.terminal.modules.market.converter.QUOTE_CODES
import cash.p.terminal.modules.market.home.GAP
import cash.p.terminal.modules.market.home.LoadStatus
import cash.p.terminal.modules.market.home.MarketCellFactory
import cash.p.terminal.modules.market.home.toBigDecimalOrGap
import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.network.pirate.domain.market.CoinCard
import io.horizontalsystems.core.IAppNumberFormatter
import java.math.BigDecimal
import java.math.RoundingMode

/** The place of the current price between the lowest and the highest one of [period]. */
data class PriceRange(
    val period: ChartPeriod,
    val status: LoadStatus,
    val low: String,
    val high: String,
    /** 0 is the low, 1 is the high; null without prices. */
    val position: Float?,
    /** The series itself, for the small plot. */
    val trend: List<Double>,
)

/** The price of the coin in [quote]; [coinId] is null for the currency of the app. */
data class PairDynamics(val coinId: String?, val quote: String, val changes: Map<ChartPeriod, ChangeCell>)

/** [distance] is how far the current price is from this one. */
data class ExtremePrice(val price: String, val dateMs: Long?, val distance: ChangeCell)

enum class SupplyBasis { Max, Total }

/** [share] and [fraction] tell the circulating part of [basis]; a null basis means there is nothing to compare with. */
data class CoinSupply(
    val circulating: String,
    val total: String,
    val max: String,
    val share: String,
    val fraction: Float?,
    val basis: SupplyBasis?,
)

/** The rank, the capitalization and the volume are in [CoinPageState.facts]. */
data class CoinAnalytics(
    val range: PriceRange,
    val pairs: List<PairDynamics>,
    val ath: ExtremePrice,
    val atl: ExtremePrice,
    val fullyDilutedValuation: String,
    val supply: CoinSupply,
)

internal class CoinAnalyticsProjector(
    private val cells: MarketCellFactory,
    private val formatter: IAppNumberFormatter,
) {
    private val memo = CompareMemo()

    fun project(m: CoinPageModel): CoinAnalytics {
        val card = m.coin(m.key.coinA).card?.getOrNull()
        return CoinAnalytics(
            range = range(m),
            pairs = listOf(fiatPair(m)) + m.key.pairCoins().map { coinPair(m, it) },
            ath = extreme(m, card?.ath, card?.athDates),
            atl = extreme(m, card?.atl, card?.atlDates),
            fullyDilutedValuation = cells.short(card?.fullyDilutedValuations?.get(m.code), m.currency),
            supply = supply(card),
        )
    }

    private fun range(m: CoinPageModel): PriceRange {
        val series = m.series[SeriesKey(m.key.coinA, m.key.analysisPeriod)]
        val rate = m.rates[m.code]
        val points = series?.getOrNull()?.points.orEmpty().withPrice()
        val extremes = extremesOf(points)
        val price = m.coin(m.key.coinA).merged?.price("usd")?.toDouble() ?: points.lastOrNull()?.value
        fun text(usd: Double?) =
            cells.price(usd?.let { rate?.getOrNull()?.fromUsd(it) }?.toBigDecimalOrGap(), m.currency)
        return PriceRange(
            period = m.key.analysisPeriod,
            status = when {
                series?.isFailure == true || (rate != null && rate.getOrNull() == null) -> LoadStatus.Error
                series == null || rate == null -> LoadStatus.Loading
                else -> LoadStatus.Content
            },
            low = text(extremes?.min?.value),
            high = text(extremes?.max?.value),
            position = if (extremes == null || price == null) null else {
                rangePosition(price, extremes.min.value, extremes.max.value)
            },
            trend = points.map { it.value },
        )
    }

    private fun fiatPair(m: CoinPageModel): PairDynamics {
        val entry = m.coin(m.key.coinA).merged
        val changes = PAIR_PERIODS.associateWith { cells.change(entry?.change(it, m.code)) }
        return PairDynamics(coinId = null, m.currency.code, changes)
    }

    private fun coinPair(m: CoinPageModel, id: String) = PairDynamics(
        coinId = id,
        quote = QUOTE_CODES[id]?.uppercase() ?: m.symbol(id),
        changes = PAIR_PERIODS.associateWith { period ->
            cells.change(memo.compare(m, id, period)?.changePercent()?.toBigDecimalOrGap())
        },
    )

    private fun extreme(m: CoinPageModel, prices: Map<String, BigDecimal>?, dates: Map<String, Long>?): ExtremePrice {
        val price = prices?.get(m.code)?.takeIf { it.signum() > 0 }
        val current = m.coin(m.key.coinA).merged?.price(m.code)
        val distance = if (price == null || current == null) null else current.percentOf(price) - HUNDRED
        return ExtremePrice(cells.price(price, m.currency), price?.let { dates?.get(m.code) }, cells.change(distance))
    }

    private fun supply(card: CoinCard?): CoinSupply {
        val circulating = card?.circulatingSupply?.known()
        val total = card?.totalSupply?.known()
        val max = card?.maxSupply?.known()
        val whole = max ?: total
        val share = if (circulating == null || whole == null) null else circulating.percentOf(whole)
        fun text(amount: BigDecimal?) =
            amount?.let { formatter.formatCoinShort(it, card?.symbol?.uppercase(), SATOSHI_DECIMALS) } ?: GAP
        return CoinSupply(
            circulating = text(circulating),
            total = text(total),
            max = text(max),
            share = cells.share(share),
            fraction = share?.let { (it.toFloat() / HUNDRED.toFloat()).coerceAtMost(1f) },
            basis = if (share == null) null else if (max != null) SupplyBasis.Max else SupplyBasis.Total,
        )
    }

    private fun BigDecimal.known() = takeIf { it.signum() > 0 }

    private fun BigDecimal.percentOf(whole: BigDecimal): BigDecimal =
        multiply(HUNDRED).divide(whole, RATE_DECIMALS, RoundingMode.HALF_UP)
}

/** The current price can be out of the series, which is a little older; a flat series puts it in the centre. */
internal fun rangePosition(price: Double, low: Double, high: Double): Float =
    if (high <= low) 0.5f else ((price - low) / (high - low)).coerceIn(0.0, 1.0).toFloat()
