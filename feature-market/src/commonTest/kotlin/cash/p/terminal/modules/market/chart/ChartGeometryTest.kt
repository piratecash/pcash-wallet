package cash.p.terminal.modules.market.chart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartGeometryTest {

    private fun p(time: Long, value: Double) = SeriesPoint(time, value)

    private val viewport = ChartViewport(TimeRange(0, 100), width = 200f, height = 100f)

    @Test
    fun plotSeries_line_maxOnTopMinOnBottom() {
        val points = listOf(p(0, 10.0), p(50, 20.0), p(100, 15.0))

        val plotted = plotSeries(points, ChartShape.Line, viewport, ValueScale(10.0, 20.0))

        assertEquals(listOf(PlotPoint(0f, 100f), PlotPoint(100f, 0f), PlotPoint(200f, 50f)), plotted)
    }

    @Test
    fun plotSeries_invertedScale_smallestValueOnTop() {
        val plotted = plotSeries(listOf(p(0, 1.0), p(100, 5.0)), ChartShape.Line, viewport, ValueScale(1.0, 5.0, true))

        assertEquals(listOf(0f, 100f), plotted.map { it.y })
    }

    @Test
    fun plotSeries_step_holdsPreviousValueUntilNextX() {
        val points = listOf(p(0, 10.0), p(50, 20.0), p(100, 10.0))

        val plotted = plotSeries(points, ChartShape.Step, viewport, ValueScale(10.0, 20.0))

        assertEquals(
            listOf(
                PlotPoint(0f, 100f),
                PlotPoint(100f, 100f), PlotPoint(100f, 0f),
                PlotPoint(200f, 0f), PlotPoint(200f, 100f),
            ),
            plotted,
        )
    }

    @Test
    fun plotSeries_flatSeries_drawnInTheMiddle() {
        val points = listOf(p(0, 5.0), p(100, 5.0))
        val scale = valueScales(listOf(points), shared = false).single()

        val plotted = plotSeries(points, ChartShape.Line, viewport, requireNotNull(scale))

        assertEquals(listOf(50f, 50f), plotted.map { it.y })
    }

    @Test
    fun plotSeries_singlePoint_drawnInTheMiddleOfBothAxes() {
        val points = listOf(p(70, 5.0))
        val range = requireNotNull(timeRangeOf(listOf(points)))
        val scale = requireNotNull(valueScales(listOf(points), shared = false).single())

        val plotted = plotSeries(points, ChartShape.Line, ChartViewport(range, 200f, 100f), scale)

        assertEquals(listOf(PlotPoint(100f, 50f)), plotted)
    }

    @Test
    fun valueScales_ownScales_eachSeriesUsesItsOwnRange() {
        val series = listOf(listOf(p(0, 1.0), p(1, 2.0)), listOf(p(0, 100.0), p(1, 300.0)))

        val scales = valueScales(series, shared = false)

        assertEquals(listOf(ValueScale(1.0, 2.0), ValueScale(100.0, 300.0)), scales)
    }

    @Test
    fun valueScales_shared_allSeriesUseTheWholeRange() {
        val series = listOf(listOf(p(0, 1.0), p(1, 2.0)), listOf(p(0, 100.0), p(1, 300.0)))

        val scales = valueScales(series, shared = true)

        assertEquals(listOf(ValueScale(1.0, 300.0), ValueScale(1.0, 300.0)), scales)
    }

    @Test
    fun valueScales_emptySeries_hasNoScaleAndDoesNotBreakSharedOne() {
        val series = listOf(emptyList(), listOf(p(0, 4.0), p(1, 6.0)))

        assertEquals(listOf(null, ValueScale(4.0, 6.0)), valueScales(series, shared = false))
        assertEquals(ValueScale(4.0, 6.0), valueScales(series, shared = true).first())
    }

    @Test
    fun timeRangeOf_severalSeries_coversAllOfThem() {
        val range = timeRangeOf(listOf(listOf(p(5, 1.0), p(9, 1.0)), listOf(p(2, 1.0)), emptyList()))

        assertEquals(TimeRange(2, 9), range)
        assertNull(timeRangeOf(listOf(emptyList())))
    }

    @Test
    fun extremesOf_series_returnsLowestAndHighest() {
        val extremes = extremesOf(listOf(p(0, 3.0), p(1, 9.0), p(2, 1.0)))

        assertEquals(Extremes(p(2, 1.0), p(1, 9.0)), extremes)
        assertNull(extremesOf(emptyList()))
    }

    @Test
    fun nearestPoint_touchBetweenPoints_returnsCloserOne() {
        val points = listOf(p(0, 1.0), p(40, 2.0), p(100, 3.0))

        assertEquals(p(40, 2.0), nearestPoint(points, viewport, touchX = 90f))
        assertEquals(p(100, 3.0), nearestPoint(points, viewport, touchX = 190f))
    }

    @Test
    fun nearestPoint_touchOutsideChart_clampsToEdgePoints() {
        val points = listOf(p(0, 1.0), p(100, 3.0))

        assertEquals(p(0, 1.0), nearestPoint(points, viewport, touchX = -50f))
        assertEquals(p(100, 3.0), nearestPoint(points, viewport, touchX = 900f))
        assertNull(nearestPoint(emptyList(), viewport, touchX = 10f))
    }

    @Test
    fun rangeSelection_moveHandles_cannotCrossEachOther() {
        val selection = RangeSelection()
            .move(RangeHandle.Start, 0.9f, minSpan = 0.25f)
            .move(RangeHandle.End, 0.2f, minSpan = 0.25f)

        assertEquals(RangeSelection(start = 0.75f, end = 1f), selection)
    }

    @Test
    fun rangeSelection_moveHandlesOutsideChart_clampedToEdges() {
        val selection = RangeSelection(0.5f, 0.75f)
            .move(RangeHandle.Start, -3f, minSpan = 0.25f)
            .move(RangeHandle.End, 7f, minSpan = 0.25f)

        assertEquals(RangeSelection(0f, 1f), selection)
    }

    @Test
    fun rangeSelection_toTimeRange_mapsFractionsOntoFullRange() {
        val range = RangeSelection(0.25f, 0.75f).toTimeRange(TimeRange(1000, 2000))

        assertEquals(TimeRange(1250, 1750), range)
        assertTrue(RangeSelection().isFull)
        assertFalse(RangeSelection(0.1f, 1f).isFull)
    }

    @Test
    fun within_range_keepsOnlyPointsInsideInclusive() {
        val points = listOf(p(1, 1.0), p(5, 2.0), p(9, 3.0))

        assertEquals(listOf(p(5, 2.0), p(9, 3.0)), points.within(TimeRange(5, 9)))
    }
}
