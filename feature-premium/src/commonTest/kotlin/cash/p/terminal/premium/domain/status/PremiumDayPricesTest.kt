package cash.p.terminal.premium.domain.status

import cash.p.terminal.premium.domain.rule.PremiumCoin
import cash.p.terminal.premium.domain.rule.UNITS_PER_COIN
import org.junit.Test
import java.math.BigDecimal
import java.math.BigInteger
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PremiumDayPricesTest {

    // $100 is 50 COSA.
    private val prices = PremiumDayPrices(dayEpochSeconds = 0, prices = mapOf(PremiumCoin.COSA to BigDecimal(2)))

    @Test
    fun missingCoins_worthNinetyNineDollars_nothingMissing() {
        assertEquals(BigInteger.ZERO, prices.missingCoins(PremiumCoin.COSA, coins("49.5")))
    }

    @Test
    fun missingCoins_belowTolerance_wholeCoinsUpToTheAskedHundred() {
        assertEquals(BigInteger.TWO, prices.missingCoins(PremiumCoin.COSA, coins("48.9")))
    }

    @Test
    fun missingCoins_priceUnknown_null() {
        assertNull(prices.missingCoins(PremiumCoin.PIRATE, BigInteger.ZERO))
    }

    private fun coins(amount: String) = BigDecimal(amount).multiply(BigDecimal(UNITS_PER_COIN)).toBigInteger()
}
