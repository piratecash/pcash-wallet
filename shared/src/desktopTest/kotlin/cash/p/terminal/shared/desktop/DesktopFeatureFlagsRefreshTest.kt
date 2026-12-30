package cash.p.terminal.shared.desktop

import cash.p.terminal.core.FeatureFlagsStorage
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.managers.FeatureFlagsRepository
import cash.p.terminal.modules.softwareupdate.domain.TimeProvider
import cash.p.terminal.network.pirate.api.FeatureFlagsApi
import io.horizontalsystems.core.DesktopAppForegroundState
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

@OptIn(ExperimentalCoroutinesApi::class)
class DesktopFeatureFlagsRefreshTest {

    private val foregroundState = DesktopAppForegroundState()
    private var requests = 0
    private var online = true

    @Test
    fun start_windowStaysInFront_asksAtOnceAndAgainInTwelveHours() = runTest(UnconfinedTestDispatcher()) {
        startRefresh()
        assertEquals(1, requests)

        advanceTimeBy(11.hours)
        assertEquals(1, requests)

        advanceTimeBy(2.hours)
        assertEquals(2, requests)
    }

    @Test
    fun start_requestFailed_nextReturnToTheWindowRepeatsIt() = runTest(UnconfinedTestDispatcher()) {
        online = false
        startRefresh()

        foregroundState.setInForeground(false)
        advanceTimeBy(5.minutes)
        online = true
        foregroundState.setInForeground(true)
        assertEquals(2, requests)

        foregroundState.setInForeground(false)
        foregroundState.setInForeground(true)
        assertEquals(2, requests)
    }

    @Test
    fun start_windowNotInFront_asksOnlyAfterTheReturn() = runTest(UnconfinedTestDispatcher()) {
        startRefresh()

        foregroundState.setInForeground(false)
        advanceTimeBy(3.days)
        assertEquals(1, requests)

        foregroundState.setInForeground(true)
        assertEquals(2, requests)
    }

    private fun TestScope.startRefresh() {
        val api = mockk<FeatureFlagsApi>()
        coEvery { api.getFeatureFlags() } answers {
            requests++
            if (online) "{}" else throw IOException("offline")
        }
        val repository = FeatureFlagsRepository(
            api = api,
            storage = object : FeatureFlagsStorage {
                override var featureFlags: String? = null
                override var featureFlagsUpdatedAt = 0L
            },
            timeProvider = object : TimeProvider {
                override fun now() = START_TIME + currentTime
            },
            dispatcherProvider = TestDispatcherProvider(UnconfinedTestDispatcher(testScheduler), backgroundScope),
        )
        DesktopFeatureFlagsRefresh(foregroundState, repository).start(backgroundScope)
    }

    private companion object {
        const val START_TIME = 1_800_000_000_000L
    }
}
