package cash.p.terminal.modules.softwareupdate

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runDesktopComposeUiTest
import cash.p.terminal.modules.softwareupdate.domain.ChangelogSnippet
import cash.p.terminal.modules.softwareupdate.domain.InstallSource
import cash.p.terminal.modules.softwareupdate.domain.UpdateCheckInterval
import cash.p.terminal.modules.softwareupdate.domain.UpdateStatus
import cash.p.terminal.network.github.domain.entity.AppRelease
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.time.Instant

@OptIn(ExperimentalTestApi::class)
class SoftwareUpdateScreenDesktopTest {

    private val systemLocale: Locale = Locale.getDefault()

    @BeforeTest
    fun setUp() = Locale.setDefault(Locale.ENGLISH)

    @AfterTest
    fun tearDown() = Locale.setDefault(systemLocale)

    @Test
    fun screen_googlePlayNotAvailable_hidesUpdateCardAndUnverifiedDetails() = runDesktopComposeUiTest {
        showScreen(
            status = UpdateStatus.UpToDate(release = null),
            installSource = InstallSource.GOOGLE_PLAY,
        )

        onNodeWithText("Update now").assertDoesNotExist()
        onNodeWithText("New update available").assertDoesNotExist()
        onNodeWithText("Details").assertDoesNotExist()
    }

    @Test
    fun screen_googlePlayAvailable_showsGenericCardWithoutGithubMetadata() = runDesktopComposeUiTest {
        showScreen(
            status = UpdateStatus.Available(
                release = null,
                changelogSnippet = null,
                availableVersionCode = 257,
            ),
            installSource = InstallSource.GOOGLE_PLAY,
        )

        onNodeWithText("Update now").assertExists()
        onNodeWithText("Source: Play Market").assertExists()
        onNodeWithText("Version 0.60.0").assertDoesNotExist()
        onNodeWithText("Details…").assertDoesNotExist()
    }

    @Test
    fun screen_otherAvailable_preservesGithubMetadataAndDestinationUi() = runDesktopComposeUiTest {
        showScreen(
            status = UpdateStatus.Available(
                release = release(),
                changelogSnippet = ChangelogSnippet(improvements = 2, fixes = 1),
            ),
            installSource = InstallSource.OTHER,
        )

        onNodeWithText("Version 0.60.0").assertExists()
        onNodeWithText("This update: 2 improvements, 1 fixes").assertExists()
        onNodeWithText("Details…").assertExists()
        onNodeWithText("Source: GitHub").assertExists()
        onNodeWithText("172 MB").assertExists()
    }

    @Test
    fun screen_checkFailed_saysWhatFailedAndOffersRetry() = runDesktopComposeUiTest {
        showScreen(status = UpdateStatus.Error, installSource = InstallSource.OTHER)

        onNodeWithText("Couldn't check for updates").assertExists()
        onNodeWithText("Retry").assertExists()
    }

    private fun ComposeUiTest.showScreen(status: UpdateStatus, installSource: InstallSource) {
        setContent {
            ComposeAppTheme {
                SoftwareUpdateScreen(
                    uiState = SoftwareUpdateUiState(
                        currentVersion = "0.59.4",
                        interval = UpdateCheckInterval.DAY,
                        lastCheckTimestamp = null,
                        updateStatus = status,
                        installSource = installSource,
                        updateSizeBytes = 172_337_195L,
                    ),
                    onBack = {},
                    onIntervalChange = {},
                    onRetry = {},
                    onHistoryClick = {},
                    onDetailsClick = {},
                    onUpdateNowClick = {},
                )
            }
        }
    }

    private fun release() = AppRelease(
        version = "0.60.0",
        minor = "0.60",
        tagName = "v0.60.0-google",
        publishedAt = Instant.fromEpochMilliseconds(0),
        htmlUrl = "https://example.com/release",
        assets = emptyList(),
    )
}
