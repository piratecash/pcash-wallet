package cash.p.terminal.network.changenow

import cash.p.terminal.network.changenow.api.ChangeNowApi
import cash.p.terminal.network.changenow.data.entity.BackendChangeNowResponseError
import cash.p.terminal.network.changenow.data.entity.request.NewTransactionRequest
import cash.p.terminal.network.changenow.data.mapper.ChangeNowMapper
import cash.p.terminal.network.changenow.data.repository.ChangeNowRepositoryImpl
import cash.p.terminal.network.changenow.domain.entity.FixedRateOrder
import cash.p.terminal.network.changenow.domain.entity.FixedRateOrderRequest
import cash.p.terminal.network.yifi.respondJson
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal
import kotlin.test.assertFailsWith

class ChangeNowRepositoryTest {

    private val requests = mutableListOf<HttpRequestData>()

    @Test
    fun getExchangeAmount_floating_requestUnchanged() = runTest {
        repository {
            respondJson("""{"estimatedAmount":2.5,"transactionSpeedForecast":"10-60","warningMessage":null}""")
        }.getExchangeAmount("btc", "eth", BigDecimal("0.10"))

        assertEquals("/v1/exchange-amount/0.10/btc_eth", requests.single().url.encodedPath)
        assertEquals(setOf("api_key"), requests.single().url.parameters.names())
    }

    @Test
    fun createTransaction_floating_requestUnchanged() = runTest {
        repository {
            respondJson(
                """{"id":"1","payinAddress":"in","payoutAddress":"out",
                    "fromCurrency":"btc","toCurrency":"eth","amount":2}"""
            )
        }.createTransaction(NewTransactionRequest("btc", "eth", "receive", "0.10", "refund"))

        assertEquals("/v1/transactions/KEY", pathWithoutKey())
        assertEquals(
            """{"from":"btc","to":"eth","address":"receive","amount":"0.10","refundAddress":"refund"}""",
            body(),
        )
    }

    @Test
    fun getFixedRateQuote_direct_asksAmountAndParsesNumbers() = runTest {
        val quote = repository {
            respondJson("""{"estimatedAmount":0.0000001,"rateId":"r1","transactionSpeedForecast":"10-60"}""")
        }.getFixedRateQuote("btc", "eth", BigDecimal("0.10"), reverse = false)

        assertEquals("/v1/exchange-amount/fixed-rate/0.10/btc_eth", requests.single().url.encodedPath)
        assertEquals("true", requests.single().url.parameters["useRateId"])
        assertEquals(0, quote.amount.compareTo(BigDecimal("0.0000001")))
        assertEquals("r1", quote.rateId)
        assertEquals("10-60", quote.transactionSpeedForecast)
    }

    @Test
    fun getFixedRateQuote_reverse_asksDeposit() = runTest {
        val quote = repository { respondJson("""{"estimatedDeposit":0.27207313,"rateId":"r2","validUntil":"x"}""") }
            .getFixedRateQuote("btc", "eth", BigDecimal("5"), reverse = true)

        assertEquals("/v1/exchange-deposit/fixed-rate/5/btc_eth", requests.single().url.encodedPath)
        assertEquals("true", requests.single().url.parameters["useRateId"])
        assertEquals(BigDecimal("0.27207313"), quote.amount)
        assertEquals("r2", quote.rateId)
    }

    @Test
    fun getFixedRateRange_noMaximum_returnsNullMaximum() = runTest {
        val range = repository { respondJson("""{"minAmount":0.0002625,"maxAmount":null}""") }
            .getFixedRateRange("btc", "eth")

        assertEquals("/v1/exchange-range/fixed-rate/btc_eth", requests.single().url.encodedPath)
        assertEquals(BigDecimal("0.0002625"), range.minAmount)
        assertNull(range.maxAmount)
    }

    @Test
    fun createFixedRateTransaction_direct_sendsAmountAndMapsReceivedAmount() = runTest {
        val order = repository { respondJson(orderJson(amount = "2.5", directedAmount = "0.10")) }
            .createFixedRateTransaction(orderRequest(reverse = false), "r1")

        assertEquals("/v1/transactions/fixed-rate/KEY", pathWithoutKey())
        assertEquals(HttpMethod.Post, requests.single().method)
        assertEquals(
            """{"from":"btc","to":"xlm","address":"receive","refundAddress":"refund","rateId":"r1","amount":"0.10"}""",
            body(),
        )
        assertEquals(
            FixedRateOrder("order", "in", "777", BigDecimal("0.10"), BigDecimal("2.5"), 1_789_387_200_000L),
            order,
        )
    }

    @Test
    fun createFixedRateTransaction_reverse_sendsResultAndMapsSentAmount() = runTest {
        val order = repository { respondJson(orderJson(amount = "0.27", directedAmount = "0.10")) }
            .createFixedRateTransaction(orderRequest(reverse = true), "r2")

        assertEquals("/v1/transactions/fixed-rate/from-result/KEY", pathWithoutKey())
        assertEquals(
            """{"from":"btc","to":"xlm","address":"receive","refundAddress":"refund","rateId":"r2","result":"0.10"}""",
            body(),
        )
        assertEquals(BigDecimal("0.27"), order.amountIn)
        assertEquals(BigDecimal("0.10"), order.amountOut)
    }

    @Test
    fun createFixedRateTransaction_unreadableDeadline_isNull() = runTest {
        val order = repository { respondJson(orderJson("2.5", "0.10", validUntil = "soon")) }
            .createFixedRateTransaction(orderRequest(reverse = false), "r1")

        assertNull(order.validUntilMillis)
    }

    @Test
    fun getFixedRateQuote_pairWithoutFixedRate_throwsItsCode() = runTest {
        val error = assertFailsWith<BackendChangeNowResponseError> {
            repository {
                respondJson("""{"error":"not_valid_fixed_rate_pair","message":"no"}""", HttpStatusCode.BadRequest)
            }.getFixedRateQuote("btc", "eth", BigDecimal.ONE, reverse = false)
        }

        assertEquals(BackendChangeNowResponseError.NOT_VALID_FIXED_RATE_PAIR, error.error)
    }

    private fun orderRequest(reverse: Boolean) =
        FixedRateOrderRequest("btc", "xlm", BigDecimal("0.10"), reverse, "receive", "refund")

    private fun orderJson(amount: String, directedAmount: String, validUntil: String = "2026-09-14T12:00:00.000Z") =
        """{"id":"order","payinAddress":"in","payinExtraId":"777","payinExtraIdName":"Memo",
            "amount":$amount,"directedAmount":$directedAmount,"validUntil":"$validUntil"}"""

    private fun pathWithoutKey(): String = requests.single().url.encodedPath.replace(Regex("[0-9a-f]{64}$"), "KEY")

    private suspend fun body(): String = requests.single().body.toByteArray().decodeToString()

    private fun repository(respond: MockRequestHandleScope.() -> HttpResponseData): ChangeNowRepositoryImpl {
        val engine = MockEngine { request ->
            requests += request
            respond()
        }
        val client = HttpClient(engine) {
            install(ContentNegotiation) {
                json(Json { ignoreUnknownKeys = true; isLenient = true })
            }
        }
        return ChangeNowRepositoryImpl(ChangeNowApi(client), ChangeNowMapper())
    }
}
