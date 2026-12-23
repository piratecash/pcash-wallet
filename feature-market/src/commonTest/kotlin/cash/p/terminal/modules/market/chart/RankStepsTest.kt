package cash.p.terminal.modules.market.chart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RankStepsTest {

    private fun p(time: Long, value: Double) = SeriesPoint(time, value)

    private val range = TimeRange(100, 200)

    @Test
    fun rankSteps_emptyJournal_flatLineAtCurrentRank() {
        val steps = rankSteps(emptyList(), currentRank = 7.0, range = range)

        assertEquals(listOf(p(100, 7.0), p(200, 7.0)), steps)
    }

    @Test
    fun rankSteps_emptyJournalAndNoCurrentRank_noLine() {
        assertTrue(rankSteps(emptyList(), currentRank = null, range = range).isEmpty())
    }

    @Test
    fun rankSteps_entriesInsideRange_holdLastRankUntilRangeEnd() {
        val steps = rankSteps(listOf(p(120, 5.0), p(150, 4.0)), currentRank = 4.0, range = range)

        assertEquals(listOf(p(120, 5.0), p(150, 4.0), p(200, 4.0)), steps)
    }

    @Test
    fun rankSteps_earlierEntryInLongerJournal_givesLeftEdgeValue() {
        val steps = rankSteps(listOf(p(10, 9.0), p(150, 4.0)), currentRank = 4.0, range = range)

        assertEquals(listOf(p(100, 9.0), p(150, 4.0), p(200, 4.0)), steps)
    }

    @Test
    fun rankSteps_onlyEarlierEntry_flatLineAtThatRank() {
        val steps = rankSteps(listOf(p(10, 9.0)), currentRank = 9.0, range = range)

        assertEquals(listOf(p(100, 9.0), p(200, 9.0)), steps)
    }

    @Test
    fun rankSteps_noValueBeforeFirstEntry_lineStartsAtFirstEntry() {
        val steps = rankSteps(listOf(p(130, 6.0)), currentRank = 6.0, range = range)

        assertEquals(listOf(p(130, 6.0), p(200, 6.0)), steps)
    }

    @Test
    fun rankSteps_entryExactlyAtRangeStart_isTheLeftEdge() {
        val steps = rankSteps(listOf(p(100, 3.0), p(160, 2.0)), currentRank = 2.0, range = range)

        assertEquals(listOf(p(100, 3.0), p(160, 2.0), p(200, 2.0)), steps)
    }

    @Test
    fun rankSteps_entryAtRangeEnd_notDuplicated() {
        val steps = rankSteps(listOf(p(100, 3.0), p(200, 2.0)), currentRank = 2.0, range = range)

        assertEquals(listOf(p(100, 3.0), p(200, 2.0)), steps)
    }
}
