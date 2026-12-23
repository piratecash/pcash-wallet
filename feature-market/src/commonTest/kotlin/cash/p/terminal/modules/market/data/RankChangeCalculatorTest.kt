package cash.p.terminal.modules.market.data

import cash.p.terminal.network.pirate.domain.market.RankPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RankChangeCalculatorTest {

    private val start = 1_000L

    @Test
    fun calculate_emptyJournal_rankDidNotChange() {
        assertEquals(0, RankChangeCalculator.calculate(emptyList(), start, current = null))
    }

    @Test
    fun calculate_recordBeforeStart_usesItAsOldRank() {
        val journal = listOf(RankPoint(500, 20), RankPoint(900, 15), RankPoint(2_000, 12))

        assertEquals(3, RankChangeCalculator.calculate(journal, start, current = 12))
    }

    @Test
    fun calculate_rankFell_deltaIsNegative() {
        val journal = listOf(RankPoint(900, 5), RankPoint(2_000, 8))

        assertEquals(-3, RankChangeCalculator.calculate(journal, start, current = 8))
    }

    @Test
    fun calculate_allRecordsAfterStart_oldRankIsUnknown() {
        val journal = listOf(RankPoint(1_500, 7), RankPoint(2_000, 6))

        assertNull(RankChangeCalculator.calculate(journal, start, current = 6))
    }

    @Test
    fun calculate_recordAtStartWithoutRank_deltaIsUnknown() {
        val journal = listOf(RankPoint(1_000, null), RankPoint(2_000, 6))

        assertNull(RankChangeCalculator.calculate(journal, start, current = 6))
    }

    @Test
    fun calculate_onlyOldRecords_noChangeSinceThen() {
        assertEquals(0, RankChangeCalculator.calculate(listOf(RankPoint(100, 9)), start, current = 9))
    }
}
