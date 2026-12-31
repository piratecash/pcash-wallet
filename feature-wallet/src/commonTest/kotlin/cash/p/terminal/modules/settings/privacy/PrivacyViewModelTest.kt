package cash.p.terminal.modules.settings.privacy

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.crash.CrashReporters
import cash.p.terminal.core.crash.CrashSharing
import cash.p.terminal.core.crash.FakeStorage
import cash.p.terminal.core.crash.RecordingReporter
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.crash_sharing_not_saved
import io.horizontalsystems.core.Translator
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class PrivacyViewModelTest {

    private val crashSharing = mockk<CrashSharing>(relaxed = true) { every { shared } returns true }

    @BeforeTest
    fun setUp() {
        mockkObject(Translator)
        every { Translator.getString(Res.string.crash_sharing_not_saved) } returns "not saved"
    }

    @AfterTest
    fun tearDown() = unmockkObject(Translator)

    @Test
    fun toggleCrashData_stored_showsTheNewChoice() {
        val viewModel = PrivacyViewModel(crashSharing)

        viewModel.toggleCrashData(false)

        assertEquals(PrivacyUiState(shareCrashData = false), viewModel.uiState)
    }

    @Test
    fun toggleCrashData_pageClosedRightAfterQuickPresses_endsInTheLastOne() = runTest {
        val reporter = RecordingReporter()
        val sharing = CrashSharing(
            FakeStorage(sharedByDefault = true),
            CrashReporters(listOf(reporter)),
            TestDispatcherProvider(StandardTestDispatcher(testScheduler), this),
        )
        val openPage = ViewModelStore()
        val viewModel = ViewModelProvider.create(
            store = openPage,
            factory = viewModelFactory { initializer { PrivacyViewModel(sharing) } },
        )[PrivacyViewModel::class]

        viewModel.toggleCrashData(false)
        viewModel.toggleCrashData(true)
        viewModel.toggleCrashData(false)
        openPage.clear()
        advanceUntilIdle()

        assertEquals(listOf(false, true, false), reporter.states)
    }

    @Test
    fun toggleCrashData_onNotStored_showsOffAndTheError() {
        every { crashSharing.set(true) } throws IOException("disk is full")
        val viewModel = PrivacyViewModel(crashSharing)

        viewModel.toggleCrashData(true)

        assertEquals(false, viewModel.uiState.shareCrashData)
        assertEquals("not saved", viewModel.uiState.error?.message)

        viewModel.onErrorShown()
        assertNull(viewModel.uiState.error)
    }
}
