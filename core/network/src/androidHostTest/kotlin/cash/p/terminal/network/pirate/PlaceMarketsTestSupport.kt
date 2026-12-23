package cash.p.terminal.network.pirate

import cash.p.terminal.network.data.AppHeadersProvider
import cash.p.terminal.network.pirate.api.PlaceApi
import cash.p.terminal.network.pirate.api.PlaceMarketsApi
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json

internal typealias RequestHandler = MockRequestHandleScope.(HttpRequestData) -> HttpResponseData

internal fun MockRequestHandleScope.json(
    body: String,
    status: HttpStatusCode = HttpStatusCode.OK,
): HttpResponseData = respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))

private val testHeaders = object : AppHeadersProvider {
    override val appVersion = "test"
    override val currentLanguage = "en"
    override val appSignature: String? = null
}

private fun mockClient(handler: RequestHandler) = HttpClient(MockEngine { request -> handler(request) }) {
    install(ContentNegotiation) {
        json(Json { ignoreUnknownKeys = true; isLenient = true })
    }
}

internal fun placeApi(handler: RequestHandler) =
    PlaceApi(mockClient(handler), testHeaders, premiumApiBaseUrl = "https://premium.test/")

internal fun marketsApi(handler: RequestHandler) = PlaceMarketsApi(mockClient(handler), testHeaders)
