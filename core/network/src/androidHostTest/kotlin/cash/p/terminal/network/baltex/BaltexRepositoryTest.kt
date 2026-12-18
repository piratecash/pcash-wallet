package cash.p.terminal.network.baltex

import cash.p.terminal.network.baltex.api.BaltexApi
import cash.p.terminal.network.baltex.data.entity.BackendBaltexResponseError
import cash.p.terminal.network.baltex.data.repository.BaltexRepository
import cash.p.terminal.network.changenow.domain.entity.TransactionStatusEnum
import cash.p.terminal.network.data.Decoder
import cash.p.terminal.network.data.NetworkEnvironment
import cash.p.terminal.network.swaprepository.SwapProviderStatusRequest
import cash.p.terminal.network.swaprepository.SwapProviderTransactionStatusResult
import cash.p.terminal.network.yifi.respondJson
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import java.math.BigDecimal
import java.security.MessageDigest
import kotlin.test.assertFailsWith

class BaltexRepositoryTest {

    @Before
    fun setUp() {
        startKoin {
            modules(module { single { Decoder(NetworkEnvironment("cash.p.terminal.dev", isDebug = true)) } })
        }
    }

    @After
    fun tearDown() {
        stopKoin()
    }

    @Test
    fun getRate_anyRequest_sendsReferrerIdHeader() = runTest {
        var referrerId: String? = null
        val repository = repository { request ->
            referrerId = request.headers["referrer_id"]
            respondJson("""{"min":"0.1","max":null,"toAmount":"2"}""")
        }

        repository.getRate("btc", "btc", "zec", "zec", BigDecimal.ONE)

        // A hash, so the id cannot be found in sources by grep.
        assertEquals(
            "f147915dd5d71e87eeb32d710f2fbb5df628f6127faaab53ddf35c171188a742",
            sha256Hex(referrerId.orEmpty()),
        )
    }

    @Test
    fun getRate_belowMin_returnsMinWithoutToAmount() = runTest {
        val rate = repository { respondJson("""{"min":"0.00003421","max":null}""") }
            .getRate("btc", "btc", "zec", "zec", BigDecimal("0.00001"))

        assertEquals(BigDecimal("0.00003421"), rate.min)
        assertNull(rate.toAmount)
    }

    @Test
    fun getRate_nullMin_parsesAsNull() = runTest {
        val rate = repository { respondJson("""{"min":null,"max":null,"toAmount":"0.68756329"}""") }
            .getRate("btc", "btc", "zec", "zec", BigDecimal("0.01"))

        assertNull(rate.min)
        assertEquals(BigDecimal("0.68756329"), rate.toAmount)
    }

    @Test
    fun getEnabledCurrencies_disabledRow_isDropped() = runTest {
        val currencies = repository {
            respondJson(
                """[
                    {"ticker":"btc","network":"btc","isNative":true,"enabled":true},
                    {"ticker":"usdt","network":"trx","isNative":false,"contractAddress":"TR7","enabled":false}
                ]"""
            )
        }.getEnabledCurrencies()

        assertEquals(listOf("btc"), currencies.map { it.ticker })
    }

    @Test
    fun getTransactionStatus_knownStatuses_mapToExpectedEnum() = runTest {
        val expected = mapOf(
            "pending" to TransactionStatusEnum.WAITING,
            "confirming" to TransactionStatusEnum.CONFIRMING,
            "exchanging" to TransactionStatusEnum.EXCHANGING,
            "sending" to TransactionStatusEnum.SENDING,
            "finished" to TransactionStatusEnum.FINISHED,
            "failed" to TransactionStatusEnum.FAILED,
            "refunded" to TransactionStatusEnum.REFUNDED,
            "something_new" to TransactionStatusEnum.UNKNOWN,
        )

        expected.forEach { (status, expectedEnum) ->
            assertEquals("status=$status", expectedEnum, statusFor(status).status)
        }
    }

    @Test
    fun getTransactionStatus_finished_returnsLastStepAmountAndFinishedAt() = runTest {
        val result = statusFor("finished")

        assertEquals(BigDecimal("0.68"), result.amountOutReal)
        assertEquals(1_789_387_200_000L, result.finishedAt)
    }

    @Test
    fun getTransactionStatus_notFinished_finishedAtNull() = runTest {
        assertNull(statusFor("sending").finishedAt)
    }

    @Test
    fun getTransactionStatus_errorWithStringMessage_throwsReadableError() = runTest {
        val error = errorFor("""{"statusCode":404,"message":"Exchange not found by id: x","error":"Not Found"}""")

        assertEquals(404, error.statusCode)
        assertEquals("Exchange not found by id: x", error.message)
    }

    @Test
    fun getTransactionStatus_errorWithArrayMessage_joinsMessages() = runTest {
        val error = errorFor(
            """{"statusCode":400,"message":["toCurrency is required","toNetwork is required"],"error":"Bad Request"}"""
        )

        assertEquals("toCurrency is required; toNetwork is required", error.message)
    }

    @Test
    fun getTransactionStatus_errorWithObjectMessage_keepsObjectText() = runTest {
        val error = errorFor("""{"statusCode":400,"message":{"address":"invalid"},"error":"Bad Request"}""")

        assertEquals("""{"address":"invalid"}""", error.message)
    }

    private suspend fun statusFor(status: String): SwapProviderTransactionStatusResult {
        val repository = repository {
            respondJson(
                """{"id":"bx-1","status":"$status","request":{"depositAddress":"dep","amountToRequested":"0.7"},
                "exchanges":[
                    {"status":"finished","amountToReceived":"1.5","updated":"2026-09-14T11:00:00.000Z"},
                    {"status":"$status","amountToReceived":"0.68","updated":"2026-09-14T12:00:00.000Z"}
                ]}"""
            )
        }
        return repository.getTransactionStatus(SwapProviderStatusRequest("bx-1", "addr"))
    }

    private suspend fun errorFor(body: String): BackendBaltexResponseError {
        val repository = repository { respondJson(body, HttpStatusCode.BadRequest) }
        return assertFailsWith<BackendBaltexResponseError> {
            repository.getTransactionStatus(SwapProviderStatusRequest("x", "addr"))
        }
    }

    private fun repository(
        handler: MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
    ): BaltexRepository {
        val client = HttpClient(MockEngine { request -> handler(request) }) {
            install(ContentNegotiation) {
                json(Json { ignoreUnknownKeys = true; isLenient = true })
            }
        }
        return BaltexRepository(BaltexApi(client))
    }

    private fun sha256Hex(value: String): String =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).joinToString("") { "%02x".format(it) }
}
