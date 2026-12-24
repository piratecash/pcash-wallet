package cash.p.terminal.modules.softwareupdate.domain

import cash.p.terminal.core.AppUpdateStorage
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.network.github.domain.entity.AppRelease
import cash.p.terminal.network.github.domain.repository.AppUpdateRepository
import io.horizontalsystems.core.ILanguageManager
import io.horizontalsystems.core.ISystemInfoManager
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class CheckAppUpdateUseCaseTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val repository = mockk<AppUpdateRepository>()
    private val systemInfoManager = mockk<ISystemInfoManager>()
    private val storage = mockk<AppUpdateStorage>(relaxed = true)
    private val languageManager = mockk<ILanguageManager>()
    private val timeProvider = mockk<TimeProvider>()
    private val installSourceProvider = mockk<InstallSourceProvider>()
    private val googlePlayUpdateAvailabilityProvider = mockk<GooglePlayUpdateAvailabilityProvider>()

    private lateinit var useCase: CheckAppUpdateUseCase

    @Before
    fun setup() {
        every { languageManager.currentLanguage } returns "en"
        every { timeProvider.now() } returns CHECK_TIME
        every { installSourceProvider.installSource } returns InstallSource.OTHER
        every { installSourceProvider.canUpdateTo(any()) } returns true
        useCase = CheckAppUpdateUseCase(
            repository = repository,
            systemInfoManager = systemInfoManager,
            storage = storage,
            languageManager = languageManager,
            dispatcherProvider = TestDispatcherProvider(dispatcher, CoroutineScope(dispatcher)),
            timeProvider = timeProvider,
            installSourceProvider = installSourceProvider,
            googlePlayUpdateAvailabilityProvider = googlePlayUpdateAvailabilityProvider,
        )
    }

    @Test
    fun invoke_newerVersion_returnsTaggedChangelogAndPersists() = runTest(dispatcher) {
        every { systemInfoManager.appVersion } returns "0.57.0"
        val latest = release("0.58.0", "0.58")
        coEvery { repository.getLatestRelease() } returns latest
        coEvery {
            repository.getChangelogMarkdown(
                minor = latest.minor,
                isActiveBranch = true,
                tagName = latest.tagName,
                language = "en",
            )
        } returns """
            ## 🚀 Version 0.58.0 Update
            ### Improvements
            - Improved update details
            ### Fixes
            - Fixed changelog version
        """.trimIndent()

        val result = useCase()

        assertEquals(UpdateStatus.Available(latest, ChangelogSnippet(improvements = 1, fixes = 1)), result)
        coVerify(exactly = 1) {
            repository.getChangelogMarkdown(
                minor = latest.minor,
                isActiveBranch = true,
                tagName = latest.tagName,
                language = "en",
            )
        }
        verify { storage.latestKnownVersion = "0.58.0" }
        verify { storage.lastUpdateCheckTimestamp = CHECK_TIME }
    }

    @Test
    fun invoke_sameVersion_returnsUpToDateWithRelease() = runTest(dispatcher) {
        every { systemInfoManager.appVersion } returns "0.58.0"
        val latest = release("0.58.0", "0.58")
        coEvery { repository.getLatestRelease() } returns latest

        assertEquals(UpdateStatus.UpToDate(latest), useCase())
        coVerify(exactly = 0) { repository.getChangelogMarkdown(any(), any(), any(), any()) }
        verify { storage.lastUpdateCheckTimestamp = CHECK_TIME }
    }

    @Test
    fun invoke_olderLatestVersion_returnsUpToDateWithoutRelease() = runTest(dispatcher) {
        every { systemInfoManager.appVersion } returns "0.58.0"
        coEvery { repository.getLatestRelease() } returns release("0.57.2", "0.57")

        assertEquals(UpdateStatus.UpToDate(release = null), useCase())
        coVerify(exactly = 0) { repository.getChangelogMarkdown(any(), any(), any(), any()) }
        verify { storage.lastUpdateCheckTimestamp = CHECK_TIME }
    }

    @Test
    fun invoke_newerVersionWithoutFileForPlatform_returnsUpToDateAndForgetsKnownVersion() = runTest(dispatcher) {
        every { systemInfoManager.appVersion } returns "0.57.0"
        every { installSourceProvider.canUpdateTo(any()) } returns false
        coEvery { repository.getLatestRelease() } returns release("0.58.0", "0.58")

        assertEquals(UpdateStatus.UpToDate(release = null), useCase())

        verify { storage.latestKnownVersion = null }
        verify(exactly = 0) { storage.latestKnownVersion = "0.58.0" }
        verify { storage.lastUpdateCheckTimestamp = CHECK_TIME }
    }

    @Test
    fun invoke_fileForPlatformAppearsLater_returnsAvailable() = runTest(dispatcher) {
        every { systemInfoManager.appVersion } returns "0.57.0"
        every { installSourceProvider.canUpdateTo(any()) } returnsMany listOf(false, true)
        val latest = release("0.58.0", "0.58")
        coEvery { repository.getLatestRelease() } returns latest
        coEvery { repository.getChangelogMarkdown(any(), any(), any(), any()) } returns null
        useCase()

        assertEquals(UpdateStatus.Available(latest, changelogSnippet = null), useCase())

        verify { storage.latestKnownVersion = "0.58.0" }
    }

    @Test
    fun invoke_repositoryFails_returnsErrorWithoutPersistingTimestamp() = runTest(dispatcher) {
        every { systemInfoManager.appVersion } returns "0.58.0"
        coEvery { repository.getLatestRelease() } throws RuntimeException("network")

        assertEquals(UpdateStatus.Error, useCase())
        verify(exactly = 0) { storage.lastUpdateCheckTimestamp = any() }
    }

    @Test
    fun invoke_googlePlayNotAvailable_ignoresGithubAndCachedVersion() = runTest(dispatcher) {
        every { installSourceProvider.installSource } returns InstallSource.GOOGLE_PLAY
        every { systemInfoManager.appVersion } returns "0.59.4"
        coEvery { repository.getLatestRelease() } returns release("0.60.0", "0.60")
        coEvery { googlePlayUpdateAvailabilityProvider.getAvailability() } returns
            GooglePlayUpdateAvailability.NotAvailable

        assertEquals(UpdateStatus.UpToDate(release = null), useCase())

        coVerify(exactly = 0) { repository.getLatestRelease() }
        verify(exactly = 0) { storage.latestKnownVersion = any() }
        verify { storage.lastUpdateCheckTimestamp = CHECK_TIME }
    }

    @Test
    fun invoke_googlePlayAvailable_returnsGenericUpdateWithVersionCode() = runTest(dispatcher) {
        every { installSourceProvider.installSource } returns InstallSource.GOOGLE_PLAY
        coEvery { googlePlayUpdateAvailabilityProvider.getAvailability() } returns
            GooglePlayUpdateAvailability.Available(versionCode = 257)

        assertEquals(
            UpdateStatus.Available(
                release = null,
                changelogSnippet = null,
                availableVersionCode = 257,
            ),
            useCase(),
        )

        coVerify(exactly = 0) { repository.getLatestRelease() }
        verify(exactly = 0) { storage.latestKnownVersion = any() }
        verify { storage.lastUpdateCheckTimestamp = CHECK_TIME }
    }

    @Test
    fun invoke_googlePlayCancellation_propagatesWithoutPersistingTimestamp() {
        every { installSourceProvider.installSource } returns InstallSource.GOOGLE_PLAY
        coEvery { googlePlayUpdateAvailabilityProvider.getAvailability() } throws
            CancellationException("cancelled")

        assertThrows(CancellationException::class.java) {
            runTest(dispatcher) { useCase() }
        }

        verify(exactly = 0) { storage.lastUpdateCheckTimestamp = any() }
    }

    @Test
    fun invoke_googlePlayUpdateInProgress_returnsGenericUpdateWithVersionCode() = runTest(dispatcher) {
        every { installSourceProvider.installSource } returns InstallSource.GOOGLE_PLAY
        coEvery { googlePlayUpdateAvailabilityProvider.getAvailability() } returns
            GooglePlayUpdateAvailability.DeveloperTriggeredUpdateInProgress(versionCode = 257)

        assertEquals(
            UpdateStatus.Available(
                release = null,
                changelogSnippet = null,
                availableVersionCode = 257,
            ),
            useCase(),
        )
    }

    @Test
    fun invoke_googlePlayError_returnsErrorWithoutGithubFallback() = runTest(dispatcher) {
        every { installSourceProvider.installSource } returns InstallSource.GOOGLE_PLAY
        coEvery { googlePlayUpdateAvailabilityProvider.getAvailability() } returns
            GooglePlayUpdateAvailability.Error

        assertEquals(UpdateStatus.Error, useCase())

        coVerify(exactly = 0) { repository.getLatestRelease() }
        verify(exactly = 0) { storage.latestKnownVersion = any() }
        verify(exactly = 0) { storage.lastUpdateCheckTimestamp = any() }
    }

    @Test
    fun invoke_fdroidInstall_usesGithubAndSkipsGooglePlay() = runTest(dispatcher) {
        every { installSourceProvider.installSource } returns InstallSource.FDROID
        every { systemInfoManager.appVersion } returns "0.58.0"
        val latest = release("0.58.0", "0.58")
        coEvery { repository.getLatestRelease() } returns latest

        assertEquals(UpdateStatus.UpToDate(latest), useCase())

        coVerify(exactly = 0) { googlePlayUpdateAvailabilityProvider.getAvailability() }
        verify { storage.latestKnownVersion = latest.version }
    }

    private fun release(version: String, minor: String) = AppRelease(
        version = version,
        minor = minor,
        tagName = "v$version-fdroid",
        publishedAt = Instant.fromEpochMilliseconds(0),
        htmlUrl = "https://example",
        assets = emptyList(),
    )

    private companion object {
        const val CHECK_TIME = 42_000L
    }
}
