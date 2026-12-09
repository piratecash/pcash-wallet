package cash.p.terminal.modules.balance.token

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runSkikoComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import cash.p.terminal.modules.balance.token.creationblock.CreationBlockScreen
import cash.p.terminal.modules.balance.token.creationblock.CreationBlockUiState
import cash.p.terminal.ui_compose.components.LocalInWindow
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import io.horizontalsystems.core.entities.BlockchainType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class CreationBlockWindowDesktopTest {

    private fun windowHeightIn(host: Dp): Dp {
        var height = 0.dp
        runSkikoComposeUiTest(size = Size(500f, 1300f)) {
            setContent {
                ComposeAppTheme {
                    CompositionLocalProvider(LocalInWindow provides true) {
                        Box(Modifier.width(400.dp).height(host)) {
                            Column(Modifier.testTag("window")) {
                                CreationBlockScreen(
                                    uiState = CreationBlockUiState(blockchainType = BlockchainType.Zcash),
                                    onHeightChange = {},
                                    onDatePick = {},
                                    onRescanClick = {},
                                    onClose = {},
                                    onRescanStart = {},
                                )
                            }
                        }
                    }
                }
            }
            height = onNodeWithTag("window").getBoundsInRoot().height
        }
        return height
    }

    @Test
    fun creationBlockWindow_hostHeightChanges_windowHeightFollowsContentOnly() {
        val inShortHost = windowHeightIn(800.dp)
        val inTallHost = windowHeightIn(1200.dp)

        assertEquals(inShortHost, inTallHost)
        assertTrue(inShortHost < 800.dp, "window must be content-sized, was $inShortHost")
    }
}
