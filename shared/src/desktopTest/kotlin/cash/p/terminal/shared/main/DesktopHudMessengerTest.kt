package cash.p.terminal.shared.main

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation3.runtime.NavBackStack
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.ui_compose.components.AppSnackbarVariant
import cash.p.terminal.ui_compose.components.UrlOpener
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import kotlin.test.Test

@OptIn(ExperimentalTestApi::class)
class DesktopHudMessengerTest {

    @Test
    fun hudSnackbar_transientMessageOverlaysPersistentHintThenRestoresIt() = runComposeUiTest {
        val hudMessenger = DesktopHudMessenger()
        val host = TestHost()
        val navigation = HSNavigation(NavBackStack(EmptyPage()))
        setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides host) {
                ComposeAppTheme {
                    DesktopNavHost(navigation, hudMessenger, NoUrlOpener, ScreenCaptureProtection())
                }
            }
        }

        runOnIdle { hudMessenger.setPersistentHint(HudMessage("Confirm on Ledger", AppSnackbarVariant.Warning)) }
        onNodeWithText("Confirm on Ledger").assertIsDisplayed()

        runOnIdle { hudMessenger.showWarning("Sync paused") }
        onNodeWithText("Sync paused").assertIsDisplayed()
        onNodeWithText("Confirm on Ledger").assertDoesNotExist()

        runOnIdle { hudMessenger.dismiss() }
        onNodeWithText("Confirm on Ledger").assertIsDisplayed()

        runOnIdle { hudMessenger.setPersistentHint(null) }
        onNodeWithText("Confirm on Ledger").assertDoesNotExist()
    }

    private class TestHost : LifecycleOwner {
        override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
    }

    private class EmptyPage : HSPage(showConnectionPanel = false) {
        @Composable
        override fun GetContent(navigation: HSNavigation) = Unit
    }

    private object NoUrlOpener : UrlOpener {
        override fun open(url: String) = Unit
    }
}
