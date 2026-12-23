package cash.p.terminal.modules.market.home

import cash.p.terminal.modules.market.SortingField
import cash.p.terminal.network.data.entity.ChartPeriod
import org.junit.Assert.assertEquals
import org.junit.Test

class MarketOrderingTest {

    private fun entries() = listOf(
        MarketEntry.of(marketCoin("low", price = "1", changes = mapOf(ChartPeriod.DAY to "-3"))),
        MarketEntry.of(marketCoin("none", price = null)),
        MarketEntry.of(marketCoin("high", price = "9", changes = mapOf(ChartPeriod.DAY to "4"))),
        MarketEntry("unknown", "UNK", "Unknown", null, null, null, true),
    )

    private fun ids(sorting: SortingField) =
        entries().sortedBy(sorting, ChartPeriod.DAY, "usd").map { it.id }

    @Test
    fun sortedBy_priceInBothDirections_putsGapsLast() {
        assertEquals(listOf("high", "low"), ids(SortingField.HighestPrice).take(2))
        assertEquals(listOf("low", "high"), ids(SortingField.LowestPrice).take(2))
        assertEquals(setOf("none", "unknown"), ids(SortingField.HighestPrice).drop(2).toSet())
        assertEquals(setOf("none", "unknown"), ids(SortingField.LowestPrice).drop(2).toSet())
    }

    @Test
    fun sortedBy_changeOfThePeriod_putsGapsLastInBothDirections() {
        assertEquals(listOf("high", "low"), ids(SortingField.TopGainers).take(2))
        assertEquals(listOf("low", "high"), ids(SortingField.TopLosers).take(2))
    }

    @Test
    fun sortedBy_volume_zeroIsAValueAndOnlyAGapGoesLast() {
        val entries = listOf(
            marketCoin("none"), marketCoin("hundred", volume = "100"), marketCoin("zero", volume = "0"),
        ).map(MarketEntry::of)

        fun ids(sorting: SortingField) = entries.sortedBy(sorting, ChartPeriod.DAY, "usd").map { it.id }

        assertEquals(listOf("zero", "hundred", "none"), ids(SortingField.LowestVolume))
        assertEquals(listOf("hundred", "zero", "none"), ids(SortingField.HighestVolume))
    }

    @Test
    fun matching_tickerOrNameIgnoringCase() {
        assertEquals(listOf("high"), entries().matching("HIG").map { it.id })
        assertEquals(listOf("unknown"), entries().matching(" unk ").map { it.id })
        assertEquals(4, entries().matching("").size)
    }
}
