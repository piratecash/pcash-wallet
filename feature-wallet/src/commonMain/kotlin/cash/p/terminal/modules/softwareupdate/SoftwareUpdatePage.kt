package cash.p.terminal.modules.softwareupdate

import androidx.compose.runtime.Composable
import cash.p.terminal.modules.softwareupdate.changelog.VersionChangelogPage
import cash.p.terminal.modules.softwareupdate.domain.ChangelogRequest
import cash.p.terminal.modules.softwareupdate.history.VersionHistoryPage
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.navigateUpSafely
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

class SoftwareUpdatePage : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel: SoftwareUpdateViewModel = koinViewModel()
        val updateNow = koinInject<AppUpdateLauncher>().rememberUpdateAction()

        SoftwareUpdateScreen(
            uiState = viewModel.uiState,
            onBack = navigation::navigateUpSafely,
            onIntervalChange = viewModel::onIntervalChange,
            onRetry = viewModel::retry,
            onHistoryClick = { navigation.slideFromRight(VersionHistoryPage()) },
            onDetailsClick = navigation::navigateToChangelog,
            onUpdateNowClick = updateNow,
        )
    }
}

internal fun HSNavigation.navigateToChangelog(request: ChangelogRequest) {
    slideFromRight(
        VersionChangelogPage(
            minor = request.minor,
            isActiveBranch = request.isActiveBranch,
            tagName = request.tagName,
        )
    )
}
