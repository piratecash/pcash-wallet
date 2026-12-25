package cash.p.terminal.featureStacking.ui.stackingCoinScreen

import cash.p.terminal.network.pirate.domain.enity.PayoutType
import cash.p.terminal.network.pirate.domain.enity.PricePoint
import cash.p.terminal.network.pirate.domain.enity.Stake
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

private const val HOUR = 3_600_000L
private const val DAY = 24 * HOUR

class StakingChartPointsTest {

    // 2024-03-15 12:00 UTC
    private val now = 19_797L * DAY + 12 * HOUR
    private val today = 19_797L

    @Test
    fun stakingChartPoints_dayWindow_onlyIncomeOfLast24HoursOldestFirst() {
        val history = listOf(
            income(1, now - 2 * HOUR, "1"),
            income(2, now - 25 * HOUR, "9"),
            income(3, now - 10 * HOUR, "2"),
            payout(4, now - HOUR),
        )

        val points = points(StakingChartWindow.DAY, history = history)

        assertEquals(listOf("2", "1"), points.map { it.coins.toPlainString() })
    }

    @Test
    fun stakingChartPoints_weekWindow_dropsDayInProgress() {
        val days = (today - 2..today).map { day(it, "1") }

        val points = points(StakingChartWindow.WEEK, days = days)

        assertEquals(2, points.size)
        assertEquals((today - 1) * DAY / 1000, points.last().timestampSec)
    }

    @Test
    fun stakingChartPoints_weekWindow_onlyDayInProgress_isKept() {
        assertEquals(1, points(StakingChartWindow.WEEK, days = listOf(day(today, "1"))).size)
    }

    @Test
    fun stakingChartPoints_weekWindow_leavesGapsInsteadOfFillingZeros() {
        val days = listOf(day(today - 5, "1"), day(today - 2, "1"))

        assertEquals(2, points(StakingChartWindow.WEEK, days = days).size)
    }

    @Test
    fun stakingChartPoints_monthWindow_excludesOlderThan30Days() {
        val days = listOf(day(today - 31, "5"), day(today - 30, "1"), day(today - 1, "1"))

        assertEquals(listOf("1", "1"), points(StakingChartWindow.MONTH, days = days).map { it.coins.toPlainString() })
    }

    @Test
    fun stakingChartPoints_yearWindow_sumsDaysByUtcMonthWithMonthInProgress() {
        val days = listOf(day(today, "4"), day(today - 1, "1"), day(today - 20, "2"))

        val points = points(StakingChartWindow.YEAR, days = days)

        assertEquals(listOf("2", "5"), points.map { it.coins.toPlainString() })
    }

    @Test
    fun stakingChartPoints_yearWindow_dropsMonthsOlderThanTwelve() {
        val days = listOf(day(today - 400, "9"), day(today - 1, "1"))

        assertEquals(1, points(StakingChartWindow.YEAR, days = days).size)
    }

    @Test
    fun stakingChartPoints_missingDayRate_fiatIsNullNotZero() {
        val days = listOf(day(today - 2, "1"), day(today - 1, "1"))

        val points = points(StakingChartWindow.WEEK, days = days, rates = mapOf(today - 1 to BigDecimal("0.5")))

        assertNull(points.first().fiat)
        assertEquals(0, BigDecimal("0.5").compareTo(points.last().fiat))
    }

    @Test
    fun stakingChartPoints_dayWithoutRate_usesLastKnownEarlierRate() {
        val rates = mapOf(today - 3 to BigDecimal("2"), today to BigDecimal("9"))

        val point = points(StakingChartWindow.WEEK, days = listOf(day(today - 1, "10")), rates = rates).single()

        assertEquals(0, BigDecimal("20").compareTo(point.fiat))
    }

    @Test
    fun stakingChartPoints_lastRateOlderThanWeek_fiatIsNull() {
        val rates = mapOf(today - 9 to BigDecimal("2"))

        assertNull(points(StakingChartWindow.WEEK, days = listOf(day(today - 1, "10")), rates = rates).single().fiat)
    }

    @Test
    fun stakingChartPoints_missingUsdToBase_fiatIsNull() {
        val days = listOf(day(today - 1, "1"))

        assertNull(points(StakingChartWindow.WEEK, days = days, usdToBase = null).single().fiat)
    }

    @Test
    fun stakingChartPoints_yearMonthWithOneUnrateDay_fiatIsNull() {
        val days = listOf(day(today - 1, "1"), day(today - 2, "1"))

        val points = points(StakingChartWindow.YEAR, days = days, rates = mapOf(today - 1 to BigDecimal.ONE))

        assertNull(points.single().fiat)
    }

    @Test
    fun stakingChartPoints_fiatUsesDayRateTimesCurrencyRate() {
        val days = listOf(day(today - 1, "10"))

        val rates = mapOf(today - 1 to BigDecimal("0.2"))

        val point = points(StakingChartWindow.WEEK, days = days, rates = rates, usdToBase = BigDecimal("90")).single()

        assertEquals(0, BigDecimal("180").compareTo(point.fiat))
    }

    @Test
    fun stakingChartPoints_noData_isEmpty() {
        StakingChartWindow.entries.forEach { assertTrue(points(it).isEmpty()) }
    }

    private fun points(
        window: StakingChartWindow,
        history: List<Stake> = emptyList(),
        days: List<PricePoint> = emptyList(),
        rates: Map<Long, BigDecimal> = (today - 500..today).associateWith { BigDecimal.ONE },
        usdToBase: BigDecimal? = BigDecimal.ONE,
    ) = stakingChartPoints(window, now, history, days, rates, usdToBase)

    private fun day(epochDay: Long, value: String) = PricePoint(
        value = BigDecimal(value),
        balance = BigDecimal.ZERO,
        from = epochDay * DAY,
        to = (epochDay + 1) * DAY,
        price = emptyMap(),
        balancePrice = emptyMap(),
    )

    private fun income(id: Long, createdAt: Long, amount: String) = stake(id, PayoutType.INCOME, createdAt, amount)

    private fun payout(id: Long, createdAt: Long) = stake(id, PayoutType.WITHDRAWAL, createdAt, "7")

    private fun stake(id: Long, type: PayoutType, createdAt: Long, amount: String) = Stake(
        id, type, BigDecimal.TEN, BigDecimal(amount), createdAt, emptyMap(), emptyMap(), null,
    )
}
