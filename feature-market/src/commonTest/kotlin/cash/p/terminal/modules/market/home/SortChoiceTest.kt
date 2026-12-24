package cash.p.terminal.modules.market.home

import cash.p.terminal.modules.market.SortingField
import org.junit.Assert.assertEquals
import org.junit.Test

class SortChoiceTest {

    @Test
    fun toChoice_everySortingField_roundTrips() {
        SortingField.entries.forEach { assertEquals(it, it.toChoice().toSortingField()) }
    }
}
