package cash.p.terminal.featureStacking.ui.stackingCoinScreen

import cash.p.terminal.featureStacking.ui.staking.StackingType
import cash.p.terminal.network.pirate.domain.enity.PriceChangeCoinInfo
import cash.p.terminal.network.pirate.domain.repository.PiratePlaceRepository
import cash.p.terminal.network.pirate.domain.useCase.FiatCurrencyRateService
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal

class StakingPriceProviderTest {

    private val repository = mockk<PiratePlaceRepository>()
    private val rates = mockk<FiatCurrencyRateService>()
    private val provider = StakingPriceProvider(repository, rates)

    @Test
    fun price_baseCurrencyKnown_usesItDirectly() = runTest {
        coEvery { repository.getCoinsPriceChange(any(), "EUR") } returns listOf(info("2"))

        assertEquals(BigDecimal("2"), provider.price(StackingType.PCASH, "EUR"))
    }

    @Test
    fun price_serverKnowsNoCurrency_usesUsdTimesRate() = runTest {
        coEvery { repository.getCoinsPriceChange(any(), "XYZ") } returns null
        coEvery { repository.getCoinsPriceChange(any(), "USD") } returns listOf(info("2"))
        coEvery { rates.usdtToCurrencyRate("XYZ") } returns BigDecimal("30")

        assertEquals(BigDecimal("60"), provider.price(StackingType.PCASH, "XYZ"))
    }

    @Test
    fun price_zeroPrice_isMissing() = runTest {
        coEvery { repository.getCoinsPriceChange(any(), "USD") } returns listOf(info("0"))

        assertNull(provider.price(StackingType.PCASH, "USD"))
    }

    @Test
    fun price_usdBaseAndNoPrice_doesNotAskUsdTwice() = runTest {
        coEvery { repository.getCoinsPriceChange(any(), "USD") } returns null

        assertNull(provider.price(StackingType.PCASH, "USD"))
        coVerify(exactly = 1) { repository.getCoinsPriceChange(any(), "USD") }
    }

    private fun info(price: String) = PriceChangeCoinInfo(
        uid = StackingType.PCASH.coinUid, price = BigDecimal(price), priceChange1h = BigDecimal.ZERO,
        priceChange24h = BigDecimal.ZERO, priceChange7d = BigDecimal.ZERO, priceChange30d = BigDecimal.ZERO,
        priceChange1y = BigDecimal.ZERO, priceChangeMax = BigDecimal.ZERO, lastUpdated = 0,
    )
}
