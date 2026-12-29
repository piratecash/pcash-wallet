package cash.p.terminal.network.pirate

import cash.p.terminal.network.data.AppHeadersProvider
import cash.p.terminal.network.pirate.api.FeatureFlagsApi
import cash.p.terminal.network.pirate.api.PlaceApi
import cash.p.terminal.network.pirate.data.mapper.PiratePlaceMapper
import cash.p.terminal.network.pirate.data.repository.PiratePlaceRepositoryImpl
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import io.mockk.mockk
import kotlinx.serialization.json.Json

/** A p.cash API that answers every request with [body] and records the requested URLs. */
internal class PirateApiFixture {
    val requestedUrls = mutableListOf<String>()
    var body = ""
    var status = HttpStatusCode.OK

    private val client by lazy {
        val engine = MockEngine { request ->
            requestedUrls += request.url.toString()
            respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true; isLenient = true }) }
        }
    }
    private val headers = object : AppHeadersProvider {
        override val appVersion = "1"
        override val currentLanguage = "en"
        override val appSignature: String? = null
    }

    val repository by lazy {
        PiratePlaceRepositoryImpl(PlaceApi(client, headers, PREMIUM_URL), PiratePlaceMapper(), mockk())
    }
    val featureFlagsApi by lazy { FeatureFlagsApi(client, headers, PREMIUM_URL) }

    private companion object {
        const val PREMIUM_URL = "https://premium/"
    }
}
