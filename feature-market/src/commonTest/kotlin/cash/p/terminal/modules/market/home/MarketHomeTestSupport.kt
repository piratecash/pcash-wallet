package cash.p.terminal.modules.market.home

import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.network.pirate.domain.market.CoinCard
import cash.p.terminal.network.pirate.domain.market.CoinTicker
import cash.p.terminal.network.pirate.domain.market.CoinsPage
import cash.p.terminal.network.pirate.domain.market.CoinsQuery
import cash.p.terminal.network.pirate.domain.market.ConverterQuote
import cash.p.terminal.network.pirate.domain.market.CurrencyInfo
import cash.p.terminal.network.pirate.domain.market.MarketCoin
import cash.p.terminal.network.pirate.domain.market.PlaceNotFoundException
import cash.p.terminal.network.pirate.domain.market.PricePoint
import cash.p.terminal.network.pirate.domain.market.RankPoint
import cash.p.terminal.network.pirate.domain.repository.PlaceMarketsRepository
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.MarketSettingsStore
import io.horizontalsystems.core.entities.Value
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.math.BigDecimal

fun marketCoin(
    id: String,
    rank: Int? = 1,
    price: String? = "1",
    changes: Map<ChartPeriod, String> = emptyMap(),
    volume: String? = null,
    cap: String? = null,
) = MarketCoin(
    id = id,
    name = id,
    symbol = id.uppercase(),
    image = null,
    rank = rank,
    prices = price?.let { mapOf("usd" to BigDecimal(it)) }.orEmpty(),
    marketCaps = cap?.let { mapOf("usd" to BigDecimal(it)) }.orEmpty(),
    volumes24h = volume?.let { mapOf("usd" to BigDecimal(it)) }.orEmpty(),
    priceChanges = changes.mapValues { mapOf("usd" to BigDecimal(it.value)) },
    isActive = true,
    isCurrency = false,
    isRealCurrency = false,
)

fun dayChange(value: String?) = marketCoin(id = "x", changes = value?.let { mapOf(ChartPeriod.DAY to it) }.orEmpty())

class FakeFormatter : IAppNumberFormatter {
    override fun format(
        value: Number,
        minimumFractionDigits: Int,
        maximumFractionDigits: Int,
        prefix: String,
        suffix: String,
    ) = "$prefix$value$suffix"

    override fun formatCoinNotRounded(value: BigDecimal, code: String?, coinDecimals: Int) =
        "${value.toPlainString()} $code"
    override fun formatCoinFull(value: BigDecimal, code: String?, coinDecimals: Int) =
        listOfNotNull(value.toPlainString(), code).joinToString(" ")
    override fun formatCoinShort(value: BigDecimal, code: String?, coinDecimals: Int) = "${value.toPlainString()} $code"
    override fun formatNumberShort(value: BigDecimal, maximumFractionDigits: Int) = value.toPlainString()
    override fun formatFiatFull(value: BigDecimal, symbol: String) = "$symbol${value.toPlainString()}"
    override fun formatFiatShort(value: BigDecimal, symbol: String, currencyDecimals: Int) =
        "$symbol${value.toPlainString()}"
    override fun formatValueAsDiff(value: Value): String {
        val raw = value.raw()
        return (if (raw.signum() > 0) "+" else "") + raw.toPlainString() + "%"
    }
}

class FakeMarketSettingsStore : MarketSettingsStore {
    override var marketFavoritesPeriod: String? = null
    override var chartIndicatorsEnabled: Boolean = false
    override var marketsTabEnabled: Boolean = true
    override val marketsTabEnabledFlow: StateFlow<Boolean> = MutableStateFlow(true)
    override var launchPage: String? = null
    override var currentMarketTab: String? = null
    override var marketCollectionsEnabled: Boolean = true
    override var marketSparklinesEnabled: Boolean = true
    override var marketPageSize: Int = 10
    override var marketMetricsPreset: String? = null
    override var marketCustomMetrics: List<String> = emptyList()
    override var marketPeriod: String? = null
    override var marketCoinsSorting: String? = null
}

class FakePlaces : PlaceMarketsRepository {
    val coinsQueries = mutableListOf<CoinsQuery>()
    val seriesRequests = mutableListOf<Pair<String, ChartPeriod>>()
    var coinsHandler: suspend (CoinsQuery) -> CoinsPage = { CoinsPage(emptyList(), 0) }
    var byIdsHandler: suspend (List<String>) -> List<MarketCoin> = { emptyList() }
    var seriesHandler: suspend (String, ChartPeriod) -> List<PricePoint> = { _, _ -> emptyList() }
    var rankHandler: suspend (String, ChartPeriod) -> List<RankPoint> = { _, _ -> emptyList() }
    var cardHandler: suspend (String) -> CoinCard = { throw PlaceNotFoundException(it) }
    var quoteHandler: suspend (String) -> ConverterQuote = { throw PlaceNotFoundException(it) }
    var searchHandler: suspend (String) -> List<MarketCoin> = { emptyList() }
    var tickersHandler: suspend (String) -> List<CoinTicker> = { emptyList() }

    override suspend fun coins(query: CoinsQuery): CoinsPage {
        coinsQueries += query
        return coinsHandler(query)
    }

    override suspend fun coinsByIds(ids: List<String>, currency: String) = byIdsHandler(ids)

    override suspend fun priceSeries(id: String, period: ChartPeriod): List<PricePoint> {
        seriesRequests += id to period
        return seriesHandler(id, period)
    }

    override suspend fun search(query: String, exclude: List<String>): List<MarketCoin> = searchHandler(query)
    override suspend fun currencies(search: String?): List<CurrencyInfo> = error("unused")
    override suspend fun converterQuote(id: String): ConverterQuote = quoteHandler(id)
    override suspend fun coinCard(id: String): CoinCard = cardHandler(id)
    override suspend fun rankSeries(id: String, period: ChartPeriod): List<RankPoint> = rankHandler(id, period)
    override suspend fun tickers(id: String): List<CoinTicker> = tickersHandler(id)
}
