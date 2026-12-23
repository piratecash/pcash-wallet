package cash.p.terminal.modules.market.settings

import cash.p.terminal.network.data.entity.ChartPeriod
import org.junit.Assert.assertEquals
import org.junit.Test

class MarketMetricTest {

    private fun metricsOf(period: ChartPeriod) =
        MarketMetric.entries.filter { it.chartPeriod(ChartPeriod.HOUR) == period }.toSet()

    @Test
    fun chartPeriod_fixedMetrics_ignoreTheSelectedPeriod() {
        assertEquals(
            setOf(
                MarketMetric.Change24h, MarketMetric.Volume24h, MarketMetric.High24h, MarketMetric.Low24h,
                MarketMetric.RankChange24h,
            ),
            metricsOf(ChartPeriod.DAY),
        )
        assertEquals(setOf(MarketMetric.Change7d, MarketMetric.Volume7d), metricsOf(ChartPeriod.WEEK))
        assertEquals(
            setOf(MarketMetric.Change30d, MarketMetric.Volume30d, MarketMetric.RankChange30d),
            metricsOf(ChartPeriod.MONTH),
        )
        assertEquals(setOf(MarketMetric.Change1y), metricsOf(ChartPeriod.YEAR))
        assertEquals(setOf(MarketMetric.ChangeAllTime), metricsOf(ChartPeriod.MAX))
    }

    @Test
    fun chartPeriod_otherMetrics_followTheSelectedPeriod() {
        listOf(
            MarketMetric.PriceWithChange, MarketMetric.MarketCap, MarketMetric.PriceBtc, MarketMetric.PriceEth,
        ).forEach { assertEquals(it.name, ChartPeriod.YEAR, it.chartPeriod(ChartPeriod.YEAR)) }
    }
}
