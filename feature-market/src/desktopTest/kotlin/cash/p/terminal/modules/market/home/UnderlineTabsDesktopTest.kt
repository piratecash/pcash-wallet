package cash.p.terminal.modules.market.home

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class UnderlineTabsDesktopTest {

    private var selected by mutableIntStateOf(0)
    private var underlineColor = Color.Unspecified

    private fun ComposeUiTest.showTabs() = setContent {
        ComposeAppTheme {
            underlineColor = ComposeAppTheme.colors.brandDefault
            UnderlineTabs(listOf("All coins", "Watchlist", "In wallet"), selected, { selected = it })
        }
    }

    @Test
    fun underlineTabs_otherTabSelected_slidesTheUnderlineThere() = runComposeUiTest {
        showTabs()
        val start = underlineSpan()

        mainClock.autoAdvance = false
        // Not a click: its press and hover overlays would tint the underline.
        runOnIdle { selected = 2 }
        mainClock.advanceTimeBy(150) // about half of the motion
        val halfway = underlineSpan()
        mainClock.autoAdvance = true
        waitForIdle()
        val end = underlineSpan()

        assertTrue(halfway.first in start.first + 1 until end.first, "halfway $halfway, from $start to $end")
        assertEquals(end, underlineSpan())
    }

    /** Leftmost and rightmost pixel columns of the underline. */
    private fun ComposeUiTest.underlineSpan(): Pair<Int, Int> {
        val pixels = onNodeWithTag("tabs").captureToImage().toPixelMap()
        val columns = (0 until pixels.width).filter { x ->
            (0 until pixels.height).any { y -> pixels[x, y].isCloseTo(underlineColor) }
        }
        assertTrue(columns.isNotEmpty(), "underline not drawn")
        return columns.first() to columns.last()
    }

    private fun Color.isCloseTo(other: Color) =
        abs(red - other.red) < 0.02f && abs(green - other.green) < 0.02f && abs(blue - other.blue) < 0.02f
}
