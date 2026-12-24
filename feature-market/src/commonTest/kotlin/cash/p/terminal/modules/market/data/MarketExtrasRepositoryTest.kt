package cash.p.terminal.modules.market.data

import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.network.pirate.domain.market.ConverterQuote
import cash.p.terminal.network.pirate.domain.market.CurrencyInfo
import cash.p.terminal.network.pirate.domain.market.PlaceRequestException
import cash.p.terminal.network.pirate.domain.market.PricePoint
import cash.p.terminal.network.pirate.domain.market.RankPoint
import cash.p.terminal.network.pirate.domain.repository.PlaceMarketsRepository
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.models.RankMultiValue
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class MarketExtrasRepositoryTest {

    private val places = mockk<PlaceMarketsRepository>()
    private val marketKit = mockk<MarketKitWrapper>()
    private val repository = MarketExtrasRepository(places, marketKit)

    private fun quote(prices: Map<String, BigDecimal>) = ConverterQuote("tether", prices, null, null)

    @Test
    fun usdRate_tetherBelowOneDollar_dividesByUsdPriceInsteadOfAssumingOne() = runTest {
        val prices = mapOf("usd" to BigDecimal("0.5"), "rub" to BigDecimal("45"))
        coEvery { places.converterQuote("tether") } returns quote(prices)

        val rate = repository.usdRate("RUB")

        assertEquals(0, BigDecimal("90").compareTo(rate?.fromUsd(BigDecimal.ONE)))
    }

    @Test
    fun usdRate_currencyMissingFromQuote_isNullNotOne() = runTest {
        coEvery { places.converterQuote("tether") } returns quote(mapOf("usd" to BigDecimal.ONE))

        assertNull(repository.usdRate("RUB"))
    }

    @Test
    fun usdRate_usd_skipsTheNetwork() = runTest {
        assertEquals(BigDecimal("3"), repository.usdRate("USD")?.fromUsd(BigDecimal("3")))

        coVerify(exactly = 0) { places.converterQuote(any()) }
    }

    @Test
    fun usdRate_repeatedRequests_askTheServerOnce() = runTest {
        val prices = mapOf("usd" to BigDecimal.ONE, "eur" to BigDecimal("0.9"))
        coEvery { places.converterQuote("tether") } returns quote(prices)

        repository.usdRate("EUR")
        repository.usdRate("EUR")

        coVerify(exactly = 1) { places.converterQuote("tether") }
    }

    @Test
    fun cexVolumes_missingPeriods_stayNull() = runTest {
        coEvery { marketKit.cexVolumeRanks("USD") } returns
            listOf(
                RankMultiValue("bitcoin", BigDecimal.ONE, BigDecimal("7"), BigDecimal("30")),
                RankMultiValue("dash", BigDecimal.ONE, null, BigDecimal("3")),
            )

        val volumes = repository.cexVolumes()

        assertEquals(CexVolumeUsd(BigDecimal("7"), BigDecimal("30")), volumes["bitcoin"])
        assertEquals(CexVolumeUsd(null, BigDecimal("3")), volumes["dash"])
        assertNull(volumes["unknown"])
    }

    @Test
    fun cexVolumes_secondCallWithinCachePeriod_doesNotRequestAgain() = runTest {
        coEvery { marketKit.cexVolumeRanks("USD") } returns emptyList()

        repository.cexVolumes()
        repository.cexVolumes()

        coVerify(exactly = 1) { marketKit.cexVolumeRanks("USD") }
    }

    @Test
    fun dayRange_series_isHighestAndLowestValue() = runTest {
        coEvery { places.priceSeries("bitcoin", ChartPeriod.DAY) } returns
            listOf(PricePoint(1, 10.0), PricePoint(2, 30.0), PricePoint(3, 20.0))

        assertEquals(DayRange(high = 30.0, low = 10.0), repository.dayRange("bitcoin"))
    }

    @Test
    fun dayRange_zeroInTheSeries_isNotTheLowestPrice() = runTest {
        coEvery { places.priceSeries("bitcoin", ChartPeriod.DAY) } returns
            listOf(PricePoint(1, 10.0), PricePoint(2, 0.0), PricePoint(3, 20.0))

        assertEquals(DayRange(high = 20.0, low = 10.0), repository.dayRange("bitcoin"))
    }

    @Test
    fun dayRange_emptySeries_isNullAndFailureIsNotSwallowed() = runTest {
        coEvery { places.priceSeries("a", ChartPeriod.DAY) } returns emptyList()
        coEvery { places.priceSeries("b", ChartPeriod.DAY) } throws PlaceRequestException(404)

        assertNull(repository.dayRange("a"))
        assertTrue(runCatching { repository.dayRange("b") }.exceptionOrNull() is PlaceRequestException)
    }

    @Test
    fun rankJournal_failedJournal_throws() = runTest {
        coEvery { places.rankSeries("b", ChartPeriod.YEAR) } throws PlaceRequestException(404)

        assertTrue(runCatching { repository.rankJournal("b", RankChangeWindow.Month) }.isFailure)
    }

    @Test
    fun rankJournal_usesMonthJournalForDayAndYearJournalForMonth() = runTest {
        coEvery { places.rankSeries(any(), any()) } returns listOf(RankPoint(0, 5))

        repository.rankJournal("a", RankChangeWindow.Day)
        repository.rankJournal("a", RankChangeWindow.Month)

        coVerify { places.rankSeries("a", ChartPeriod.MONTH) }
        coVerify { places.rankSeries("a", ChartPeriod.YEAR) }
    }

    @Test
    fun currencies_onlyRealOnesWithARate() = runTest {
        val prices = mapOf("usd" to BigDecimal.ONE, "eur" to BigDecimal("0.9"), "btc" to BigDecimal("0.00001"))
        coEvery { places.converterQuote("tether") } returns quote(prices)
        coEvery { places.currencies() } returns
            listOf(currency("eur", isReal = true), currency("ars", isReal = true), currency("btc", isReal = false))

        assertEquals(listOf("eur"), repository.currencies().map { it.id })
    }

    @Test
    fun usdRate_answerWithoutTheCurrency_isAskedAgain() = runTest {
        coEvery { places.converterQuote("tether") } returnsMany listOf(
            quote(mapOf("usd" to BigDecimal.ONE)),
            quote(mapOf("usd" to BigDecimal.ONE, "eur" to BigDecimal("0.9"))),
        )

        assertNull(repository.usdRate("EUR"))
        assertNotNull(repository.usdRate("EUR"))
    }

    @Test
    fun currencies_firstAnswerWithoutRates_secondCallBringsThem() = runTest {
        coEvery { places.converterQuote("tether") } returnsMany listOf(
            quote(emptyMap()),
            quote(mapOf("usd" to BigDecimal.ONE, "eur" to BigDecimal("0.9"))),
        )
        coEvery { places.currencies() } returns listOf(currency("eur", isReal = true))

        assertTrue(repository.currencies().isEmpty())
        assertEquals(listOf("eur"), repository.currencies().map { it.id })
    }

    @Test
    fun currencies_answerWithPartOfTheRates_nextCallBringsTheRest() = runTest {
        val partial = mapOf("usd" to BigDecimal.ONE, "eur" to BigDecimal("0.9"))
        coEvery { places.converterQuote("tether") } returnsMany listOf(
            quote(partial),
            quote(partial + ("gbp" to BigDecimal("0.8"))),
        )
        coEvery { places.currencies() } returns listOf(currency("eur", isReal = true), currency("gbp", isReal = true))

        assertEquals(listOf("eur"), repository.currencies().map { it.id })
        assertEquals(listOf("eur", "gbp"), repository.currencies().map { it.id })
    }

    private fun currency(id: String, isReal: Boolean) = CurrencyInfo(
        id = id, name = id, symbol = id, designation = null,
        isRealCurrency = isReal, isPopular = false, image = null, country = null,
    )
}
