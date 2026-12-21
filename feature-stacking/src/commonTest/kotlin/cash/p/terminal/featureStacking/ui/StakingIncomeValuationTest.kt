package cash.p.terminal.featureStacking.ui

import cash.p.terminal.network.pirate.domain.enity.CoinPriceChart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal

class StakingIncomeValuationTest {

    @Test
    fun dailyRates_severalPointsInDay_earliestWins() {
        val rates = dailyRates(listOf(rate(3, "0.50", hourOffset = 6), rate(3, "0.25")))

        assertEquals(BigDecimal("0.25"), rates[3L])
    }

    @Test
    fun dailyRates_zeroPrice_dayHasNoRate() {
        val rates = dailyRates(listOf(rate(3, "0"), rate(4, "0.1")))

        assertNull(rates[3L])
        assertEquals(BigDecimal("0.1"), rates[4L])
    }

    @Test
    fun dailyRates_zeroEarliestButPositiveLater_usesLaterPositive() {
        val rates = dailyRates(listOf(rate(3, "0"), rate(3, "0.4", hourOffset = 2)))

        assertEquals(BigDecimal("0.4"), rates[3L])
    }

    @Test
    fun epochDay_beforeEpoch_roundsDown() {
        assertEquals(-1L, epochDay(-1))
    }

    private fun rate(day: Long, price: String, hourOffset: Long = 0) =
        CoinPriceChart(timestamp = day * MILLIS_IN_DAY + hourOffset * 3_600_000L, price = BigDecimal(price))
}
