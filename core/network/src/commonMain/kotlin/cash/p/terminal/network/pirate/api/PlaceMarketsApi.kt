package cash.p.terminal.network.pirate.api

import cash.p.terminal.network.data.AppHeadersProvider
import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.network.pirate.data.entity.MarketTickerDto
import cash.p.terminal.network.pirate.data.entity.PiratePlaceCoinDto
import cash.p.terminal.network.pirate.data.entity.PlaceCoinDto
import cash.p.terminal.network.pirate.data.entity.PlaceCoinsPageDto
import cash.p.terminal.network.pirate.data.entity.PlaceConverterItemDto
import cash.p.terminal.network.pirate.data.entity.PlaceCurrencyDto
import cash.p.terminal.network.pirate.domain.market.CoinsQuery
import cash.p.terminal.network.pirate.domain.market.PlaceRequestException
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.parameter
import io.ktor.http.isSuccess
import kotlinx.serialization.json.JsonElement

/** Markets endpoints of p.cash: the outcome is decided by the HTTP status, the error body differs per method. */
internal class PlaceMarketsApi(
    private val httpClient: HttpClient,
    private val appHeadersProvider: AppHeadersProvider,
) {
    suspend fun coins(query: CoinsQuery, ids: List<String>): PlaceCoinsPageDto = getChecked("coins") {
        parameter("page", query.page)
        parameter("per_page", query.perPage)
        parameter("sort_currency", query.currency)
        parameter("allow_inactive", ids.isNotEmpty())
        query.sort?.let {
            parameter("_sort[column]", it.column.value)
            parameter("_sort[type]", it.direction.value)
        }
        query.name?.let { parameter("filter[name]", it) }
        ids.forEach { parameter("filter[id]", it) }
        query.fromTop?.let { parameter("from_top", it) }
    }

    suspend fun search(query: String, exclude: List<String>): List<PlaceCoinDto> = getChecked("coins/search") {
        parameter("query", query)
        exclude.forEach { parameter("exclude", it) }
    }

    suspend fun currencies(search: String?): List<PlaceCurrencyDto> = getChecked("coins/currencies") {
        search?.let { parameter("search", it) }
    }

    suspend fun converterQuote(id: String): List<PlaceConverterItemDto> = getChecked("coins/convertor") {
        parameter("id", id)
    }

    suspend fun coinCard(id: String): PiratePlaceCoinDto = getChecked(coinPath(id))

    suspend fun priceGraph(id: String, period: ChartPeriod): List<List<JsonElement>>? =
        getChecked(priceGraphPath(id, period))

    suspend fun rankGraph(id: String, period: ChartPeriod): List<List<JsonElement>>? =
        getChecked("${coinPath(id)}/rank/${period.value}")

    suspend fun tickers(id: String): List<MarketTickerDto> = getChecked(tickersPath(id))

    private suspend inline fun <reified T> getChecked(
        path: String,
        noinline configure: HttpRequestBuilder.() -> Unit = {},
    ): T {
        val response = httpClient.getPlace(path, appHeadersProvider, configure)
        if (!response.status.isSuccess()) throw PlaceRequestException(response.status.value)
        return response.body()
    }
}
