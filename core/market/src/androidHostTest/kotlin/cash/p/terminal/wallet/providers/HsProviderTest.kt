package cash.p.terminal.wallet.providers

import cash.p.terminal.network.pirate.domain.enity.PriceChangeCoinInfo
import cash.p.terminal.network.pirate.domain.repository.PiratePlaceRepository
import cash.p.terminal.wallet.di.MARKET_HTTP_CLIENT
import cash.p.terminal.wallet.di.marketHttpClient
import cash.p.terminal.wallet.models.MarketTicker
import cash.p.terminal.wallet.models.RankMultiValue
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.ServerResponseException
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.core.qualifier.named
import org.koin.dsl.module
import java.math.BigDecimal
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class HsProviderTest {

    private val piratePlaceRepository = mockk<PiratePlaceRepository>()
    private val requests = mutableListOf<HttpRequestData>()
    private var reply = "[]" to HttpStatusCode.OK
    private val engine = MockEngine { request ->
        requests += request
        respond(reply.first, reply.second, headersOf(HttpHeaders.ContentType, "application/json; charset=utf-8"))
    }
    private lateinit var hsProvider: HsProvider

    @Before
    fun setUp() {
        startKoin {
            modules(module {
                single { piratePlaceRepository }
                single(named(MARKET_HTTP_CLIENT)) { marketHttpClient(engine) }
            })
        }
        hsProvider = HsProvider(baseUrl = "https://example.com", apiKey = "key")
    }

    @After
    fun tearDown() {
        stopKoin()
    }

    private fun priceInfo(uid: String) = PriceChangeCoinInfo(
        uid = uid,
        price = BigDecimal.ONE,
        priceChange1h = BigDecimal.ZERO,
        priceChange24h = BigDecimal.ZERO,
        priceChange7d = BigDecimal.ZERO,
        priceChange30d = BigDecimal.ZERO,
        priceChange1y = BigDecimal.ZERO,
        priceChangeMax = BigDecimal.ZERO,
        lastUpdated = 1L
    )

    @Test
    fun getCoinPrices_requestedUids_returnedKeyedByRequestedUid() = runTest {
        coEvery {
            piratePlaceRepository.getCoinsPriceChange(listOf("weth", "bitcoin"), "usd")
        } returns listOf(priceInfo("weth"), priceInfo("bitcoin"))

        val prices = hsProvider.getCoinPrices(listOf("weth", "bitcoin"), "usd")

        assertEquals(setOf("weth", "bitcoin"), prices.map { it.coinUid }.toSet())
        coVerify(exactly = 1) { piratePlaceRepository.getCoinsPriceChange(listOf("weth", "bitcoin"), "usd") }
    }

    @Test
    fun getCoinPrices_duplicateUid_requestedOnce() = runTest {
        coEvery {
            piratePlaceRepository.getCoinsPriceChange(listOf("bitcoin"), "usd")
        } returns listOf(priceInfo("bitcoin"))

        hsProvider.getCoinPrices(listOf("bitcoin", "bitcoin"), "usd")

        coVerify(exactly = 1) { piratePlaceRepository.getCoinsPriceChange(listOf("bitcoin"), "usd") }
    }

    @Test
    fun getCoinPrices_repositoryReturnsNull_emptyList() = runTest {
        coEvery { piratePlaceRepository.getCoinsPriceChange(any(), any()) } returns null

        val prices = hsProvider.getCoinPrices(listOf("bitcoin"), "usd")

        assertTrue(prices.isEmpty())
    }

    @Test
    fun marketTickers_serverAnswer_isParsedAndRequestCarriesKeyAndCurrency() = runTest {
        reply = """
            [{"base":"DASH","target":"USDT","volume":"228436.11","price":"33.28",
            "volume_in_currency":"7595144","market_name":"Binance","market_logo":"https://logo",
            "trade_url":null,"whitelisted":true}]
        """ to HttpStatusCode.OK

        val tickers = hsProvider.marketTickers("dash", "usd")

        val expected = MarketTicker(
            base = "DASH",
            target = "USDT",
            marketName = "Binance",
            marketImageUrl = "https://logo",
            volume = BigDecimal("228436.11"),
            fiatVolume = BigDecimal("7595144"),
            tradeUrl = null,
            verified = true,
        )
        assertEquals(listOf(expected), tickers)
        val request = requests.single()
        assertEquals("https://example.com/v1/exchanges/tickers/dash?currency=usd", request.url.toString())
        assertEquals("key", request.headers["apikey"])
    }

    @Test
    fun marketTickers_serverError_takenFromPiratePlace() = runTest {
        reply = """{"error":"Coin not found"}""" to HttpStatusCode.NotFound
        coEvery { piratePlaceRepository.getMarketTickers("dash") } returns emptyList()

        assertTrue(hsProvider.marketTickers("dash", "usd").isEmpty())

        coVerify(exactly = 1) { piratePlaceRepository.getMarketTickers("dash") }
    }

    @Test
    fun rankMultiValues_periodsLeftOut_areNull() = runTest {
        reply = """
            [{"uid":"bitcoin","value_1d":"1","value_7d":"2.50","value_30d":"3"},
            {"uid":"rare","value_30d":"4"}]
        """ to HttpStatusCode.OK

        val ranks = hsProvider.rankMultiValues("cex_volume", "USD")

        val expected = listOf(
            RankMultiValue("bitcoin", BigDecimal("1"), BigDecimal("2.50"), BigDecimal("3")),
            RankMultiValue("rare", null, null, BigDecimal("4")),
        )
        assertEquals(expected, ranks)
        assertEquals(
            "https://example.com/v1/analytics/ranks?currency=USD&type=cex_volume",
            requests.single().url.toString()
        )
    }

    @Test
    fun rankMultiValues_serverError_throws() = runTest {
        reply = "oops" to HttpStatusCode.BadGateway

        assertFailsWith<ServerResponseException> { hsProvider.rankMultiValues("cex_volume", "USD") }
    }

    // runBlocking: the virtual clock of runTest would jump over the request timeout before the engine answers
    @Test
    fun historicalCoinPriceSingle_serverAnswer_isParsed() = runBlocking {
        reply = """{"timestamp":90,"price":"33.10"}""" to HttpStatusCode.OK

        val response = hsProvider.historicalCoinPriceSingle("dash", "EUR", 100L)

        assertEquals(HistoricalCoinPriceResponse(90L, BigDecimal("33.10")), response)
        assertEquals(
            "https://example.com/v1/coins/dash/price_history?currency=EUR&timestamp=100",
            requests.single().url.toString()
        )
    }

    @Test
    fun historicalCoinPriceSingle_answerWithoutPriceOrTime_isNotReplacedWithTheCurrentPrice() = runBlocking {
        reply = """{"timestamp":90,"price":null}""" to HttpStatusCode.OK
        assertEquals(HistoricalCoinPriceResponse(90L, null), hsProvider.historicalCoinPriceSingle("dash", "EUR", 100L))

        listOf("""{"price":"33.1"}""", """{"timestamp":null,"price":"33.1"}""").forEach { answer ->
            reply = answer to HttpStatusCode.OK
            assertEquals(
                HistoricalCoinPriceResponse(0L, BigDecimal("33.1")),
                hsProvider.historicalCoinPriceSingle("dash", "EUR", 100L)
            )
        }
    }

    @Test
    fun historicalCoinPriceSingle_serverError_takenFromPiratePlace() = runTest {
        reply = "oops" to HttpStatusCode.BadGateway
        coEvery { piratePlaceRepository.getCoinInfo("dash") } returns mockk {
            every { price } returns mapOf("eur" to BigDecimal.TEN)
        }

        assertEquals(
            HistoricalCoinPriceResponse(100L, BigDecimal.TEN),
            hsProvider.historicalCoinPriceSingle("dash", "EUR", 100L)
        )
    }
}
