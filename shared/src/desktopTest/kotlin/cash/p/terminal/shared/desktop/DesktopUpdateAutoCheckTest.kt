package cash.p.terminal.shared.desktop

import cash.p.terminal.core.AppUpdateStorage
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.modules.softwareupdate.AppUpdateChecker
import cash.p.terminal.modules.softwareupdate.domain.CheckAppUpdateUseCase
import cash.p.terminal.modules.softwareupdate.domain.ShouldAutoCheckUseCase
import cash.p.terminal.modules.softwareupdate.domain.TimeProvider
import cash.p.terminal.modules.softwareupdate.domain.UpdateCheckInterval
import cash.p.terminal.modules.softwareupdate.domain.UpdateStatus
import cash.p.terminal.shared.desktop.qrscanner.DesktopOs
import io.horizontalsystems.core.DesktopAppForegroundState
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

@OptIn(ExperimentalCoroutinesApi::class)
class DesktopUpdateAutoCheckTest {

    private val foregroundState = DesktopAppForegroundState()
    private val storage = object : AppUpdateStorage {
        override var updateCheckInterval = UpdateCheckInterval.DAY
        override var lastUpdateCheckTimestamp = 0L
        override var latestKnownVersion: String? = null
    }
    private var checks = 0
    private var online = true

    @Test
    fun start_neverChecked_checksAtOnce() = runTest(UnconfinedTestDispatcher()) {
        startAutoCheck()

        assertEquals(1, checks)
    }

    @Test
    fun start_windowStaysFocused_checksAgainWhenTheIntervalPasses() = runTest(UnconfinedTestDispatcher()) {
        startAutoCheck()

        advanceTimeBy(23.hours)
        assertEquals(1, checks)

        advanceTimeBy(2.hours)
        assertEquals(2, checks)
    }

    @Test
    fun start_checkFallsDueAnHourAfterLaunch_doesNotWaitForAWholeInterval() = runTest(UnconfinedTestDispatcher()) {
        storage.lastUpdateCheckTimestamp = START_TIME - 23.hours.inWholeMilliseconds
        startAutoCheck()
        assertEquals(0, checks)

        advanceTimeBy(2.hours)

        assertEquals(1, checks)
    }

    @Test
    fun start_focusReturnsBeforeTheInterval_doesNotCheck() = runTest(UnconfinedTestDispatcher()) {
        startAutoCheck()

        foregroundState.setInForeground(false)
        advanceTimeBy(30.minutes)
        foregroundState.setInForeground(true)

        assertEquals(1, checks)
    }

    @Test
    fun start_checkFailed_focusChangesDoNotRepeatItWithinTheHour() = runTest(UnconfinedTestDispatcher()) {
        online = false
        startAutoCheck()

        repeat(5) {
            foregroundState.setInForeground(false)
            foregroundState.setInForeground(true)
        }
        assertEquals(1, checks)

        advanceTimeBy(61.minutes)
        assertEquals(2, checks)
    }

    @Test
    fun start_windowNotFocused_checksOnlyWhenTheFocusReturns() = runTest(UnconfinedTestDispatcher()) {
        startAutoCheck()

        foregroundState.setInForeground(false)
        advanceTimeBy(3.days)
        assertEquals(1, checks)

        foregroundState.setInForeground(true)
        assertEquals(2, checks)
    }

    private fun TestScope.startAutoCheck() {
        val timeProvider = object : TimeProvider {
            override fun now() = START_TIME + currentTime
        }
        val checkAppUpdate = mockk<CheckAppUpdateUseCase>()
        coEvery { checkAppUpdate() } answers {
            checks++
            if (online) {
                storage.lastUpdateCheckTimestamp = timeProvider.now()
                UpdateStatus.UpToDate(release = null)
            } else {
                UpdateStatus.Error
            }
        }
        val checker = AppUpdateChecker(
            checkAppUpdateUseCase = checkAppUpdate,
            shouldAutoCheckUseCase = ShouldAutoCheckUseCase(storage, timeProvider),
            systemInfoManager = mockk { every { appVersion } returns "2.4.0" },
            storage = storage,
            dispatcherProvider = TestDispatcherProvider(UnconfinedTestDispatcher(testScheduler), backgroundScope),
            installSourceProvider = DesktopInstallSourceProvider(DesktopOs.Linux),
        )
        DesktopUpdateAutoCheck(foregroundState, checker).start(backgroundScope)
    }

    private companion object {
        const val START_TIME = 1_700_000_000_000L
    }
}
