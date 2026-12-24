package cash.p.terminal.modules.market.chart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CompareSeriesTest {

    private class Vector(
        val a: List<SeriesPoint>,
        val b: List<SeriesPoint>,
        val course: List<SeriesPoint>,
        val changePercent: Double?,
        val master: List<SeriesPoint>,
        val slave: List<SeriesPoint>,
    )

    // Reference vectors produced by the p.cash CompareChartData algorithm.
    private val vectors = listOf(
        Vector(
            a = listOf(p(0, 100.0), p(2, 120.0), p(4, 132.0)),
            b = listOf(p(0, 10.0), p(1, 11.0), p(4, 12.0)),
            course = listOf(p(0, 10.0), p(1, 10.0), p(2, 10.588235294117647), p(4, 11.0)),
            changePercent = 10.0,
            master = listOf(p(0, 100.0), p(1, 110.0), p(2, 120.0), p(4, 132.0)),
            slave = listOf(p(0, 10.0), p(1, 11.0), p(2, 11.333333333333334), p(4, 12.0)),
        ),
        Vector(
            a = listOf(p(0, 10.0), p(1, 11.0), p(4, 12.0)),
            b = listOf(p(0, 100.0), p(2, 120.0), p(4, 132.0)),
            course = listOf(p(0, 0.1), p(1, 0.1), p(2, 0.09444444444444446), p(4, 0.09090909090909091)),
            changePercent = -9.090909090909093,
            master = listOf(p(0, 10.0), p(1, 11.0), p(2, 11.333333333333334), p(4, 12.0)),
            slave = listOf(p(0, 100.0), p(1, 110.0), p(2, 120.0), p(4, 132.0)),
        ),
        Vector(
            a = listOf(p(0, 100.0), p(2, 120.0), p(4, 132.0)),
            b = listOf(p(1, 10.0), p(3, 12.0)),
            course = listOf(p(1, 11.0), p(2, 10.909090909090908), p(3, 10.5)),
            changePercent = -4.545454545454546,
            master = listOf(p(0, 100.0), p(1, 110.0), p(2, 120.0), p(3, 126.0), p(4, 132.0)),
            slave = listOf(p(1, 10.0), p(2, 11.0), p(3, 12.0)),
        ),
        Vector(
            a = listOf(p(0, 100.0), p(2, 120.0), p(4, 132.0)),
            b = listOf(p(0, 10.0), p(2, 0.0), p(4, 12.0)),
            course = listOf(p(0, 10.0), p(4, 11.0)),
            changePercent = 10.0,
            master = listOf(p(0, 100.0), p(4, 132.0)),
            slave = listOf(p(0, 10.0), p(4, 12.0)),
        ),
        Vector(
            a = listOf(p(0, 100.0), p(2, 120.0), p(4, 132.0)),
            b = listOf(p(0, 10.0)),
            course = emptyList(),
            changePercent = null,
            master = listOf(p(0, 100.0), p(2, 120.0), p(4, 132.0)),
            slave = listOf(p(0, 10.0)),
        ),
        Vector(
            a = listOf(p(0, 100.0), p(2, 120.0), p(4, 132.0)),
            b = listOf(p(0, 10.0), p(2, 11.0), p(2, 11.0), p(4, 12.0)),
            course = listOf(p(0, 10.0), p(2, 10.909090909090908), p(4, 11.0)),
            changePercent = 10.0,
            master = listOf(p(0, 100.0), p(2, 120.0), p(4, 132.0)),
            slave = listOf(p(0, 10.0), p(2, 11.0), p(4, 12.0)),
        ),
        Vector(
            a = listOf(p(0, 100.0), p(2, 120.0), p(4, 132.0)),
            b = listOf(p(6, 10.0), p(7, 12.0)),
            course = emptyList(),
            changePercent = null,
            master = listOf(p(0, 100.0), p(2, 120.0), p(4, 132.0)),
            slave = listOf(p(6, 10.0), p(7, 12.0)),
        ),
    )

    @Test
    fun compareSeries_referenceVectors_matchExpectedSeries() {
        vectors.forEachIndexed { index, vector ->
            val result = compareSeries(vector.a, vector.b)

            assertSeries("$index master", vector.master, result.a)
            assertSeries("$index slave", vector.slave, result.b)
            assertSeries("$index course", vector.course, result.ratio.map { SeriesPoint(it.time, it.ratio) })
            assertEquals("$index hasCommonData", vector.course.isNotEmpty(), result.hasCommonData)
        }
    }

    @Test
    fun changePercent_referenceVectors_matchLastExpectedChange() {
        vectors.forEachIndexed { index, vector ->
            val actual = compareSeries(vector.a, vector.b).changePercent()

            if (vector.changePercent == null) {
                assertNull("$index", actual)
            } else {
                assertEquals("$index", vector.changePercent, actual ?: Double.NaN, TOLERANCE)
            }
        }
    }

    @Test
    fun changePercent_differentHistories_followsRatioNotCardPercents() {
        val vector = vectors[2]

        val change = compareSeries(vector.a, vector.b).changePercent() ?: Double.NaN

        assertEquals(-4.545454545454546, change, TOLERANCE)
    }

    @Test
    fun inverted_referencePair_reciprocalRatioAndSwappedLines() {
        val direct = compareSeries(vectors[0].a, vectors[0].b)

        val inverted = direct.inverted()

        assertEquals(-9.090909090909093, inverted.changePercent() ?: Double.NaN, TOLERANCE)
        assertSeries("ratio", vectors[1].course, inverted.ratio.map { SeriesPoint(it.time, it.ratio) })
        assertSeries("a", direct.b, inverted.a)
        assertEquals(direct.ratio.map { it.priceA }, inverted.ratio.map { it.priceB })
    }

    @Test
    fun compareSeries_midpointOfOtherSeries_marksRatioPointAsInterpolated() {
        val result = compareSeries(vectors[0].a, vectors[0].b)

        assertEquals(listOf(false, true, true, false), result.ratio.map { it.interpolated })
    }

    @Test
    fun compareSeries_noCommonData_hasNoCommonDataAndKeepsSingleLines() {
        val result = compareSeries(vectors[6].a, vectors[6].b)

        assertFalse(result.hasCommonData)
        assertNull(result.changePercent())
        assertEquals(3, result.a.size)
        assertEquals(2, result.b.size)
    }

    @Test
    fun compareSeries_emptyInput_emptyResult() {
        val result = compareSeries(emptyList(), emptyList())

        assertFalse(result.hasCommonData)
        assertTrue(result.a.isEmpty() && result.b.isEmpty())
    }

    @Test
    fun compareSeries_nanAndInfinitePoints_areDropped() {
        val a = listOf(p(0, 100.0), p(1, Double.NaN), p(2, 120.0))
        val b = listOf(p(0, 10.0), p(1, Double.POSITIVE_INFINITY), p(2, 12.0))

        val result = compareSeries(a, b)

        assertEquals(listOf(0L, 2L), result.ratio.map { it.time })
    }

    private fun assertSeries(name: String, expected: List<SeriesPoint>, actual: List<SeriesPoint>) {
        assertEquals("$name size", expected.size, actual.size)
        expected.zip(actual).forEach { (e, a) ->
            assertEquals("$name time", e.time, a.time)
            assertEquals("$name value at ${e.time}", e.value, a.value, TOLERANCE)
        }
    }

    private companion object {
        const val TOLERANCE = 1e-8

        fun p(time: Long, value: Double) = SeriesPoint(time, value)
    }
}
