package cash.p.terminal.modules.market.chart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartPlotTest {

    private val full = TimeRange(0, 100)
    private val viewport = ChartViewport(full, width = 100f, height = 100f)

    private fun series(vararg points: Pair<Int, Int>, isRank: Boolean = false) =
        ChartSeries(points.map { (time, value) -> SeriesPoint(time.toLong(), value.toDouble()) }, isRank)

    private fun rank(vararg points: Pair<Int, Int>) = series(*points, isRank = true)

    private fun plot(vararg lines: ChartSeries, range: TimeRange = full, shared: Boolean = false) =
        plotSeriesIn(range, lines.toList(), shared)

    private fun PlottedSeries.height(value: Int) = scale.yOf(value.toDouble(), 100f)

    @Test
    fun plotSeriesIn_narrowRange_scalesByVisiblePointsOnly() {
        val line = plot(series(0 to 1, 50 to 5, 60 to 7, 100 to 99), range = TimeRange(40, 70)).single()

        assertEquals(5.0, line?.lowest)
        assertEquals(7.0, line?.highest)
        assertEquals(7.0, line?.current)
        assertEquals(1f, line?.position)
    }

    @Test
    fun plotSeriesIn_rankChangedBeforeTheRange_holdsItsValueFromTheStart() {
        val line = plot(rank(0 to 9, 60 to 7), range = TimeRange(40, 70)).single()

        assertEquals(listOf(40L, 60L, 70L), line?.points?.map { it.time })
        assertEquals(9.0, line?.points?.first()?.value)
    }

    @Test
    fun plotSeriesIn_rank_drawsTheSmallerValueHigher() {
        val line = checkNotNull(plot(rank(0 to 3, 50 to 1)).single())

        assertEquals(0f, line.height(1))
        assertEquals(100f, line.height(3))
    }

    @Test
    fun plotSeriesIn_twoUnchangedRanks_doNotCover() {
        val (first, second) = plot(rank(0 to 1), rank(0 to 2)).map { checkNotNull(it) }

        assertEquals(28f, first.height(1), 0.01f)
        assertEquals(72f, second.height(2), 0.01f)
    }

    @Test
    fun plotSeriesIn_sharedScale_putsEqualRanksAtTheSameHeight() {
        val lines = arrayOf(rank(0 to 1, 50 to 5), rank(0 to 5, 50 to 9))
        val shared = plot(*lines, shared = true).map { checkNotNull(it) }
        val own = plot(*lines).map { checkNotNull(it) }

        assertEquals(shared[0].height(5), shared[1].height(5))
        assertNotEquals(own[0].height(5), own[1].height(5))
    }

    @Test
    fun plotSeriesIn_seriesWithoutPointsInRange_isNullAndKeepsTheOrder() {
        val lines = plot(series(0 to 1), series(50 to 2, 60 to 3), range = TimeRange(40, 70))

        assertNull(lines[0])
        assertEquals(3.0, lines[1]?.current)
    }

    @Test
    fun scrubAt_hybrid_snapsToThePriceAndHoldsTheRank() {
        val scrub = scrubAt(plot(series(0 to 10, 40 to 20, 100 to 30), rank(0 to 7, 41 to 6)), viewport, 45f)

        assertEquals(ScrubPoint(40, listOf(20.0, 7.0)), scrub)
    }

    @Test
    fun scrubAt_secondLineStartsLater_hasNoValueBeforeItsStart() {
        val scrub = scrubAt(plot(series(0 to 10, 100 to 30), series(50 to 1, 100 to 2)), viewport, 5f)

        assertEquals(listOf(10.0, null), scrub?.values)
    }

    @Test
    fun scrubAt_secondLineStartsEarlier_takesItsPointWhereTheFirstHasNone() {
        val lines = plot(series(50 to 10, 100 to 30), series(0 to 1, 100 to 2))

        assertEquals(ScrubPoint(0, listOf(null, 1.0)), scrubAt(lines, viewport, 5f))
    }

    @Test
    fun scrubAt_nothingPlotted_isNull() {
        assertNull(scrubAt(plot(series()), viewport, 5f))
    }

    @Test
    fun minRangeSpan_sparseSeries_alwaysLeavesTwoPoints() {
        for (count in 2..60) {
            val points = (0 until count).map { SeriesPoint(it * 1000L, 1.0) }
            val span = minRangeSpan(ChartSeries(points))
            for (start in listOf(0f, minOf(0.1f, 1f - span), 1f - span)) {
                val range = RangeSelection(start, start + span).toTimeRange(TimeRange(0, (count - 1) * 1000L))
                assertTrue("$count points from $start", points.within(range).size >= 2)
            }
        }
    }

    @Test
    fun minRangeSpan_rankWithFewChanges_isNotWidened() {
        val spans = listOf(rank(0 to 5), rank(0 to 5, 50 to 6), series(*Array(60) { it to 1 })).map(::minRangeSpan)

        assertEquals(List(3) { 1f / 12 }, spans)
    }

    @Test
    fun handleNear_touchOutsideTheSelection_takesTheEdgeOnThatSide() {
        val selection = RangeSelection(0.4f, 0.6f)

        assertEquals(RangeHandle.Start, selection.handleNear(0.1f))
        assertEquals(RangeHandle.Start, selection.handleNear(0.45f))
        assertEquals(RangeHandle.End, selection.handleNear(0.55f))
        assertEquals(RangeHandle.End, selection.handleNear(0.9f))
    }

    @Test
    fun evenTimes_includesBothEnds() {
        assertEquals(listOf(10L, 15L, 20L), evenTimes(TimeRange(10, 20), count = 3))
    }
}
