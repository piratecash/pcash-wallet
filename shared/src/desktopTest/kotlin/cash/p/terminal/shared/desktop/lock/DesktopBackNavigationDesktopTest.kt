package cash.p.terminal.shared.desktop.lock

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.navigation3.runtime.NavBackStack
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventDispatcherOwner
import androidx.navigationevent.compose.rememberNavigationEventState
import cash.p.terminal.navigation.DesktopPresentation
import cash.p.terminal.navigation.HSBottomSheet
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.PageResumeEffect
import cash.p.terminal.shared.DesktopTestGraph
import cash.p.terminal.shared.PcashApp
import cash.p.terminal.shared.TestMainWindow
import cash.p.terminal.shared.TestWindowHost
import cash.p.terminal.shared.desktop.vault.WipeOutcome
import cash.p.terminal.ui_compose.components.AppDialog
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.PasswordRequirement
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

@OptIn(ExperimentalTestApi::class)
class DesktopBackNavigationDesktopTest {

    private class Page(private val label: String, presentation: DesktopPresentation = DesktopPresentation.Screen) :
        HSPage(desktopPresentation = presentation) {
        @Composable
        override fun GetContent(navigation: HSNavigation) = Text(label)
    }

    private class DialogPage : HSPage() {
        var open by mutableStateOf(true)

        @Composable
        override fun GetContent(navigation: HSNavigation) {
            Text("dialog page")
            if (open) AppDialog(onDismissRequest = { open = false }) { Text("dialog body") }
        }
    }

    private class ResumeCountingPage : HSPage() {
        var resumes = 0
        var pauses = 0

        @Composable
        override fun GetContent(navigation: HSNavigation) {
            PageResumeEffect(onResume = { resumes++ }, onPause = { pauses++ })
            Text("counting page")
        }
    }

    private class Sheet : HSBottomSheet(DesktopPresentation.Window(closeOnClickOutside = true)) {
        @Composable
        override fun GetContent(navigation: HSNavigation) = Text("sheet")
    }

    private class HandlerPage : HSPage() {
        var handled = 0

        @Composable
        override fun GetContent(navigation: HSNavigation) {
            NavigationBackHandler(
                state = rememberNavigationEventState(NavigationEventInfo.None),
                onBackCompleted = { handled++ },
            )
            Text("handler page")
        }
    }

    private fun ComposeUiTest.setWindowContent(window: TestMainWindow, content: @Composable () -> Unit) = setContent {
        window.Provide { TestWindowHost { ComposeAppTheme { content() } } }
    }

    private fun ComposeUiTest.showPages(window: TestMainWindow, vararg pages: HSPage): HSNavigation {
        val navigation = HSNavigation(NavBackStack(Page("root page"), *pages))
        setWindowContent(window) { PcashApp(remember { navigation }) }
        waitForIdle()
        return navigation
    }

    private fun ComposeUiTest.press(action: () -> Unit) {
        runOnIdle(action)
        mainClock.advanceTimeBy(EXIT_ANIMATION_MS)
        waitForIdle()
    }

    @BeforeTest
    fun setUp() = DesktopTestGraph.start()

    @AfterTest
    fun tearDown() = DesktopTestGraph.stop()

    @Test
    fun esc_fullPage_doesNothing() = runDesktopComposeUiTest {
        val window = TestMainWindow()
        val navigation = showPages(window, Page("full page"))

        press { window.esc.back() }

        assertEquals(2, navigation.backStack.size)
    }

    @Test
    fun back_fullPage_popsIt() = runDesktopComposeUiTest {
        val window = TestMainWindow()
        val navigation = showPages(window, Page("full page"))

        press { window.back.back() }

        assertEquals(1, navigation.backStack.size)
        onNodeWithText("root page").assertExists()
    }

    @Test
    fun back_pageWithBackHandler_runsTheHandlerInsteadOfPopping() = runDesktopComposeUiTest {
        val window = TestMainWindow()
        val page = HandlerPage()
        val navigation = showPages(window, page)

        press { window.back.back() }

        assertEquals(1, page.handled)
        assertEquals(2, navigation.backStack.size)
    }

    @Test
    fun esc_appDialogOnAPage_closesOnlyTheDialog() = runDesktopComposeUiTest {
        val window = TestMainWindow()
        val page = DialogPage()
        val navigation = showPages(window, page)
        onNodeWithText("dialog body").assertExists()

        press { window.esc.back() }

        assertFalse(page.open)
        assertEquals(2, navigation.backStack.size)
    }

    @Test
    fun back_windowPageOpen_closesOnlyTheWindow() = runDesktopComposeUiTest {
        val window = TestMainWindow()
        val navigation = showPages(
            window,
            Page("full page"),
            Page("window page", DesktopPresentation.Window(closeOnClickOutside = true)),
        )
        onNodeWithText("window page").assertExists()

        press { window.back.back() }

        assertEquals(2, navigation.backStack.size)
        onNodeWithText("window page").assertDoesNotExist()
        onNodeWithText("full page").assertExists()
    }

    @Test
    fun windowPage_openedAndClosed_pausesAndResumesThePageBelowButASheetDoesNot() = runDesktopComposeUiTest {
        val window = TestMainWindow()
        val page = ResumeCountingPage()
        val navigation = showPages(window, page)
        assertEquals(1 to 0, page.resumes to page.pauses)

        press { navigation.slideFromBottom(Sheet()) }
        press { window.esc.back() }
        assertEquals(1 to 0, page.resumes to page.pauses)

        press { navigation.slideFromRight(Page("window page", DesktopPresentation.Window(closeOnClickOutside = true))) }
        assertEquals(1 to 1, page.resumes to page.pauses)
        press { window.esc.back() }
        assertEquals(2 to 1, page.resumes to page.pauses)
    }

    @Test
    fun back_hostNotComposed_nothingToGoBackTo() = runDesktopComposeUiTest {
        val window = TestMainWindow()
        setWindowContent(window) { Text("locked") }
        waitForIdle()

        runOnIdle {
            assertFalse(window.back.canGoBack)
            window.back.back()
        }
    }

    @Test
    fun esc_passwordRiskDialogUnderLockScreenOwner_closesIt() = runDesktopComposeUiTest {
        val window = TestMainWindow()
        val consent = PasswordRiskConsent().apply { allows("battery1", listOf(PasswordRequirement.SPECIAL)) }
        setWindowContent(window) {
            // As LockScreen does: an isolated owner of its own under the window's.
            CompositionLocalProvider(
                LocalNavigationEventDispatcherOwner provides rememberNavigationEventDispatcherOwner(parent = null)
            ) {
                PasswordRiskDialog(consent, confirmTitle = "Create", onConfirm = {})
            }
        }
        waitForIdle()

        press { window.esc.back() }

        assertNull(consent.warning)
    }

    @Test
    fun esc_restartManuallyDialog_staysOpen() = runDesktopComposeUiTest {
        val window = TestMainWindow()
        var quit = 0
        setWindowContent(window) {
            RestartManuallyDialog(restartManuallyMessages(WipeOutcome.FAILED), onConfirm = { quit++ })
        }
        waitForIdle()

        press { window.esc.back() }

        assertEquals(0, quit)
        onNodeWithText("OK", substring = true, ignoreCase = true).assertExists()
    }

    private companion object {
        const val EXIT_ANIMATION_MS = 2_000L
    }
}
