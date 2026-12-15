package cash.p.terminal.premium.data.price

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import cash.p.terminal.network.blocksdecoded.CoinPriceHistoryApi
import cash.p.terminal.network.blocksdecoded.CoinPricePoint
import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.network.pirate.domain.enity.CoinPriceChart
import cash.p.terminal.network.pirate.domain.repository.PiratePlaceRepository
import cash.p.terminal.premium.data.database.PremiumDatabase
import cash.p.terminal.premium.data.database.PremiumDatabaseConstructor
import cash.p.terminal.premium.data.database.SinglePremiumDatabaseRouter
import cash.p.terminal.premium.data.database.StaticPremiumDatabaseProvider
import cash.p.terminal.premium.domain.rule.PremiumCoin
import cash.p.terminal.premium.domain.rule.PremiumRule.DAY_SECONDS
import cash.p.terminal.wallet.MarketApiConfig
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import java.io.IOException
import java.math.BigDecimal
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Clock
import kotlin.time.Instant

class PremiumDailyPriceProviderTest {

    private val database: PremiumDatabase = Room.inMemoryDatabaseBuilder<PremiumDatabase>(
        factory = PremiumDatabaseConstructor::initialize,
    ).setDriver(BundledSQLiteDriver()).build()

    private val pcash = mockk<PiratePlaceRepository>()
    private val blocksDecoded = mockk<CoinPriceHistoryApi>()
    private val provider = PremiumDailyPriceProvider(
        premiumDatabaseRouter = SinglePremiumDatabaseRouter(StaticPremiumDatabaseProvider(database)),
        piratePlaceRepository = pcash,
        coinPriceHistoryApi = blocksDecoded,
        marketApiConfig = MarketApiConfig(BASE_URL, KEY),
        clock = FixedClock,
    )

    @After
    fun tearDown() = database.close()

    private fun pcashMonth(vararg points: Pair<Long, String>) {
        coEvery { pcash.getCoinPriceChart("piratecash", ChartPeriod.MONTH) } returns
            points.map { (seconds, price) -> CoinPriceChart(seconds * 1000, BigDecimal(price)) }
    }

    private fun blocksDecodedAnswers(day: Long, point: CoinPricePoint?) {
        coEvery { blocksDecoded.usdPrice(BASE_URL, KEY, "piratecash", day) } returns point
    }

    @Test
    fun price_recentDayExactMidnightOnPcash_usesPcashWithoutBlocksDecoded() = runTest {
        pcashMonth(RECENT - 3600 to "0.9", RECENT to "0.02", RECENT + 3600 to "0.8")

        assertEquals(BigDecimal("0.02"), provider.price(PremiumCoin.PIRATE, RECENT))
        coVerify(exactly = 0) { blocksDecoded.usdPrice(any(), any(), any(), any()) }
    }

    @Test
    fun price_recentDayWithoutExactMidnight_fallsBackToBlocksDecoded() = runTest {
        pcashMonth(RECENT + 1 to "0.9")
        blocksDecodedAnswers(RECENT, CoinPricePoint(RECENT, BigDecimal("0.03")))

        assertEquals(BigDecimal("0.03"), provider.price(PremiumCoin.PIRATE, RECENT))
    }

    @Test
    fun price_pcashFails_fallsBackToBlocksDecoded() = runTest {
        coEvery { pcash.getCoinPriceChart(any(), any()) } throws IOException("down")
        blocksDecodedAnswers(RECENT, CoinPricePoint(RECENT, BigDecimal("0.03")))

        assertEquals(BigDecimal("0.03"), provider.price(PremiumCoin.PIRATE, RECENT))
    }

    @Test
    fun price_pcashZeroPrice_isRejectedAndBlocksDecodedAsked() = runTest {
        pcashMonth(RECENT to "0")
        blocksDecodedAnswers(RECENT, CoinPricePoint(RECENT, BigDecimal("0.03")))

        assertEquals(BigDecimal("0.03"), provider.price(PremiumCoin.PIRATE, RECENT))
    }

