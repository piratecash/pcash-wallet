package cash.p.terminal.modules.market.home

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.runComposeUiTest
import cash.p.terminal.ui_compose.components.LocalInWindow
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import kotlin.test.Test

@OptIn(ExperimentalTestApi::class)
class MarketSheetFrameDesktopTest {

    @Test
    fun marketSheetFrame_inADesktopWindow_hasNoGrabberWhileASheetHasOne() = runComposeUiTest {
        setContent {
            ComposeAppTheme {
                MarketSheetFrame(title = "Sheet", onClose = {}) {}
                CompositionLocalProvider(LocalInWindow provides true) {
                    MarketSheetFrame(title = "Window", onClose = {}) {}
                }
            }
        }

        onAllNodesWithTag("grabber").assertCountEquals(1)
    }
}
