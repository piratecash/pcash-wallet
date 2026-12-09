@file:OptIn(ExperimentalTestApi::class)

package cash.p.terminal.ui_compose.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.performTouchInput
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import cash.p.terminal.navigation.BackEventInput
import cash.p.terminal.navigation.BindBackEventInput
import cash.p.terminal.navigation.LocalOverlayBackNavigation
import cash.p.terminal.navigation.OverlayBackNavigation
import cash.p.terminal.ui_compose.theme.ComposeAppTheme

/** Stands in for the main window: [esc] feeds its dispatcher the way CMP feeds it the Esc key. */
internal class WindowHost {
    val owner = object : NavigationEventDispatcherOwner {
        override val navigationEventDispatcher = NavigationEventDispatcher()
    }
    val esc = BackEventInput()
    val overlay = OverlayBackNavigation(owner, BackEventInput())
}

internal fun ComposeUiTest.setWindowContent(host: WindowHost, content: @Composable () -> Unit) = setContent {
    BindBackEventInput(host.owner, host.esc)
    BindBackEventInput(host.owner, host.overlay.input)
    CompositionLocalProvider(
        LocalNavigationEventDispatcherOwner provides host.owner,
        LocalOverlayBackNavigation provides host.overlay,
    ) {
        ComposeAppTheme { content() }
    }
}

internal fun ComposeUiTest.esc(host: WindowHost) {
    runOnIdle { host.esc.back() }
    waitForIdle()
}

internal fun ComposeUiTest.clickOutside() {
    onAllNodes(isRoot()).let { it[it.fetchSemanticsNodes().size - 1] }
        .performTouchInput { click(Offset(2f, 2f)) }
    waitForIdle()
}
