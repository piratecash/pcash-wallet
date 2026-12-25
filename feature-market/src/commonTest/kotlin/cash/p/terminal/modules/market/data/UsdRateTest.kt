package cash.p.terminal.modules.market.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal

class UsdRateTest {

    private val tether = mapOf("usd" to BigDecimal("0.99"), "rub" to BigDecimal("99"), "eur" to BigDecimal.ZERO)

    @Test
    fun from_fiatPrices_isRatioOfThePricesNotUsdEqualsOne() {
        val rate = UsdRate.from(tether, "RUB")

        assertEquals(0, BigDecimal("100").compareTo(rate?.fromUsd(BigDecimal.ONE)))
        assertEquals(200.0, rate?.fromUsd(2.0) ?: 0.0, 1e-9)
    }

    @Test
    fun from_usd_needsNoPrices() {
        val rate = UsdRate.from(emptyMap(), "usd")

        assertEquals(BigDecimal("5"), rate?.fromUsd(BigDecimal("5")))
    }

    @Test
    fun from_missingOrZeroPrice_hasNoRate() {
        assertNull(UsdRate.from(tether, "gbp"))
        assertNull(UsdRate.from(tether, "eur"))
        assertNull(UsdRate.from(mapOf("rub" to BigDecimal("99")), "rub"))
        assertNotNull(UsdRate.from(tether, "rub"))
    }
}
