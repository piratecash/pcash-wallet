package cash.p.terminal.ui_compose.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class HsSettingCellDesktopTest {

    private var rowClicks = 0
    private var infoClicks = 0

    @Test
    fun hsSettingCell_infoIconClicked_callsInfoClickOnly() = runComposeUiTest {
        setContent { Cell(withInfo = true) }

        onNodeWithContentDescription(INFO).performClick()

        assertEquals(1, infoClicks)
        assertEquals(0, rowClicks)
    }

    @Test
    fun hsSettingCell_rowClicked_callsRowClickOnly() = runComposeUiTest {
        setContent { Cell(withInfo = true) }

        onNodeWithText(TITLE).performClick()

        assertEquals(1, rowClicks)
        assertEquals(0, infoClicks)
    }

    @Test
    fun hsSettingCell_noInfoClick_rendersNoInfoIcon() = runComposeUiTest {
        setContent { Cell(withInfo = false) }

        onNodeWithText(TITLE).assertExists()
        onNodeWithContentDescription(INFO).assertDoesNotExist()
    }

    @Test
    fun enableableSettingCell_longTexts_keepsTrailingFullSize() = runComposeUiTest {
        setContent {
            ComposeAppTheme {
                Box(Modifier.width(300.dp)) {
                    EnableableSettingCell(
                        title = "Long title ".repeat(20),
                        iconPainter = null,
                        iconTint = null,
                        value = null,
                        onClick = null,
                        enabled = true,
                        subtitle = "Long subtitle ".repeat(20),
                        trailing = { Box(Modifier.size(20.dp).testTag(TRAILING)) },
                    )
                }
            }
        }

        onNodeWithTag(TRAILING).assertIsDisplayed().assertWidthIsEqualTo(20.dp)
    }

    @Composable
    private fun Cell(withInfo: Boolean) {
        ComposeAppTheme {
            HsSettingCell(
                title = TITLE,
                arrowPainter = null,
                onClick = { rowClicks++ },
                onInfoClick = if (withInfo) ({ infoClicks++ }) else null,
            )
        }
    }

    private companion object {
        const val TITLE = "Address search"
        const val INFO = "Info"
        const val TRAILING = "trailing"
    }
}
