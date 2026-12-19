package cash.p.terminal.featureStacking.ui.stackingCoinScreen

import cash.p.terminal.network.pirate.domain.enity.PayoutStatus
import cash.p.terminal.network.pirate.domain.enity.PayoutType
import cash.p.terminal.network.pirate.domain.enity.PricePoint
import cash.p.terminal.network.pirate.domain.enity.Stake
import cash.p.terminal.network.pirate.domain.enity.StakePayout
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.entities.Currency
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.util.Locale
import java.util.TimeZone

private const val DAY = 86_400_000L
private val VALID_HASH = "0x" + "ab".repeat(32)

class StakingMappersTest {

    private val numberFormatter = mockk<IAppNumberFormatter> {
        every { this@mockk.format(any(), any(), any(), any(), any()) } answers {
            arg<String>(3) + plain(firstArg()) + arg<String>(4)
        }
        every { formatFiatShort(any(), any(), any()) } answers { "$" + plain(firstArg()) }
    }
    private val dates = object : StakingDateFormatter() {
        override val timeZone: TimeZone = TimeZone.getTimeZone("UTC")
        override val locale: Locale = Locale.US
    }
    private val now = 19_800L * DAY + 12 * 3_600_000L

    @Test
    fun historyUi_sentPayoutWithValidHash_hasExplorerLink() {
        val row = rows(payout(PayoutStatus.SENT, VALID_HASH, sentAt = now - 1000)).single()

        assertEquals(StakingPayoutStage.SENT, row.stage)
        assertEquals(VALID_HASH, row.txId)
        assertEquals("https://bscscan.com/tx/$VALID_HASH", row.explorerUrl)
    }

    @Test
    fun historyUi_legacyPayout_hasNoStatusLine() {
        assertNull(rows(payout(PayoutStatus.LEGACY)).single().stage)
    }

    @Test
    fun historyUi_payoutWithoutStatusObject_hasNoStatusLine() {
        assertNull(rows(null).single().stage)
    }

    @Test
    fun historyUi_confirmedWithoutSent_keepsConfirmedTime() {
        val row = rows(payout(PayoutStatus.CONFIRMED, VALID_HASH, confirmedAt = now - 1000)).single()

        assertEquals(StakingPayoutStage.CONFIRMED, row.stage)
        assertNull(row.sentTime)
        assertEquals("11:59:59", row.confirmedTime)
    }

    @Test
    fun historyUi_eventOnAnotherDay_timeCarriesDate() {
        val row = rows(payout(PayoutStatus.SENT, VALID_HASH, sentAt = now + DAY)).single()

        assertTrue(row.sentTime.orEmpty().contains("Mar"))
    }

    @Test
    fun historyUi_payoutAmount_isPrefixedWithPlus() {
        assertEquals("+5", rows(payout(PayoutStatus.QUEUED)).single().amount)
    }

    @Test
    fun historyUi_accrual_carriesParticipatingAmount() {
        val raw = raw(listOf(stake(1, PayoutType.INCOME, null)))

        val row = raw.historyUi(format(hidden = false), dates, now, StakingRowCache()).rows.single()

        assertEquals("100 PIRATE", row.stakedAmount)
        assertNull(row.stage)
    }

    @Test
    fun historyUi_hidden_noStatusAmountsOrDetails() {
        val sent = payout(PayoutStatus.SENT, VALID_HASH, sentAt = now - 1000)
        val raw = raw(listOf(stake(1, PayoutType.WITHDRAWAL, sent)))

        val row = raw.historyUi(format(hidden = true), dates, now, StakingRowCache()).rows.single()

        assertEquals(HIDDEN_VALUE, row.amount)
        assertNull(row.stage)
        assertNull(row.txId)
        assertNull(row.stakedAmount)
        assertFalse(row.expandable)
    }

    @Test
    fun historyUi_unknownType_isDropped() {
        assertTrue(rows(stake(1, PayoutType.UNKNOWN, null)).isEmpty())
    }

    @Test
    fun chartUi_hidden_valuesScaledToShapeOnly() {
        val points = listOf(point(3, "10"), point(2, "30"), point(1, "20"))
        val raw = StakingRaw(
            days = Remote.Ready(points),
            usdRates = Remote.Ready((19_790L..19_800L).associateWith { BigDecimal.ONE }),
            usdToBase = BigDecimal.ONE,
        )

        val shaped = raw.chartUi(format(hidden = true), dates, now).windows.getValue(StakingChartWindow.WEEK).points

        assertEquals(listOf("0.00000000", "1.00000000", "0.50000000"), shaped.map { it.coins.toPlainString() })
    }

