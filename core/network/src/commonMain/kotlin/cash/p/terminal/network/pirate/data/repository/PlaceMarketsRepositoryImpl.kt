package cash.p.terminal.network.pirate.data.repository

import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.network.pirate.api.PlaceMarketsApi
import cash.p.terminal.network.pirate.data.TtlCache
import cash.p.terminal.network.pirate.data.mapper.PlaceMarketsMapper
import cash.p.terminal.network.pirate.domain.market.CoinCard
import cash.p.terminal.network.pirate.domain.market.CoinTicker
import cash.p.terminal.network.pirate.domain.market.CoinsPage
import cash.p.terminal.network.pirate.domain.market.CoinsQuery
import cash.p.terminal.network.pirate.domain.market.ConverterQuote
import cash.p.terminal.network.pirate.domain.market.CurrencyInfo
import cash.p.terminal.network.pirate.domain.market.MarketCoin
import cash.p.terminal.network.pirate.domain.market.PlaceNotFoundException
import cash.p.terminal.network.pirate.domain.market.PlaceRequestException
import cash.p.terminal.network.pirate.domain.market.PricePoint
import cash.p.terminal.network.pirate.domain.market.RankPoint
import cash.p.terminal.network.pirate.domain.repository.PlaceMarketsRepository
import io.ktor.http.HttpStatusCode
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

internal class PlaceMarketsRepositoryImpl(
    private val api: PlaceMarketsApi,
    private val mapper: PlaceMarketsMapper,
) : PlaceMarketsRepository {

    private data class SeriesKey(val id: String, val period: ChartPeriod)

    private val cards = TtlCache<String, CoinCard>()
    private val priceSeries = TtlCache<SeriesKey, List<PricePoint>>()
    private val rankSeries = TtlCache<SeriesKey, List<RankPoint>>()

    override suspend fun coins(query: CoinsQuery): CoinsPage = fetchCoins(query, ids = emptyList())

    override suspend fun coinsByIds(ids: List<String>, currency: String): List<MarketCoin> {
        val uniqueIds = ids.distinct()
        val byId = uniqueIds.chunked(MAX_IDS_PER_REQUEST).flatMap { chunk ->
            fetchCoins(CoinsQuery(currency = currency, perPage = MAX_IDS_PER_REQUEST), chunk).coins
        }.associateBy { it.id }
        return uniqueIds.mapNotNull(byId::get)
    }

    override suspend fun search(query: String, exclude: List<String>): List<MarketCoin> =
        api.search(query, exclude).map(mapper::mapCoin)

    override suspend fun currencies(search: String?): List<CurrencyInfo> =
        api.currencies(search).map(mapper::mapCurrency)

    override suspend fun converterQuote(id: String): ConverterQuote {
        val item = api.converterQuote(id).firstOrNull { it.id == id } ?: throw PlaceNotFoundException(id)
        return mapper.mapQuote(item)
    }

    override suspend fun coinCard(id: String): CoinCard = cards.getOrLoad(id, CARD_TTL) {
        try {
            mapper.mapCard(api.coinCard(id))
        } catch (e: PlaceRequestException) {
            throw if (e.statusCode == HttpStatusCode.NotFound.value) PlaceNotFoundException(id) else e
        }
    }

    override suspend fun priceSeries(id: String, period: ChartPeriod): List<PricePoint> =
        priceSeries.getOrLoad(SeriesKey(id, period), period.cacheTtl()) {
            mapper.mapPricePoints(api.priceGraph(id, period))
        }

    override suspend fun rankSeries(id: String, period: ChartPeriod): List<RankPoint> =
        rankSeries.getOrLoad(SeriesKey(id, period), period.cacheTtl()) {
            mapper.mapRankPoints(api.rankGraph(id, period))
        }

    override suspend fun tickers(id: String): List<CoinTicker> = api.tickers(id).map(mapper::mapTicker)

    private suspend fun fetchCoins(query: CoinsQuery, ids: List<String>): CoinsPage {
        val page = api.coins(query, ids)
        return CoinsPage(page.coins.map(mapper::mapCoin), page.meta.totalCount)
    }

    private fun ChartPeriod.cacheTtl(): Duration =
        if (this == ChartPeriod.HOUR || this == ChartPeriod.DAY) SHORT_SERIES_TTL else LONG_SERIES_TTL

    private companion object {
        const val MAX_IDS_PER_REQUEST = 100
        val CARD_TTL = 1.minutes
        val SHORT_SERIES_TTL = 1.minutes
        val LONG_SERIES_TTL = 10.minutes
    }
}
