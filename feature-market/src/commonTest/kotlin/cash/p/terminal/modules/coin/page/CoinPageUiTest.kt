package cash.p.terminal.modules.coin.page

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class CoinPageUiTest {

    @Test
    fun goBack_expandedChart_collapsesItAndLeavesOnlyTheNextTime() {
        val ui = CoinPageUi().apply { isExpanded = true }
        var leaves = 0

        ui.goBack { leaves++ }
        assertFalse(ui.isExpanded)
        assertEquals(0, leaves)

        ui.goBack { leaves++ }
        assertEquals(1, leaves)
    }
}