    @Test
    fun chartUi_hidden_labelsAreStars() {
        val labels = raw(emptyList()).chartUi(format(hidden = true), dates, now).labels

        assertEquals(HIDDEN_VALUE, labels.coins(BigDecimal("12.5")))
        assertEquals(HIDDEN_VALUE, labels.fiat(BigDecimal("3")))
        assertNull(labels.axisCoins(BigDecimal.ONE))
    }

    @Test
    fun chartUi_ratesStillLoading_windowIsLoading() {
        val raw = StakingRaw(days = Remote.Ready(emptyList()), history = Remote.Ready(StakingHistory()))

        val windows = raw.chartUi(format(false), dates, now).windows

        assertEquals(ChartStatus.LOADING, windows.getValue(StakingChartWindow.WEEK).status)
    }

    @Test
    fun chartUi_daysFailed_onlyDayBasedWindowsFail() {
        val raw = StakingRaw(
            days = Remote.Failed,
            history = Remote.Ready(StakingHistory()),
            usdRates = Remote.Ready(emptyMap()),
        )

        val windows = raw.chartUi(format(false), dates, now).windows

        assertEquals(ChartStatus.READY, windows.getValue(StakingChartWindow.DAY).status)
        assertEquals(ChartStatus.ERROR, windows.getValue(StakingChartWindow.MONTH).status)
    }

    @Test
    fun chartLabels_dayWindow_useLocalTimeWhileDailyBucketsStayUtc() {
        val moscow = object : StakingDateFormatter() {
            override val timeZone: TimeZone = TimeZone.getTimeZone("GMT+3")
            override val locale: Locale = Locale.US
        }

        assertEquals("15:00", moscow.chartTick(StakingChartWindow.DAY, now))
        assertEquals("18 March 2024, 15:00", moscow.chartDateTime(StakingChartWindow.DAY, now))
        assertEquals("18 March 2024, 12:00", moscow.chartDateTime(StakingChartWindow.WEEK, now))
    }

    @Test
    fun historyUi_timeZoneChanged_rowsAreFormattedAgain() {
        var zone = TimeZone.getTimeZone("UTC")
        val local = object : StakingDateFormatter() {
            override val timeZone: TimeZone get() = zone
            override val locale: Locale = Locale.US
        }
        val cache = StakingRowCache()
        val raw = raw(listOf(stake(1, PayoutType.INCOME, null)))
        val before = raw.historyUi(format(false), local, now, cache).rows.single().createdTime

        zone = TimeZone.getTimeZone("GMT+3")

        assertNotEquals(before, raw.historyUi(format(false), local, now, cache).rows.single().createdTime)
    }

    private fun plain(value: BigDecimal) = value.stripTrailingZeros().toPlainString()

    private fun rows(payout: StakePayout?) = rows(stake(1, PayoutType.WITHDRAWAL, payout))

    private fun rows(stake: Stake) =
        raw(listOf(stake)).historyUi(format(false), dates, now, StakingRowCache()).rows

    private fun raw(stakes: List<Stake>) = StakingRaw(history = Remote.Ready(StakingHistory(stakes, reachedEnd = true)))

    private fun format(hidden: Boolean) =
        StakingFormat(numberFormatter, hidden, "PIRATE", 18, Currency("USD", "$", 2), BigDecimal.ONE)

    private fun payout(status: PayoutStatus, txId: String? = null, sentAt: Long? = null, confirmedAt: Long? = null) =
        StakePayout(status, txId, sentAt, confirmedAt)

    private fun stake(id: Long, type: PayoutType, payout: StakePayout?) = Stake(
        id, type, BigDecimal("100"), BigDecimal("5"), now - 3_600_000L, emptyMap(), emptyMap(), payout,
    )

    private fun point(daysAgo: Long, value: String) = PricePoint(
        BigDecimal(value), BigDecimal.ZERO,
        (now / DAY - daysAgo) * DAY, (now / DAY - daysAgo + 1) * DAY,
        emptyMap(), emptyMap(),
    )
}
