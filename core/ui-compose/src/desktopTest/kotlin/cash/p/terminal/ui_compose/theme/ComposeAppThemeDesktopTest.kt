package cash.p.terminal.ui_compose.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import cash.p.terminal.ui.compose.components.HsTextButton
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// A value read from the OS theme never changes here, so checking both themes fails it on any machine.
@OptIn(ExperimentalTestApi::class)
class ComposeAppThemeDesktopTest {

    private var darkTheme by mutableStateOf(true)

    @Test
    fun composeAppTheme_nestedWithoutArgument_followsOuterTheme() = runComposeUiTest {
        var nested: Colors? = null
        setContent {
            ComposeAppTheme(darkTheme) {
                ComposeAppTheme { nested = ComposeAppTheme.colors }
            }
        }

        waitForIdle()
        assertEquals(darkPalette, nested)

        darkTheme = false
        waitForIdle()
        assertEquals(lightPalette, nested)
    }

    @Test
    fun composeAppTheme_nestedWithExplicitArgument_overridesOuterTheme() = runComposeUiTest {
        var explicit: Colors? = null
        var belowExplicit: Colors? = null
        setContent {
            ComposeAppTheme(darkTheme = true) {
                ComposeAppTheme(darkTheme = false) {
                    explicit = ComposeAppTheme.colors
                    ComposeAppTheme { belowExplicit = ComposeAppTheme.colors }
                }
            }
        }

        waitForIdle()
        assertEquals(lightPalette, explicit)
        assertEquals(lightPalette, belowExplicit)
    }

    @Test
    fun hsTextButton_pressed_ripplesInContrastToAppTheme() = runComposeUiTest {
        setContent {
            ComposeAppTheme(darkTheme) {
                Box(Modifier.testTag(BUTTON_TAG).background(ComposeAppTheme.colors.backgroundBase)) {
                    HsTextButton(onClick = {}) {}
                }
            }
        }

        assertTrue(pressedLuminance() > darkPalette.backgroundBase.luminance())

        darkTheme = false
        assertTrue(pressedLuminance() < lightPalette.backgroundBase.luminance())
    }

    private fun ComposeUiTest.pressedLuminance(): Float {
        val button = onNodeWithTag(BUTTON_TAG)
        button.performTouchInput { down(center) }
        waitForIdle()
        val pixels = button.captureToImage().toPixelMap()
        button.performTouchInput { up() }
        waitForIdle()
        return pixels[pixels.width / 2, pixels.height / 2].luminance()
    }

    private companion object {
        const val BUTTON_TAG = "button"
    }
}
