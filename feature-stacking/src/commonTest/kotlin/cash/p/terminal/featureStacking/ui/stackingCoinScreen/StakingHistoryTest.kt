package cash.p.terminal.featureStacking.ui.stackingCoinScreen

import cash.p.terminal.network.pirate.domain.enity.PayoutStatus
import cash.p.terminal.network.pirate.domain.enity.PayoutType
import cash.p.terminal.network.pirate.domain.enity.Stake
import cash.p.terminal.network.pirate.domain.enity.StakePage
import cash.p.terminal.network.pirate.domain.enity.StakePayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class StakingHistoryTest {

    @Test
    fun withPage_nextPage_appendsUnseenRows() {
        val history = StakingHistory(listOf(stake(3), stake(2))).withPage(page(listOf(stake(1)), total = 3))

        assertEquals(listOf(3L, 2L, 1L), history.rows.map { it.id })
        assertTrue(history.reachedEnd)
    }

    @Test
    fun withPage_duplicateIds_arePresentOnce() {
        val history = StakingHistory(listOf(stake(3), stake(2))).withPage(page(listOf(stake(2), stake(1)), total = 10))

        assertEquals(listOf(3L, 2L, 1L), history.rows.map { it.id })
        assertFalse(history.reachedEnd)
    }

    @Test
    fun withPage_knownRowChanged_isReplacedAsWhole() {
        val queued = stake(2, payout = payout(PayoutStatus.QUEUED))
        val sent = stake(2, payout = payout(PayoutStatus.SENT, sentAt = 5, txId = "0xabc"))

        val history = StakingHistory(listOf(queued)).withPage(page(listOf(sent), total = 1))

        assertEquals(sent, history.rows.single())
    }

    @Test
    fun withPage_shortPageWithoutTotal_reachedEnd() {
        assertTrue(StakingHistory().withPage(page(listOf(stake(1)), total = null)).reachedEnd)
    }

    @Test
    fun withPage_fullPageWithoutTotal_notReachedEnd() {
        val full = (1L..HISTORY_PAGE_SIZE).map { stake(it) }

        assertFalse(StakingHistory().withPage(page(full, total = null)).reachedEnd)
    }

    @Test
    fun refreshedWith_newRowOnTop_isPrependedAndOlderPagesKept() {
        val stored = StakingHistory(listOf(stake(3), stake(2), stake(1)), reachedEnd = true)

        val history = stored.refreshedWith(page(listOf(stake(4), stake(3)), total = 4))

        assertEquals(listOf(4L, 3L, 2L, 1L), history.rows.map { it.id })
    }

    @Test
    fun refreshedWith_payoutReturnedToQueue_replacesRow() {
        val sent = stake(2, payout = payout(PayoutStatus.SENT, sentAt = 5, txId = "0xabc"))
        val requeued = stake(2, payout = payout(PayoutStatus.QUEUED))

        val history = StakingHistory(listOf(stake(3), sent)).refreshedWith(page(listOf(stake(3), requeued), total = 2))

        assertEquals(PayoutStatus.QUEUED, history.rows.last().payout?.status)
    }

    @Test
    fun refreshedWith_confirmedWithoutSent_keepsConfirmedRow() {
        val confirmed = stake(2, payout = payout(PayoutStatus.CONFIRMED, confirmedAt = 9))

        val history = StakingHistory(listOf(stake(2, payout = payout(PayoutStatus.QUEUED))))
            .refreshedWith(page(listOf(confirmed), total = 1))

        assertEquals(PayoutStatus.CONFIRMED, history.rows.single().payout?.status)
        assertEquals(null, history.rows.single().payout?.sentAt)
    }

    @Test
    fun refreshedWith_unknownStatusAfterConfirmed_isTakenFromServer() {
        val confirmed = stake(2, payout = payout(PayoutStatus.CONFIRMED, confirmedAt = 9))
        val unknown = stake(2, payout = payout(PayoutStatus.UNKNOWN))

        val history = StakingHistory(listOf(confirmed)).refreshedWith(page(listOf(unknown), total = 1))

        assertEquals(PayoutStatus.UNKNOWN, history.rows.single().payout?.status)
    }

    @Test
    fun refreshedWith_noSharedId_replacesWholeList() {
        val stored = StakingHistory(listOf(stake(2), stake(1)))

        val history = stored.refreshedWith(page(listOf(stake(30), stake(29)), total = 40))

        assertEquals(listOf(30L, 29L), history.rows.map { it.id })
        assertFalse(history.reachedEnd)
    }

    @Test
    fun refreshedWith_emptyStored_takesPage() {
        val history = StakingHistory().refreshedWith(page(listOf(stake(1)), total = 1))

        assertEquals(listOf(1L), history.rows.map { it.id })
        assertTrue(history.reachedEnd)
    }

    private fun page(items: List<Stake>, total: Int?) = StakePage(items, total)

    private fun payout(
        status: PayoutStatus,
        txId: String? = null,
        sentAt: Long? = null,
        confirmedAt: Long? = null,
    ) = StakePayout(status, txId, sentAt, confirmedAt)

    private fun stake(id: Long, payout: StakePayout? = null) = Stake(
        id = id,
        type = if (payout == null) PayoutType.INCOME else PayoutType.WITHDRAWAL,
        balance = BigDecimal.TEN,
        amount = BigDecimal.ONE,
        createdAt = id * 1000,
        balancePrice = emptyMap(),
        amountPrice = emptyMap(),
        payout = payout,
    )
}
