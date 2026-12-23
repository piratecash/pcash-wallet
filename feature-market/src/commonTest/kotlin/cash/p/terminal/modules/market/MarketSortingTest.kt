package cash.p.terminal.modules.market

import io.horizontalsystems.core.entities.Currency
import io.horizontalsystems.core.entities.CurrencyValue
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigDecimal

class MarketSortingTest {

    private val usd = Currency("USD", "$", 2)

    private fun item(id: String, price: Int, volume: Int = 1, cap: Int = 1) = id to MarketItem(
        fullCoin = mockk(),
        volume = CurrencyValue(usd, BigDecimal(volume)),
        rate = CurrencyValue(usd, BigDecimal(price)),
        diff = null,
        marketCap = CurrencyValue(usd, BigDecimal(cap)),
    )

    private fun List<Pair<String, MarketItem>>.sortedIds(field: SortingField): List<String> {
        val byItem = associate { (id, item) -> item to id }
        return map { it.second }.sort(field).map { byItem.getValue(it) }
    }

    private val items = listOf(
        item("gap", price = 0, volume = 0, cap = 0),
        item("cheap", price = 1, volume = 5, cap = 5),
        item("dear", price = 9, volume = 9, cap = 9),
    )

    @Test
    fun sort_priceBothDirections_missingPriceGoesLast() {
        assertEquals(listOf("dear", "cheap", "gap"), items.sortedIds(SortingField.HighestPrice))
        assertEquals(listOf("cheap", "dear", "gap"), items.sortedIds(SortingField.LowestPrice))
    }

    @Test
    fun sort_volumeAndCapBothDirections_zeroGoesLast() {
        assertEquals(listOf("dear", "cheap", "gap"), items.sortedIds(SortingField.HighestVolume))
        assertEquals(listOf("cheap", "dear", "gap"), items.sortedIds(SortingField.LowestVolume))
        assertEquals(listOf("dear", "cheap", "gap"), items.sortedIds(SortingField.HighestCap))
        assertEquals(listOf("cheap", "dear", "gap"), items.sortedIds(SortingField.LowestCap))
    }
}
