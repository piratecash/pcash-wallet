package cash.p.terminal.ui_compose.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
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
import cash.p.terminal.ui_compose.BottomSheetHeader
import cash.p.terminal.ui_compose.TransparentModalBottomSheet
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import kotlinx.coroutines.launch
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import androidx.compose.material3.rememberModalBottomSheetState as rememberM3SheetState

@OptIn(ExperimentalTestApi::class)
class WindowDesktopTest {

    @Test
    fun appDialog_escThenOutsideClick_eachDismissesOnce() = runComposeUiTest {
        val host = WindowHost()
        var open by mutableStateOf(true)
        var dismissed = 0
        setWindowContent(host) {
            if (open) AppDialog(onDismissRequest = { dismissed++; open = false }) { Text("Dialog body") }
        }

        esc(host)
        assertEquals(1, dismissed)
        onNodeWithText("Dialog body").assertDoesNotExist()

        open = true
        waitForIdle()
        clickOutside()
        assertEquals(2, dismissed)
        onNodeWithText("Dialog body").assertDoesNotExist()
    }

    @Test
    fun appDialog_closeOnClickOutsideFalse_outsideClickKeepsItEscCloses() = runComposeUiTest {
        val host = WindowHost()
        var open by mutableStateOf(true)
        setWindowContent(host) {
            if (open) AppDialog(onDismissRequest = { open = false }, closeOnClickOutside = false) { Text("Form") }
        }

        clickOutside()
        onNodeWithText("Form").assertExists()

        esc(host)
        onNodeWithText("Form").assertDoesNotExist()
    }

    @Test
    fun appDialog_clickInsideCard_keepsIt() = runComposeUiTest {
        val host = WindowHost()
        var dismissed = 0
        setWindowContent(host) {
            AppDialog(onDismissRequest = { dismissed++ }) { Text("Card text") }
        }

        onNodeWithText("Card text").performClick()
        waitForIdle()
        assertEquals(0, dismissed)
    }

    @Test
    fun pageScaffold_escAndOutsideClick_runOnCloseNotTheWindowDismiss() = runComposeUiTest {
        val host = WindowHost()
        var closed = 0
        var dismissed = 0
        setWindowContent(host) {
            WindowCard(onDismissRequest = { dismissed++ }, closeOnClickOutside = true) {
                PageScaffold(title = "Window title", onClose = { closed++ }, screen = { Text("Screen") }) {
                    Text("Window body")
                }
            }
        }

        onNodeWithText("Window title").assertExists()
        onNodeWithText("Screen").assertDoesNotExist()

        esc(host)
        clickOutside()
        assertEquals(2, closed)
        assertEquals(0, dismissed)
    }

    @Test
    fun pageScaffold_outsideWindow_drawsTheScreenOnly() = runComposeUiTest {
        setContent {
            ComposeAppTheme {
                PageScaffold(title = "Window title", onClose = {}, screen = { Text("Screen") }) { Text("Window body") }
            }
        }

        onNodeWithText("Screen").assertExists()
        onNodeWithText("Window title").assertDoesNotExist()
    }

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
            CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides pageOwner) {
                NavDisplay(
                    backStack = backStack,
                    onBack = { backStack.removeAt(backStack.lastIndex) },
                    sceneStrategies = listOf(remember { WindowPageSceneStrategy<HSPage>() }),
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

    /** AML info shape: a [BottomSheetHeader] with its own scroll; dismiss hides the state, then removes the sheet. */
    private class ScrollingHeaderSheet {
        var open by mutableStateOf(true)
        var dismissed = 0
        var hidden = false
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun ScrollingHeaderSheetContent(sheet: ScrollingHeaderSheet) {
        if (!sheet.open) return
        val state = rememberM3SheetState(skipPartiallyExpanded = true)
        val scope = rememberCoroutineScope()
        TransparentModalBottomSheet(
            onDismissRequest = {
                sheet.dismissed++
                scope.launch { state.hide(); sheet.hidden = true; sheet.open = false }
            },
            sheetState = state,
        ) {
            BottomSheetHeader(iconPainter = null, title = "AML check", onCloseClick = {}) {
                Text("Long info")
            }
        }
    }

    @Test
    fun m3Adapter_escOnScrollingHeaderSheet_dismissesOnceAndHideReturns() = runComposeUiTest {
        val host = WindowHost()
        val sheet = ScrollingHeaderSheet()
        setWindowContent(host) { ScrollingHeaderSheetContent(sheet) }

        onNodeWithText("AML check").assertExists()
        esc(host)
        waitUntil(timeoutMillis = 5_000) { !sheet.open }
        assertEquals(1, sheet.dismissed)
        assertTrue(sheet.hidden)
    }

    @Test
    fun m3Adapter_outsideClickOnScrollingHeaderSheet_dismissesOnceAndHideReturns() = runComposeUiTest {
        val sheet = ScrollingHeaderSheet()
        setWindowContent(WindowHost()) { ScrollingHeaderSheetContent(sheet) }

        clickOutside()
        waitUntil(timeoutMillis = 5_000) { !sheet.open }
        assertEquals(1, sheet.dismissed)
        assertTrue(sheet.hidden)
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Test
    fun m3Adapter_sheetRefusingOutsideClick_staysOpenOnOutsideClick() = runComposeUiTest {
        val host = WindowHost()
        var dismissed = 0
        setWindowContent(host) {
            TransparentModalBottomSheet(
                onDismissRequest = { dismissed++ },
                sheetState = rememberM3SheetState(skipPartiallyExpanded = true),
                properties = ModalBottomSheetProperties(shouldDismissOnClickOutside = false),
            ) { Text("Fee warning") }
        }

        clickOutside()
        assertEquals(0, dismissed)
        esc(host)
        assertEquals(1, dismissed)
    }

    @Composable
    private fun Buttons(primary: String, secondary: String) {
        SheetButtons(
            primaryModifier = Modifier,
            secondaryModifier = Modifier,
            primary = { ButtonPrimaryYellow(modifier = it.testTag("primary"), title = primary, onClick = {}) },
            secondary = {
                ButtonPrimaryTransparent(modifier = it.testTag("secondary"), title = secondary, onClick = {})
            },
        )
    }

    private fun ComposeUiTest.setButtons(inWindow: Boolean, primary: String, secondary: String) = setContent {
        ComposeAppTheme {
            CompositionLocalProvider(LocalInWindow provides inWindow) {
                Column(Modifier.width(400.dp)) { Buttons(primary, secondary) }
            }
        }
    }

    private fun ComposeUiTest.inRow(): Boolean {
        val primary = onNodeWithTag("primary").getBoundsInRoot()
        val secondary = onNodeWithTag("secondary").getBoundsInRoot()
        return primary.top == secondary.top && secondary.left < primary.left
    }

    @Test
    fun sheetButtons_inWindowShortLabels_rowSecondaryLeft() = runComposeUiTest {
        setButtons(inWindow = true, primary = "Confirm", secondary = "Cancel")
        assertTrue(inRow())
    }

    @Test
    fun sheetButtons_inWindowLabelWiderThanHalf_column() = runComposeUiTest {
        setButtons(
            inWindow = true,
            primary = "A confirmation label far too long for half a window",
            secondary = "Cancel",
        )
        assertTrue(!inRow())
    }

    @Test
    fun sheetButtons_outsideWindow_columnPrimaryFirst() = runComposeUiTest {
        setButtons(inWindow = false, primary = "Confirm", secondary = "Cancel")
        assertTrue(onNodeWithTag("primary").getBoundsInRoot().top < onNodeWithTag("secondary").getBoundsInRoot().top)
    }
}
