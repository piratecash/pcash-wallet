package cash.p.terminal.network.pirate.api

import cash.p.terminal.network.data.AppHeadersProvider
import cash.p.terminal.network.data.appHeaders
import cash.p.terminal.network.data.entity.ChartPeriod
import io.ktor.client.HttpClient
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.get
import io.ktor.client.request.url
import io.ktor.client.statement.HttpResponse

internal suspend fun HttpClient.getPlace(
    path: String,
    headers: AppHeadersProvider,
    configure: HttpRequestBuilder.() -> Unit = {},
): HttpResponse = get {
    url("$PCASH_BASE_URL/api/$path")
    appHeaders(headers)
    configure()
}

internal fun coinPath(id: String) = "coins/$id"

internal fun priceGraphPath(id: String, period: ChartPeriod) = "${coinPath(id)}/graph/usd/${period.value}"

internal fun tickersPath(id: String) = "${coinPath(id)}/tickers"
