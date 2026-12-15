package cash.p.terminal.network.blocksdecoded

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import java.io.IOException
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CoinPriceHistoryApiTest {

    private val requests = mutableListOf<HttpRequestData>()
    private val replies = ArrayDeque<() -> Pair<String, HttpStatusCode>>()

    private val api = CoinPriceHistoryApi(
        HttpClient(
            MockEngine { request ->
                requests += request
                val (body, status) = replies.removeFirst()()
                respond(body, status)
            }
        )
    )

    private fun reply(body: String, status: HttpStatusCode = HttpStatusCode.OK) {
        replies += { body to status }
    }

    private suspend fun price() = api.usdPrice(BASE_URL, KEY, "piratecash", DAY)

    @Test
    fun usdPrice_request_carriesPathQueryAndApiKeyHeader() = runTest {
        reply("""{"timestamp":$DAY,"price":"0.02"}""")

        price()

        val request = requests.single()
        assertEquals("/v1/coins/piratecash/price_history", request.url.encodedPath)
        assertEquals("usd", request.url.parameters["currency"])
        assertEquals("$DAY", request.url.parameters["timestamp"])
        assertEquals(KEY, request.headers["apikey"])
        assertNull(request.url.parameters["apikey"])
    }

    @Test
    fun usdPrice_stringOrNumberPrice_keepsEveryDigit() = runTest {
        reply("""{"timestamp":"$DAY","price":"0.019999999999999999"}""")
        reply("""{"timestamp":$DAY,"price":0.019999999999999999}""")

        assertEquals(CoinPricePoint(DAY, BigDecimal("0.019999999999999999")), price())
        assertEquals(CoinPricePoint(DAY, BigDecimal("0.019999999999999999")), price())
    }

    @Test
    fun usdPrice_absentOrUnreadablePrice_givesPointWithoutPrice() = runTest {
        listOf("""{"timestamp":$DAY}""", """{"timestamp":$DAY,"price":null}""", """{"timestamp":$DAY,"price":"abc"}""")
            .forEach(::reply)

        repeat(3) { assertEquals(CoinPricePoint(DAY, null), price()) }
    }

    @Test
    fun usdPrice_unreadableBody_isNull() = runTest {
        listOf("[]", "<html>", """{"price":"1"}""", """{"timestamp":"1.5","price":"1"}""").forEach(::reply)

        repeat(4) { assertNull(price()) }
    }

    @Test
    fun usdPrice_serverErrorThenSuccess_retriesOnce() = runTest {
        reply("oops", HttpStatusCode.BadGateway)
        reply("""{"timestamp":$DAY,"price":"1"}""")

        assertEquals(CoinPricePoint(DAY, BigDecimal.ONE), price())
        assertEquals(2, requests.size)
    }

    @Test
    fun usdPrice_transportFailureTwice_isNullAfterTwoAttempts() = runTest {
        repeat(2) { replies += { throw IOException("down") } }

        assertNull(price())
        assertEquals(2, requests.size)
    }

    @Test
    fun usdPrice_clientError_isNullWithoutRetry() = runTest {
        reply("""{"timestamp":$DAY,"price":"1"}""", HttpStatusCode.Forbidden)

        assertNull(price())
        assertEquals(1, requests.size)
    }

    private companion object {
        const val BASE_URL = "https://api.example.com"
        const val KEY = "secret-key"
        const val DAY = 1_765_238_400L
    }
}
