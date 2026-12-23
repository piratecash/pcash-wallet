package cash.p.terminal.featureStacking.ui

import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import cash.p.terminal.featureStacking.ui.stackingCoinScreen.SWITCH_HIGHLIGHT_TAG
import cash.p.terminal.featureStacking.ui.stackingCoinScreen.SlidingSwitch
import cash.p.terminal.featureStacking.ui.stackingCoinScreen.SlidingSwitchStyle
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.junit.Test
import kotlin.math.abs
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class SlidingSwitchDesktopTest {

    @Test
    fun select_leftToRight_highlightSlidesOntoOption() = assertSlidesOntoLastOption(LayoutDirection.Ltr)

    @Test
    fun select_rightToLeft_highlightSlidesOntoOption() = assertSlidesOntoLastOption(LayoutDirection.Rtl)

    private fun assertSlidesOntoLastOption(direction: LayoutDirection) = runComposeUiTest {
        var selected by mutableIntStateOf(0)
        setContent {
            ComposeAppTheme {
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    SlidingSwitch(
                        titles = listOf("A", "B", "C", "D"),
                        selectedIndex = selected,
                        groupLabel = "group",
                        style = SlidingSwitchStyle(
                            shape = RoundedCornerShape(8.dp),
                            highlight = ComposeAppTheme.colors.surfaceElevated,
                            selectedText = ComposeAppTheme.colors.textPrimary,
                            gap = 10.dp,
                        ),
                        onSelect = { selected = it },
                        modifier = Modifier.width(330.dp),
                    )
                }
            }
        }
        fun highlightLeft() = onNodeWithTag(SWITCH_HIGHLIGHT_TAG).getUnclippedBoundsInRoot().left.value
        fun optionLeft(title: String) = onNodeWithText(title).getUnclippedBoundsInRoot().left.value
        assertTrue(abs(highlightLeft() - optionLeft("A")) <= 1f)

        mainClock.autoAdvance = false
        onNodeWithText("D").performClick()
        mainClock.advanceTimeBy(130)
        val halfway = highlightLeft()
        val (from, to) = listOf(optionLeft("A"), optionLeft("D")).sorted()
        assertTrue(halfway > from + 10 && halfway < to - 10, "halfway=$halfway in $from..$to")

        mainClock.advanceTimeBy(1_000)
        assertTrue(abs(highlightLeft() - optionLeft("D")) <= 1f)
    }
}
