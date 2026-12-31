package cash.p.terminal.shared.settings

import androidx.compose.runtime.remember
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.navigation3.runtime.NavBackStack
import cash.p.terminal.core.crash.CrashReporter
import cash.p.terminal.core.crash.CrashReporters
import cash.p.terminal.core.crash.CrashSharingStorage
import cash.p.terminal.core.managers.ReleaseNotesManager
import cash.p.terminal.modules.settings.privacy.CrashConsentSheet
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.shared.DesktopTestGraph
import cash.p.terminal.shared.PcashApp
import cash.p.terminal.shared.TestWindowHost
import cash.p.terminal.shared.main.DesktopMainPage
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import io.mockk.every
import io.mockk.mockk
import org.koin.core.context.GlobalContext
import org.koin.core.context.loadKoinModules
import org.koin.dsl.module
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class CrashConsentSheetDesktopTest {

    private val systemLocale: Locale = Locale.getDefault()
    private val navigation = HSNavigation(NavBackStack<HSPage>(DesktopMainPage()))
    private val releaseNotesManager = mockk<ReleaseNotesManager> { every { shouldShowChangeLog() } returns false }
    private val storage get() = GlobalContext.get().get<CrashSharingStorage>()

    @BeforeTest
    fun setUp() {
        Locale.setDefault(Locale.ENGLISH)
        DesktopTestGraph.startUnlocked()
        loadKoinModules(
            module {
                single { CrashReporters(listOf(mockk<CrashReporter>(relaxed = true))) }
                single { releaseNotesManager }
            }
        )
    }

    @AfterTest
    fun tearDown() {
        Locale.setDefault(systemLocale)
        DesktopTestGraph.stop()
    }

    @Test
    fun mainPage_notAnswered_asksAndCountsTheQuestionAsNo() = runDesktopComposeUiTest {
        showApp()

        onNodeWithText(TITLE).assertExists()
        assertEquals(false, storage.sharingChoice)
    }

    @Test
    fun decline_closesAndKeepsNo() = runDesktopComposeUiTest {
        showApp()

        onNodeWithText("Don't share").performScrollTo().performClick()
        waitForIdle()

        assertIs<DesktopMainPage>(navigation.lastOrNull())
        assertEquals(false, storage.sharingChoice)
    }

    @Test
    fun share_rightAfterReleaseNotesWereClosed_storesYesAndCloses() = runDesktopComposeUiTest {
        showReleaseNotes()
        // Starts the cooldown between two closings.
        assertTrue(runOnIdle { navigation.navigateUpSafely() })

        onNodeWithText("Share").performScrollTo().performClick()
        waitForIdle()

        assertIs<DesktopMainPage>(navigation.lastOrNull())
        assertEquals(true, storage.sharingChoice)
    }

    @Test
    fun mainPage_alreadyAnswered_doesNotAsk() = runDesktopComposeUiTest {
        storage.saveChoice(false)
        showApp()
        waitForIdle()

        assertIs<DesktopMainPage>(navigation.lastOrNull())
    }

    @Test
    fun mainPage_sharedByDefault_doesNotAsk() = runDesktopComposeUiTest {
        val sharedByDefault = mockk<CrashSharingStorage> {
            every { sharingChoice } returns null
            every { sharedByDefault } returns true
        }
        loadKoinModules(module { single { sharedByDefault } })
        showApp()
        waitForIdle()

        assertIs<DesktopMainPage>(navigation.lastOrNull())
    }

    @Test
    fun mainPage_buildWithoutServices_doesNotAsk() = runDesktopComposeUiTest {
        loadKoinModules(module { single { CrashReporters(emptyList()) } })
        showApp()
        waitForIdle()

        assertIs<DesktopMainPage>(navigation.lastOrNull())
        assertNull(storage.sharingChoice)
    }

    @Test
    fun mainPage_changelogDue_asksOnlyAfterItIsClosed() = runDesktopComposeUiTest {
        showReleaseNotes()
        assertEquals(0, navigation.backStack.count { it is CrashConsentSheet })

        runOnIdle { navigation.navigateUp() }
        waitForIdle()

        assertIs<CrashConsentSheet>(navigation.lastOrNull())
    }

    private fun ComposeUiTest.showReleaseNotes() {
        every { releaseNotesManager.shouldShowChangeLog() } returns true
        showApp()
        waitForIdle()
        every { releaseNotesManager.shouldShowChangeLog() } returns false
    }

    private fun ComposeUiTest.showApp() = setContent {
        TestWindowHost { ComposeAppTheme { PcashApp(remember { navigation }) } }
    }

    private companion object {
        const val TITLE = "Share crash data?"
    }
}
