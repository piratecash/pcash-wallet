package cash.p.terminal.featureStacking.ui.stackingCoinScreen

import kotlin.test.Test
import kotlin.test.assertEquals

class StakingChartSelectionTest {

    @Test
    fun chartIndexAt_touchInsideThePlot_picksNearestPoint() {
        // 5 points between x = 4 and x = 996 are 248 apart: 4, 252, 500, 748, 996
        assertEquals(2, chartIndexAt(x = 520f, width = 1000f, scale = 1f, count = 5))
        assertEquals(3, chartIndexAt(x = 640f, width = 1000f, scale = 1f, count = 5))
    }

    @Test
    fun chartIndexAt_touchBeyondTheEdges_clampsToFirstAndLast() {
        assertEquals(0, chartIndexAt(x = -50f, width = 1000f, scale = 1f, count = 5))
        assertEquals(4, chartIndexAt(x = 2000f, width = 1000f, scale = 1f, count = 5))
    }

    @Test
    fun chartIndexAt_singlePoint_isAlwaysZero() {
        assertEquals(0, chartIndexAt(x = 700f, width = 1000f, scale = 2f, count = 1))
    }

    @Test
    fun chartTickIndices_dayWindow_spreadsFiveLabelsToTheLastPoint() {
        assertEquals(listOf(0, 6, 12, 18, 24), chartTickIndices(StakingChartWindow.DAY, count = 25))
    }

    @Test
    fun chartTickIndices_otherWindow_spreadsFourLabels() {
        assertEquals(listOf(0, 10, 20, 30), chartTickIndices(StakingChartWindow.MONTH, count = 31))
    }

    @Test
    fun chartTickIndices_twoPoints_dropsRepeatedLabels() {
        assertEquals(listOf(0, 1), chartTickIndices(StakingChartWindow.WEEK, count = 2))
        assertEquals(listOf(0), chartTickIndices(StakingChartWindow.YEAR, count = 1))
    }
}
