package cash.p.terminal.modules.multiswap

import cash.p.terminal.modules.multiswap.providers.IMultiSwapProvider
import cash.p.terminal.modules.multiswap.providers.SwapProvidersOffer
import cash.p.terminal.network.pirate.data.entity.CexFlags
import cash.p.terminal.network.pirate.data.entity.FeatureFlags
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
    private val provider = mockk<IMultiSwapProvider> {
        every { id } returns "cex"
        every { isCex } returns true
    }
    private val assetFiatRateService = mockk<AssetFiatRateService>()
    private val currencyManager = mockk<CurrencyManager>()
    private val fiatCurrencyRateService = mockk<FiatCurrencyRateService>()
    private val cexMinimumAmount = CexMinimumAmount(assetFiatRateService, currencyManager, fiatCurrencyRateService)

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun unmetMinimum_usdBaseAmountBelowDollar_returnsDollarAmount() = runTest {
        usdBase(price = "100000")

        assertEquals(BigDecimal("0.00001"), unmetMinimum(btc, BigDecimal("0.00000999")))
    }

    @Test
    fun unmetMinimum_usdBaseExactlyDollar_returnsNull() = runTest {
        usdBase(price = "100000")

        assertNull(unmetMinimum(btc, BigDecimal("0.00001000")))
    }

    @Test
    fun unmetMinimum_typedDollarRoundedDown_returnsNull() = runTest {
        // 1 / 99950 = 0.0000100050..., FiatService floors a typed "$1" to 0.00001000
        usdBase(price = "99950")

        assertNull(unmetMinimum(btc, BigDecimal("0.00001000")))
        assertEquals(BigDecimal("0.00001"), unmetMinimum(btc, BigDecimal("0.00000999")))
    }

    @Test
    fun unmetMinimum_rubBaseExactlyDollar_returnsNull() = runTest {
        rubBase(tokenPrice = "90", rubPerUsd = "90")

        assertNull(unmetMinimum(bscToken, BigDecimal.ONE))
    }

    @Test
    fun unmetMinimum_rubBaseOneUnitBelowDollar_returnsDollarAmount() = runTest {
        rubBase(tokenPrice = "90", rubPerUsd = "90")

        val result = unmetMinimum(bscToken, BigDecimal("0.999999999999999999"))

        assertEquals(BigDecimal.ONE, result)
    }

    @Test
    fun unmetMinimum_longMinimum_roundedUpToFourSignificantDigits() = runTest {
        // $1 at 1360.17 is 0.000735202217369887 ETH
        rubBase(tokenPrice = "1360.17", rubPerUsd = "1")

        assertEquals(BigDecimal("0.0007353"), unmetMinimum(bscToken, BigDecimal("0.0007")))
    }

    @Test
    fun unmetMinimum_otherMinimum_isMeasuredInDollars() = runTest {
        rubBase(tokenPrice = "180", rubPerUsd = "90")

        assertEquals(BigDecimal("12.5"), unmetMinimum(bscToken, BigDecimal("12.49"), minimumUsd = "25"))
        assertNull(unmetMinimum(bscToken, BigDecimal("12.5"), minimumUsd = "25"))
    }

    @Test
    fun unmetMinimum_endlessDollarPrice_keepsTheExactBoundary() = runTest {
        // One token is $66666.(6), but one dollar is exactly 0.000015 of it
        rubBase(tokenPrice = "60000", rubPerUsd = "0.90")

        assertNull(unmetMinimum(bscToken, BigDecimal("0.000015")))
        assertEquals(BigDecimal("0.000015"), unmetMinimum(bscToken, BigDecimal("0.000014999999999999")))
    }

    @Test
    fun unmetMinimum_zeroMinimum_limitsNothing() = runTest {
        usdBase(price = "100000")

        assertNull(unmetMinimum(btc, BigDecimal("0.00000001"), minimumUsd = "0"))
    }

    @Test
    fun unmetMinimum_dex_returnsNull() = runTest {
        usdBase(price = "100000")
        every { provider.isCex } returns false

        assertNull(unmetMinimum(btc, BigDecimal("0.00000001")))
    }

    @Test
    fun unmetMinimum_noTokenPrice_returnsNull() = runTest {
        every { currencyManager.baseCurrency } returns USD
        every { assetFiatRateService.rate(btc, USD) } returns null

        assertNull(unmetMinimum(btc, BigDecimal("0.00000001")))
    }

    @Test
    fun unmetMinimum_noUsdRate_returnsNull() = runTest {
        rubBase(tokenPrice = "90", rubPerUsd = null)

        assertNull(unmetMinimum(bscToken, BigDecimal("0.5")))
    }

    @Test
    fun unmetMinimum_usdRateTimesOut_returnsNull() = runTest {
        rubBase(tokenPrice = "90", rubPerUsd = "90")
        coEvery { fiatCurrencyRateService.usdtToCurrencyRate("RUB") } coAnswers {
            delay(3.seconds)
            BigDecimal("90")
        }

        assertNull(unmetMinimum(bscToken, BigDecimal("0.5")))
    }

    @Test
    fun unmetMinimum_usdRateFailed_skipsLookupForAMinute() = runTest {
        rubBase(tokenPrice = "90", rubPerUsd = null)
        val start = Instant.fromEpochSeconds(1_000_000)
        mockkObject(Clock.System)
        every { Clock.System.now() } returns start

        unmetMinimum(bscToken, BigDecimal("0.5"))
        coEvery { fiatCurrencyRateService.usdtToCurrencyRate("RUB") } returns BigDecimal("90")
        every { Clock.System.now() } returns start + 59.seconds
        assertNull(unmetMinimum(bscToken, BigDecimal("0.5")))
        coVerify(exactly = 1) { fiatCurrencyRateService.usdtToCurrencyRate("RUB") }

        every { Clock.System.now() } returns start + 61.seconds
        assertEquals(BigDecimal.ONE, unmetMinimum(bscToken, BigDecimal("0.5")))
    }

    @Test
    fun unmetMinimum_usdRateFailedThenBaseChangedToUsd_appliesUsdMinimum() = runTest {
        rubBase(tokenPrice = "90", rubPerUsd = null)
        unmetMinimum(bscToken, BigDecimal("0.5"))

        usdBase(price = "100000")

        assertEquals(BigDecimal("0.00001"), unmetMinimum(btc, BigDecimal("0.00000999")))
    }

    private suspend fun unmetMinimum(token: Token, amount: BigDecimal, minimumUsd: String = "1"): BigDecimal? {
        val flags = FeatureFlags(cex = CexFlags(BigDecimal(minimumUsd)))
        return cexMinimumAmount.check(token, amount, SwapProvidersOffer(mockk(), flags)).unmetMinimum(provider)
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
