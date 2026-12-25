package cash.p.terminal.modules.market.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MetricsDraftTest {

    @Test
    fun add_existingMetric_doesNotDuplicate() {
        val draft = MetricsDraft().add(MarketMetric.MarketCap)

        assertEquals(MetricsPreset.Classic.metrics, draft.metrics)
    }

    @Test
    fun add_newMetric_switchesToCustomWithTheCurrentListPlusIt() {
        val draft = MetricsDraft().add(MarketMetric.Volume30d)

        assertEquals(MetricsPreset.Custom, draft.preset)
        assertEquals(MetricsPreset.Classic.metrics + MarketMetric.Volume30d, draft.metrics)
        assertFalse(MarketMetric.Volume30d in draft.available)
    }

    @Test
    fun remove_lastMetric_isRefused() {
        val draft = MetricsDraft(preset = MetricsPreset.Simple)

        assertEquals(draft, draft.remove(MarketMetric.PriceWithChange))
        assertFalse(draft.canRemove)
    }

    @Test
    fun remove_metric_makesItAvailableAgain() {
        val draft = MetricsDraft().remove(MarketMetric.PriceBtc)

        assertTrue(MarketMetric.PriceBtc in draft.available)
        assertEquals(3, draft.metrics.size)
    }

    @Test
    fun moveUp_firstMetric_staysAndMovesOthers() {
        val draft = MetricsDraft()

        assertFalse(draft.canMoveUp(MarketMetric.PriceWithChange))
        assertEquals(draft, draft.moveUp(MarketMetric.PriceWithChange))
        assertEquals(
            listOf(MarketMetric.Volume24h, MarketMetric.PriceWithChange, MarketMetric.MarketCap, MarketMetric.PriceBtc),
            draft.moveUp(MarketMetric.Volume24h).metrics,
        )
    }

    @Test
    fun moveDown_lastMetric_staysAndMovesOthers() {
        val draft = MetricsDraft()

        assertFalse(draft.canMoveDown(MarketMetric.PriceBtc))
        assertEquals(draft, draft.moveDown(MarketMetric.PriceBtc))
        assertEquals(MarketMetric.PriceBtc, draft.moveDown(MarketMetric.MarketCap).metrics[2])
    }

    @Test
    fun reset_returnsClassicSetAndTenPerPage() {
        val draft = MetricsDraft(pageSize = 100).add(MarketMetric.Change7d).reset()

        assertEquals(MetricsDraft(10, MetricsPreset.Classic, emptyList()), draft)
    }

    @Test
    fun withPageSize_unknownSize_isIgnored() {
        assertEquals(25, MetricsDraft().withPageSize(25).pageSize)
        assertEquals(10, MetricsDraft().withPageSize(7).pageSize)
    }

    @Test
    fun selectPreset_customWithoutSavedList_startsFromTheCurrentMetrics() {
        val draft = MetricsDraft(preset = MetricsPreset.Trader).selectPreset(MetricsPreset.Custom)

        assertEquals(MetricsPreset.Trader.metrics, draft.metrics)
    }

    @Test
    fun presets_matchTheQaMatrix() {
        assertEquals(
            listOf(
                MarketMetric.Change1h, MarketMetric.Change24h, MarketMetric.Change7d,
                MarketMetric.Change30d, MarketMetric.Volume24h,
            ),
            MetricsPreset.PriceChange.metrics,
        )
        assertEquals(
            listOf(MarketMetric.PriceBtc, MarketMetric.Change24h, MarketMetric.Volume24h), MetricsPreset.Trader.metrics
        )
        assertEquals(listOf(MarketMetric.PriceWithChange), MetricsPreset.Simple.metrics)
    }
}