    @Test
    fun price_dayAtThirtyDayBoundary_asksPcash() = runTest {
        pcashMonth(OLDEST_RECENT to "0.02")

        assertEquals(BigDecimal("0.02"), provider.price(PremiumCoin.PIRATE, OLDEST_RECENT))
    }

    @Test
    fun price_dayBeforeThirtyDayWindow_skipsPcash() = runTest {
        val old = OLDEST_RECENT - DAY_SECONDS
        blocksDecodedAnswers(old, CoinPricePoint(old, BigDecimal("0.05")))

        assertEquals(BigDecimal("0.05"), provider.price(PremiumCoin.PIRATE, old))
        coVerify(exactly = 0) { pcash.getCoinPriceChart(any(), any()) }
    }

    @Test
    fun price_blocksDecodedNearestPointNotMidnight_isMissing() = runTest {
        val old = OLDEST_RECENT - DAY_SECONDS
        blocksDecodedAnswers(old, CoinPricePoint(old + 60, BigDecimal("0.05")))

        assertNull(provider.price(PremiumCoin.PIRATE, old))
    }

    @Test
    fun price_zeroOrAbsentPrice_isMissingAndNotCached() = runTest {
        val old = OLDEST_RECENT - DAY_SECONDS
        blocksDecodedAnswers(old, CoinPricePoint(old, BigDecimal.ZERO))
        assertNull(provider.price(PremiumCoin.PIRATE, old))
        blocksDecodedAnswers(old, CoinPricePoint(old, null))
        assertNull(provider.price(PremiumCoin.PIRATE, old))

        blocksDecodedAnswers(old, CoinPricePoint(old, BigDecimal("0.05")))

        assertEquals(BigDecimal("0.05"), provider.price(PremiumCoin.PIRATE, old))
    }

    @Test
    fun price_storedDay_neverAsksAgainEvenWhenSourcesChange() = runTest {
        pcashMonth(RECENT to "0.02")
        provider.price(PremiumCoin.PIRATE, RECENT)
        pcashMonth(RECENT to "0.9")

        assertEquals(BigDecimal("0.02"), provider.price(PremiumCoin.PIRATE, RECENT))
        coVerify(exactly = 1) { pcash.getCoinPriceChart(any(), any()) }
    }

    @Test
    fun price_concurrentCallers_fetchOnceAndGetSamePrice() = runTest {
        var answer = "0.02"
        coEvery { pcash.getCoinPriceChart("piratecash", ChartPeriod.MONTH) } coAnswers {
            val price = answer
            answer = "0.9"
            delay(1_000)
            listOf(CoinPriceChart(RECENT * 1000, BigDecimal(price)))
        }

        val prices = List(3) { async { provider.price(PremiumCoin.PIRATE, RECENT) } }.awaitAll()

        assertEquals(List(3) { BigDecimal("0.02") }, prices)
        coVerify(exactly = 1) { pcash.getCoinPriceChart(any(), any()) }
    }

    @Test
    fun price_cosa_asksCosantaUid() = runTest {
        coEvery { pcash.getCoinPriceChart("cosanta", ChartPeriod.MONTH) } returns
            listOf(CoinPriceChart(RECENT * 1000, BigDecimal("1.5")))

        assertEquals(BigDecimal("1.5"), provider.price(PremiumCoin.COSA, RECENT))
    }

    private object FixedClock : Clock {
        override fun now(): Instant = Instant.fromEpochSeconds(NOW)
    }

    private companion object {
        const val BASE_URL = "https://api.example.com"
        const val KEY = "key"
        const val NOW = 1_765_290_000L
        const val RECENT = 1_765_238_400L
        const val OLDEST_RECENT = NOW - 30 * DAY_SECONDS
    }
}
