package cash.p.terminal.modules.market.home

import org.junit.Assert.assertEquals
import org.junit.Test

class SparklineTest {

    private val rising = listOf(1.0, 2.0)
    private val falling = rising.reversed()

    @Test
    fun isSparklineUp_shownChangeAgainstTheSeries_followsTheShownChange() {
        assertEquals(listOf(false, true), listOf(Trend.Down.isSparklineUp(rising), Trend.Up.isSparklineUp(falling)))
    }

    @Test
    fun isSparklineUp_noShownChange_followsTheSeries() {
        assertEquals(listOf(true, false), listOf(rising, falling).map { Trend.Neutral.isSparklineUp(it) })
    }
}
