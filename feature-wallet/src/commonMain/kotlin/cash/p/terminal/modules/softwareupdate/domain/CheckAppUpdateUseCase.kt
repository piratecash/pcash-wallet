package cash.p.terminal.modules.softwareupdate.domain

import cash.p.terminal.core.AppUpdateStorage
import cash.p.terminal.core.managers.Version
import cash.p.terminal.network.github.domain.repository.AppUpdateRepository
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.ILanguageManager
import io.horizontalsystems.core.ISystemInfoManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext

class CheckAppUpdateUseCase(
    private val repository: AppUpdateRepository,
    private val systemInfoManager: ISystemInfoManager,
    private val storage: AppUpdateStorage,
    private val languageManager: ILanguageManager,
    private val dispatcherProvider: DispatcherProvider,
    private val timeProvider: TimeProvider,
    private val installSourceProvider: InstallSourceProvider,
    private val googlePlayUpdateAvailabilityProvider: GooglePlayUpdateAvailabilityProvider,
) {
    private val logger = Logger.withTag("CheckAppUpdateUseCase")

    suspend operator fun invoke(): UpdateStatus = withContext(dispatcherProvider.io) {
        val status = try {
            when (installSourceProvider.installSource) {
                InstallSource.GOOGLE_PLAY -> checkGooglePlay()
                InstallSource.FDROID,
                InstallSource.OTHER,
                -> checkGithub()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.e(e) { "Update check failed" }
            UpdateStatus.Error
        }
        if (status is UpdateStatus.Available || status is UpdateStatus.UpToDate) {
            storage.lastUpdateCheckTimestamp = timeProvider.now()
        }
        status
    }

    private suspend fun checkGooglePlay(): UpdateStatus =
        when (val availability = googlePlayUpdateAvailabilityProvider.getAvailability()) {
            is GooglePlayUpdateAvailability.Available -> playUpdateAvailable(availability.versionCode)
            is GooglePlayUpdateAvailability.DeveloperTriggeredUpdateInProgress ->
                playUpdateAvailable(availability.versionCode)

            GooglePlayUpdateAvailability.NotAvailable -> UpdateStatus.UpToDate(release = null)
            GooglePlayUpdateAvailability.Error -> UpdateStatus.Error
        }

    private suspend fun checkGithub(): UpdateStatus {
        val latest = repository.getLatestRelease()
        if (!installSourceProvider.canUpdateTo(latest)) {
            storage.latestKnownVersion = null
            return UpdateStatus.UpToDate(release = null)
        }
        storage.latestKnownVersion = latest.version
        val versionComparison = Version(latest.version).compareTo(Version(systemInfoManager.appVersion))
        return when {
            versionComparison > 0 -> {
                val markdown = try {
                    repository.getChangelogMarkdown(
                        minor = latest.minor,
                        isActiveBranch = true,
                        tagName = latest.tagName,
                        language = languageManager.currentLanguage,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
                UpdateStatus.Available(latest, ChangelogSnippetParser.parseLatest(markdown))
            }

            versionComparison == 0 -> UpdateStatus.UpToDate(latest)
            else -> UpdateStatus.UpToDate(null)
        }
    }

    private fun playUpdateAvailable(versionCode: Int) = UpdateStatus.Available(
        release = null,
        changelogSnippet = null,
        availableVersionCode = versionCode,
    )
}
