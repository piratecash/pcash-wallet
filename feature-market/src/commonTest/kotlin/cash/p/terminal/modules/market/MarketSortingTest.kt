package cash.p.terminal.modules.market

import cash.p.terminal.modules.market.home.MarketEntry
import cash.p.terminal.modules.market.home.marketCoin
import cash.p.terminal.modules.market.home.sortedBy
import cash.p.terminal.network.data.entity.ChartPeriod
import org.junit.Assert.assertEquals
import org.junit.Test

class MarketSortingTest {

    private val items = listOf(
        marketCoin("gap", price = null),
        marketCoin("cheap", price = "1", volume = "5", cap = "5"),
        marketCoin("dear", price = "9", volume = "9", cap = "9"),
    ).map(MarketEntry::of)

    private fun sortedIds(field: SortingField) = items.sortedBy(field, ChartPeriod.DAY, "usd").map { it.id }

    @Test
    fun sort_priceBothDirections_missingPriceGoesLast() {
        assertEquals(listOf("dear", "cheap", "gap"), sortedIds(SortingField.HighestPrice))
        assertEquals(listOf("cheap", "dear", "gap"), sortedIds(SortingField.LowestPrice))
    }

    @Test
    fun sort_volumeAndCapBothDirections_missingValueGoesLast() {
        assertEquals(listOf("dear", "cheap", "gap"), sortedIds(SortingField.HighestVolume))
        assertEquals(listOf("cheap", "dear", "gap"), sortedIds(SortingField.LowestVolume))
        assertEquals(listOf("dear", "cheap", "gap"), sortedIds(SortingField.HighestCap))
        assertEquals(listOf("cheap", "dear", "gap"), sortedIds(SortingField.LowestCap))
    }
}
