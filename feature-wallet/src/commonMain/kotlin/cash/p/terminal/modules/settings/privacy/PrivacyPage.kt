package cash.p.terminal.modules.settings.privacy

import androidx.compose.runtime.Composable
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.ui.compose.components.ErrorHudEffect
import org.koin.compose.viewmodel.koinViewModel

class PrivacyPage : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel: PrivacyViewModel = koinViewModel()
        ErrorHudEffect(viewModel.uiState.error, viewModel::onErrorShown)
        PrivacyScreen(
            shareCrashData = viewModel.uiState.shareCrashData,
            onToggleShareCrashData = viewModel::toggleCrashData,
            onClose = navigation::navigateUpSafely
        )
    }
}
