package cash.p.terminal.modules.multiswap

import cash.p.terminal.network.pirate.domain.useCase.FiatCurrencyRateService
import cash.p.terminal.wallet.Token
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.entities.Currency
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class CexMinimumAmountTest {

    private val btc = mockk<Token> { every { decimals } returns 8 }
    private val bscToken = mockk<Token> { every { decimals } returns 18 }
    private val assetFiatRateService = mockk<AssetFiatRateService>()
    private val currencyManager = mockk<CurrencyManager>()
    private val fiatCurrencyRateService = mockk<FiatCurrencyRateService>()
    private val cexMinimumAmount = CexMinimumAmount(assetFiatRateService, currencyManager, fiatCurrencyRateService)

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun belowMinimum_usdBaseAmountBelowDollar_returnsDollarAmount() = runTest {
        usdBase(price = "100000")

        assertEquals(BigDecimal("0.00001"), cexMinimumAmount.belowMinimum(btc, BigDecimal("0.00000999")))
    }

    @Test
    fun belowMinimum_usdBaseExactlyDollar_returnsNull() = runTest {
        usdBase(price = "100000")

        assertNull(cexMinimumAmount.belowMinimum(btc, BigDecimal("0.00001000")))
    }

    @Test
    fun belowMinimum_typedDollarRoundedDown_returnsNull() = runTest {
        // 1 / 99950 = 0.0000100050..., FiatService floors a typed "$1" to 0.00001000
        usdBase(price = "99950")

        assertNull(cexMinimumAmount.belowMinimum(btc, BigDecimal("0.00001000")))
        assertEquals(BigDecimal("0.00001"), cexMinimumAmount.belowMinimum(btc, BigDecimal("0.00000999")))
    }

    @Test
    fun belowMinimum_rubBaseExactlyDollar_returnsNull() = runTest {
        rubBase(tokenPrice = "90", rubPerUsd = "90")

        assertNull(cexMinimumAmount.belowMinimum(bscToken, BigDecimal.ONE))
    }

    @Test
    fun belowMinimum_rubBaseOneUnitBelowDollar_returnsDollarAmount() = runTest {
        rubBase(tokenPrice = "90", rubPerUsd = "90")

        val result = cexMinimumAmount.belowMinimum(bscToken, BigDecimal("0.999999999999999999"))

        assertEquals(BigDecimal.ONE, result)
    }

    @Test
    fun belowMinimum_longMinimum_roundedUpToFourSignificantDigits() = runTest {
        // $1 at 1360.17 is 0.000735202217369887 ETH
        rubBase(tokenPrice = "1360.17", rubPerUsd = "1")

        assertEquals(BigDecimal("0.0007353"), cexMinimumAmount.belowMinimum(bscToken, BigDecimal("0.0007")))
    }

    @Test
    fun belowMinimum_noTokenPrice_returnsNull() = runTest {
        every { currencyManager.baseCurrency } returns USD
        every { assetFiatRateService.rate(btc, USD) } returns null

        assertNull(cexMinimumAmount.belowMinimum(btc, BigDecimal("0.00000001")))
    }

    @Test
    fun belowMinimum_noUsdRate_returnsNull() = runTest {
        rubBase(tokenPrice = "90", rubPerUsd = null)

        assertNull(cexMinimumAmount.belowMinimum(bscToken, BigDecimal("0.5")))
    }

    @Test
    fun belowMinimum_usdRateTimesOut_returnsNull() = runTest {
        rubBase(tokenPrice = "90", rubPerUsd = "90")
        coEvery { fiatCurrencyRateService.usdtToCurrencyRate("RUB") } coAnswers {
            delay(3.seconds)
            BigDecimal("90")
        }

        assertNull(cexMinimumAmount.belowMinimum(bscToken, BigDecimal("0.5")))
    }

    @Test
    fun belowMinimum_usdRateFailed_skipsLookupForAMinute() = runTest {
        rubBase(tokenPrice = "90", rubPerUsd = null)
        val start = Instant.fromEpochSeconds(1_000_000)
        mockkObject(Clock.System)
        every { Clock.System.now() } returns start

        cexMinimumAmount.belowMinimum(bscToken, BigDecimal("0.5"))
        coEvery { fiatCurrencyRateService.usdtToCurrencyRate("RUB") } returns BigDecimal("90")
        every { Clock.System.now() } returns start + 59.seconds
        assertNull(cexMinimumAmount.belowMinimum(bscToken, BigDecimal("0.5")))
        coVerify(exactly = 1) { fiatCurrencyRateService.usdtToCurrencyRate("RUB") }

        every { Clock.System.now() } returns start + 61.seconds
        assertEquals(BigDecimal.ONE, cexMinimumAmount.belowMinimum(bscToken, BigDecimal("0.5")))
    }

    @Test
    fun belowMinimum_usdRateFailedThenBaseChangedToUsd_appliesUsdMinimum() = runTest {
        rubBase(tokenPrice = "90", rubPerUsd = null)
        cexMinimumAmount.belowMinimum(bscToken, BigDecimal("0.5"))

        usdBase(price = "100000")

        assertEquals(BigDecimal("0.00001"), cexMinimumAmount.belowMinimum(btc, BigDecimal("0.00000999")))
    }

    private fun usdBase(price: String) {
        every { currencyManager.baseCurrency } returns USD
        every { assetFiatRateService.rate(btc, USD) } returns BigDecimal(price)
        coEvery { fiatCurrencyRateService.usdtToCurrencyRate("USD") } returns BigDecimal.ONE
    }

    private fun rubBase(tokenPrice: String, rubPerUsd: String?) {
        every { currencyManager.baseCurrency } returns RUB
        every { assetFiatRateService.rate(bscToken, RUB) } returns BigDecimal(tokenPrice)
        coEvery { fiatCurrencyRateService.usdtToCurrencyRate("RUB") } returns rubPerUsd?.let(::BigDecimal)
    }

    private companion object {
        val USD = Currency("USD", "$", 2)
        val RUB = Currency("RUB", "₽", 2)
    }
}
