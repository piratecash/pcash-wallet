package cash.p.terminal.modules.market.data

import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.network.pirate.data.TtlCache
import cash.p.terminal.network.pirate.domain.market.CurrencyInfo
import cash.p.terminal.network.pirate.domain.market.RankPoint
import cash.p.terminal.network.pirate.domain.repository.PlaceMarketsRepository
import cash.p.terminal.wallet.MarketKitWrapper
import java.math.BigDecimal
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes

/** Volume over 7 and 30 days in USD; a period the server did not send is `null`. */
data class CexVolumeUsd(val days7: BigDecimal?, val days30: BigDecimal?)

/** Highest and lowest price of the last 24 hours in USD. */
data class DayRange(val high: Double, val low: Double)

enum class RankChangeWindow(val journal: ChartPeriod, val length: Duration) {
    Day(ChartPeriod.MONTH, 1.days),
    Month(ChartPeriod.YEAR, 30.days),
}

/** What p.cash does not tell about a market of a coin; [base] is the ticker of the coin traded there. */
data class ExchangeListing(
    val exchange: String,
    val logoUrl: String?,
    val isVerified: Boolean,
    val base: String,
    val tradeUrl: String?,
)

/** Everything the markets list needs that `/api/coins` does not carry. Failures throw: the caller shows a gap. */
class MarketExtrasRepository(
    private val placeMarkets: PlaceMarketsRepository,
    private val marketKit: MarketKitWrapper,
) {
    private val cexVolumes = TtlCache<Unit, Map<String, CexVolumeUsd>>()
    private val tetherPrices = TtlCache<Unit, Map<String, BigDecimal>>()
    private val currencies = TtlCache<Unit, List<CurrencyInfo>>()
    private val listings = TtlCache<String, List<ExchangeListing>>()

    suspend fun cexVolumes(): Map<String, CexVolumeUsd> = cexVolumes.getOrLoad(Unit, CEX_VOLUME_TTL) {
        marketKit.cexVolumeRanks(USD).associate {
            it.uid to CexVolumeUsd(days7 = it.value7d, days30 = it.value30d)
        }
    }

    /** `null` when the server has no usable price for the currency. */
    suspend fun usdRate(currencyCode: String): UsdRate? {
        if (currencyCode.equals(USD, ignoreCase = true)) return UsdRate.One
        return UsdRate.from(tetherPrices { UsdRate.from(it, currencyCode) != null }, currencyCode)
    }

    /** Currencies that have a rate; an answer missing any of them is not reused. */
    suspend fun currencies(): List<CurrencyInfo> {
        val known = currencies.getOrLoad(Unit, LISTS_TTL) { placeMarkets.currencies().filter { it.isRealCurrency } }
        val prices = tetherPrices { answer -> known.all { UsdRate.from(answer, it.id) != null } }
        return known.filter { UsdRate.from(prices, it.id) != null }
    }

    /** `null` for a series without prices; a zero in it is a gap of the source. */
    suspend fun dayRange(coinId: String): DayRange? {
        val values = placeMarkets.priceSeries(coinId, ChartPeriod.DAY).map { it.value }.filter { it > 0 }
        return if (values.isEmpty()) null else DayRange(high = values.max(), low = values.min())
    }

    suspend fun rankJournal(coinId: String, window: RankChangeWindow): List<RankPoint> =
        placeMarkets.rankSeries(coinId, window.journal)

    /** Markets of the coin as blocksdecoded knows them. */
    suspend fun exchangeListings(coinId: String): List<ExchangeListing> = listings.getOrLoad(coinId, LISTS_TTL) {
        marketKit.marketTickersSingle(coinId, USD).map {
            ExchangeListing(it.marketName, it.marketImageUrl, it.verified, it.base, it.tradeUrl)
        }
    }

    /** An answer without what the caller needs is not kept, so a retry asks the server again. */
    private suspend fun tetherPrices(isComplete: (Map<String, BigDecimal>) -> Boolean): Map<String, BigDecimal> =
        tetherPrices.getOrLoad(Unit, USD_RATE_TTL, isComplete) { placeMarkets.converterQuote(TETHER_ID).prices }

    private companion object {
        const val USD = "USD"
        const val TETHER_ID = "tether"
        val CEX_VOLUME_TTL = 10.minutes
        val USD_RATE_TTL = 1.minutes
        val LISTS_TTL = 10.minutes
    }
}
