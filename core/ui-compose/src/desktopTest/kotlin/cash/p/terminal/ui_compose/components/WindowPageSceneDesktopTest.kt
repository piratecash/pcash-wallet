package cash.p.terminal.ui_compose.components

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.ui.NavDisplay
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import cash.p.terminal.navigation.BottomSheetDismissHandler
import cash.p.terminal.navigation.DesktopPresentation
import cash.p.terminal.navigation.HSBottomSheet
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.LocalHostLifecycleOwner
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class WindowPageSceneDesktopTest {

    private class Page(private val label: String, presentation: DesktopPresentation = DesktopPresentation.Screen) :
        HSPage(desktopPresentation = presentation) {
        @Composable
        override fun GetContent(navigation: HSNavigation) = Text(label)
    }

    private class LifecyclePage(private val label: String, presentation: DesktopPresentation) :
        HSPage(desktopPresentation = presentation) {
        var state: Lifecycle.State? = null

        @Composable
        override fun GetContent(navigation: HSNavigation) {
            val lifecycle = LocalLifecycleOwner.current.lifecycle
            DisposableEffect(lifecycle) {
                val observer = LifecycleEventObserver { _, _ -> state = lifecycle.currentState }
                lifecycle.addObserver(observer)
                onDispose { lifecycle.removeObserver(observer) }
            }
            Text(label)
        }
    }

    private class RefusingSheet(private val onDismiss: () -> Unit) :
        HSBottomSheet(DesktopPresentation.Window(closeOnClickOutside = true)) {
        @Composable
        override fun GetContent(navigation: HSNavigation) {
            BottomSheetDismissHandler(onDismiss)
            Text("Operation running")
        }
    }

    private fun ComposeUiTest.setNavContent(host: WindowHost, backStack: NavBackStack<HSPage>) {
        val navigation = HSNavigation(backStack)
        val pageOwner = object : NavigationEventDispatcherOwner {
            override val navigationEventDispatcher = NavigationEventDispatcher()
        }
        setWindowContent(host) {
            CompositionLocalProvider(
                LocalNavigationEventDispatcherOwner provides pageOwner,
                LocalHostLifecycleOwner provides LocalLifecycleOwner.current,
            ) {
                NavDisplay(
                    backStack = backStack,
                    onBack = { backStack.removeAt(backStack.lastIndex) },
                    sceneStrategies = listOf(remember { WindowPageSceneStrategy(navigation) }),
                    entryProvider = { page ->
                        NavEntry(page, page.contentKey(), page.metadata()) { page.Content(navigation) }
                    },
                )
            }
        }
    }

    @Test
    fun windowPage_openOverScreen_bothShownEscPopsOnlyTheWindow() = runComposeUiTest {
        val host = WindowHost()
        val backStack = NavBackStack<HSPage>(
            Page("Screen page"),
            Page("Window page", DesktopPresentation.Window(closeOnClickOutside = false)),
        )
        setNavContent(host, backStack)

        onNodeWithText("Screen page").assertExists()
        onNodeWithText("Window page").assertExists()

        clickOutside()
        onNodeWithText("Window page").assertExists()

        esc(host)
        onNodeWithText("Window page").assertDoesNotExist()
        onNodeWithText("Screen page").assertExists()
        assertEquals(1, backStack.size)

        esc(host)
        assertEquals(1, backStack.size, "Esc never pops a full page")
    }

    @Test
    fun windowPage_nestedWindowClosed_windowBelowIsResumedAgain() = runComposeUiTest {
        val host = WindowHost()
        val parent = LifecyclePage("Parent window", DesktopPresentation.Window(closeOnClickOutside = false))
        val backStack = NavBackStack<HSPage>(
            Page("Screen page"),
            parent,
            Page("Nested window", DesktopPresentation.Window(closeOnClickOutside = true)),
        )
        setNavContent(host, backStack)

        esc(host)

        onNodeWithText("Nested window").assertDoesNotExist()
        assertEquals(Lifecycle.State.RESUMED, parent.state)
    }

    @Test
    fun windowPage_coveredByNestedWindow_isNotResumed() = runComposeUiTest {
        val covered = LifecyclePage("Covered window", DesktopPresentation.Window(closeOnClickOutside = false))
        val backStack = NavBackStack<HSPage>(
            Page("Screen page"),
            covered,
            Page("Nested window", DesktopPresentation.Window(closeOnClickOutside = true)),
        )
        setNavContent(WindowHost(), backStack)

        assertEquals(Lifecycle.State.STARTED, covered.state)
    }

    @Test
    fun windowPage_screenOpenedFromItClosed_windowIsResumedAgain() = runComposeUiTest {
        val host = WindowHost()
        val window = LifecyclePage("Window page", DesktopPresentation.Window(closeOnClickOutside = true))
        val backStack = NavBackStack<HSPage>(Page("Screen page"), window)
        setNavContent(host, backStack)
        assertEquals(Lifecycle.State.RESUMED, window.state)

        runOnIdle { backStack.add(Page("Inner screen")) }
        waitForIdle()
        runOnIdle { backStack.removeAt(backStack.lastIndex) }
        waitForIdle()

        onNodeWithText("Window page").assertExists()
        assertEquals(Lifecycle.State.RESUMED, window.state)
    }

    @Test
    fun windowSheet_dismissHandlerRefuses_escKeepsTheWindow() = runComposeUiTest {
        val host = WindowHost()
        var refused = 0
        val backStack = NavBackStack<HSPage>(
            Page("Screen page"),
            RefusingSheet { refused++ },
        )
        setNavContent(host, backStack)

        esc(host)
        clickOutside()
        assertEquals(2, refused)
        assertEquals(2, backStack.size)
        onNodeWithText("Operation running").assertExists()
    }
}
