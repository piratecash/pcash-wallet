package cash.p.terminal.modules.softwareupdate

import cash.p.terminal.core.AppUpdateStorage
import cash.p.terminal.modules.softwareupdate.domain.InstallSource
import cash.p.terminal.modules.softwareupdate.domain.InstallSourceProvider
import cash.p.terminal.modules.softwareupdate.domain.UpdateCheckInterval
import cash.p.terminal.modules.softwareupdate.domain.UpdateStatus
import cash.p.terminal.network.github.domain.entity.AppRelease
import cash.p.terminal.network.github.domain.entity.ReleaseAsset
import io.horizontalsystems.core.ISystemInfoManager
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class SoftwareUpdateViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val updateState = MutableStateFlow<UpdateStatus>(UpdateStatus.Unknown)
    private val lastCheckTimestamp = MutableStateFlow(0L)
    private val release = AppRelease(
        version = "0.60.0",
        minor = "0.60",
        tagName = "v0.60.0-google",
        publishedAt = Instant.fromEpochMilliseconds(0),
        htmlUrl = "https://example.com/release",
        assets = emptyList(),
    )
    private val checker = mockk<AppUpdateChecker>(relaxed = true)
    private val installSourceProvider = mockk<InstallSourceProvider> {
        every { installSource } returns InstallSource.OTHER
        every { installFile(release) } returns ReleaseAsset("app.msi", 42L, "https://example.com/app.msi")
    }
    private val storage = mockk<AppUpdateStorage>(relaxed = true) {
        every { updateCheckInterval } returns UpdateCheckInterval.DAY
    }
    private val systemInfoManager = mockk<ISystemInfoManager> { every { appVersion } returns "0.59.4" }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        every { checker.updateState } returns updateState
        every { checker.lastCheckTimestamp } returns lastCheckTimestamp
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun updateState_available_showsTheSizeOfThePlatformFile() = runTest(dispatcher) {
        val viewModel = SoftwareUpdateViewModel(checker, installSourceProvider, storage, systemInfoManager)
        assertNull(viewModel.uiState.updateSizeBytes)

        updateState.value = UpdateStatus.Available(release, changelogSnippet = null)

        assertEquals(42L, viewModel.uiState.updateSizeBytes)
    }

    @Test
    fun lastCheckTimestamp_changesWhileTheStatusStays_updatesTheDate() = runTest(dispatcher) {
        val viewModel = SoftwareUpdateViewModel(checker, installSourceProvider, storage, systemInfoManager)
        assertNull(viewModel.uiState.lastCheckTimestamp)

        every { storage.lastUpdateCheckTimestamp } returns 1_000L
        lastCheckTimestamp.value = 1_000L

        assertEquals(1_000L, viewModel.uiState.lastCheckTimestamp)
    }

    @Test
    fun lastCheckTimestamp_storageClearedByReset_showsNoDate() = runTest(dispatcher) {
        lastCheckTimestamp.value = 1_000L
        every { storage.lastUpdateCheckTimestamp } returns 0L

        val viewModel = SoftwareUpdateViewModel(checker, installSourceProvider, storage, systemInfoManager)

        assertNull(viewModel.uiState.lastCheckTimestamp)
    }

    @Test
    fun updateState_upToDateAfterAvailable_dropsTheSize() = runTest(dispatcher) {
        updateState.value = UpdateStatus.Available(release, changelogSnippet = null)
        val viewModel = SoftwareUpdateViewModel(checker, installSourceProvider, storage, systemInfoManager)
        assertEquals(42L, viewModel.uiState.updateSizeBytes)

        updateState.value = UpdateStatus.UpToDate(release)

        assertNull(viewModel.uiState.updateSizeBytes)
    }
}
