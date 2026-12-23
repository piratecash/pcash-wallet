package cash.p.terminal.modules.market.chart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartCaptionsTest {

    private val labels = ChartLabels("Max", "Min", "Best", "Worst", "Unchanged")

    private fun line(
        vararg values: Int,
        isRank: Boolean = false,
        name: String = "BTC",
        showExtremes: Boolean = true,
        atBottom: Boolean = false,
    ): CaptionLine {
        val points = values.mapIndexed { index, value -> SeriesPoint(index.toLong(), value.toDouble()) }
        val range = TimeRange(0, values.size - 1L)
        val plotted = checkNotNull(plotSeriesIn(range, listOf(ChartSeries(points, isRank)), false).single())
        return CaptionLine(
            name, showName = false, atBottom, showExtremes, plotted,
            highest = "${values.max()}", lowest = "${values.min()}", current = "${values.last()}",
        )
    }

    private fun captions(vararg lines: CaptionLine, showCurrent: Boolean = true) =
        chartCaptions(lines.toList(), labels, showCurrent).associate { it.slot to it.text }

    @Test
    fun chartCaptions_singleRank_namesTheSmallestValueBest() {
        val captions = captions(line(5, 2, 4, isRank = true))

        assertEquals("Best 2", captions[CaptionSlot.TopStart])
        assertEquals("Worst 5", captions[CaptionSlot.BottomStart])
        assertEquals("4", captions[CaptionSlot.TopEnd])
    }

    @Test
    fun chartCaptions_unchangedRank_saysSoAndKeepsTheValueEvenWhenItIsSwitchedOff() {
        val captions = captions(line(2, 2, isRank = true), showCurrent = false)

        assertEquals(mapOf(CaptionSlot.TopStart to "Unchanged", CaptionSlot.TopEnd to "2"), captions)
    }

    @Test
    fun chartCaptions_extremesSwitchedOff_leavesOnlyTheCurrentValue() {
        assertEquals(mapOf(CaptionSlot.TopEnd to "3"), captions(line(1, 3, showExtremes = false)))
    }

    @Test
    fun chartCaptions_priceAndRatio_ratioIsAtTheBottom() {
        val captions = captions(line(1, 3), line(4, 5, name = "BTC/ETH", atBottom = true))

        assertEquals(mapOf(CaptionSlot.TopStart to "BTC 3", CaptionSlot.BottomStart to "BTC/ETH 5"), captions)
    }

    @Test
    fun chartCaptions_severalLinesWithoutCurrentValue_hasNoText() {
        assertTrue(captions(line(1, 3), line(4, 5), showCurrent = false).isEmpty())
    }
}
