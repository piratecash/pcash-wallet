package cash.p.terminal.network.pirate.domain.repository

import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.network.pirate.domain.market.CoinCard
import cash.p.terminal.network.pirate.domain.market.CoinTicker
import cash.p.terminal.network.pirate.domain.market.CoinsPage
import cash.p.terminal.network.pirate.domain.market.CoinsQuery
import cash.p.terminal.network.pirate.domain.market.ConverterQuote
import cash.p.terminal.network.pirate.domain.market.CurrencyInfo
import cash.p.terminal.network.pirate.domain.market.MarketCoin
import cash.p.terminal.network.pirate.domain.market.PricePoint
import cash.p.terminal.network.pirate.domain.market.RankPoint

/** Any non-success HTTP status throws PlaceRequestException; [coinCard] and [converterQuote] throw PlaceNotFoundException for an unknown coin. */
interface PlaceMarketsRepository {
    suspend fun coins(query: CoinsQuery): CoinsPage

    /** Rows come back in the order of [ids]; ids the server does not know are skipped. */
    suspend fun coinsByIds(ids: List<String>, currency: String): List<MarketCoin>
    suspend fun search(query: String, exclude: List<String> = emptyList()): List<MarketCoin>
    suspend fun currencies(search: String? = null): List<CurrencyInfo>
    suspend fun converterQuote(id: String): ConverterQuote
    suspend fun coinCard(id: String): CoinCard
    suspend fun priceSeries(id: String, period: ChartPeriod): List<PricePoint>
    suspend fun rankSeries(id: String, period: ChartPeriod): List<RankPoint>
    suspend fun tickers(id: String): List<CoinTicker>
}
