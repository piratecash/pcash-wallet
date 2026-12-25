package cash.p.terminal.ui_compose.components

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlin.test.Test
import kotlin.test.assertEquals

class UnderRowPositionProviderTest {

    private val menu = IntSize(width = 180, height = 296)

    private fun position(
        rowTop: Int,
        windowHeight: Int = 760,
        layoutDirection: LayoutDirection = LayoutDirection.Ltr,
    ) = UnderRowPositionProvider(gap = 4).calculatePosition(
        anchorBounds = IntRect(left = 16, top = rowTop, right = 377, bottom = rowTop + 44),
        windowSize = IntSize(393, windowHeight),
        layoutDirection = layoutDirection,
        popupContentSize = menu,
    )

    @Test
    fun calculatePosition_menuEndsNearWindowBottom_staysUnderTheRow() =
        assertEquals(IntOffset(197, 408), position(rowTop = 360))

    @Test
    fun calculatePosition_noRoomBelow_opensAboveTheRow() =
        assertEquals(IntOffset(197, 300), position(rowTop = 600))

    @Test
    fun calculatePosition_noRoomOnEitherSide_staysInsideTheWindow() =
        assertEquals(IntOffset(197, 104), position(rowTop = 200, windowHeight = 400))

    @Test
    fun calculatePosition_rtl_alignsWithTheLeftEdge() =
        assertEquals(IntOffset(16, 148), position(rowTop = 100, layoutDirection = LayoutDirection.Rtl))
}
