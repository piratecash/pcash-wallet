package cash.p.terminal.modules.zcashnetwork.privatelookup

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import cash.p.terminal.navigation.DesktopPresentation
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.navigateUpSafely
import org.koin.compose.viewmodel.koinViewModel

class PrivateLookupServerPage : HSPage(
    desktopPresentation = DesktopPresentation.Window(closeOnClickOutside = false)
) {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel: PrivateLookupServerViewModel = koinViewModel()
        val uiState = viewModel.uiState

        LaunchedEffect(uiState.closeScreen) {
            if (uiState.closeScreen) navigation.navigateUp()
        }

        PrivateLookupServerScreen(
            uiState = uiState,
            onUrlChange = viewModel::onUrlChange,
            onReset = viewModel::onReset,
            onSave = viewModel::onSave,
            onClose = navigation::navigateUpSafely,
        )
    }
}
