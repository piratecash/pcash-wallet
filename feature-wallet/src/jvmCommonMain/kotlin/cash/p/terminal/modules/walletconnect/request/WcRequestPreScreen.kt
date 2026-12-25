package cash.p.terminal.modules.walletconnect.request

import androidx.compose.runtime.Composable
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.ui.compose.components.ListErrorView
import cash.p.terminal.ui_compose.entities.DataState
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
internal fun WcRequestPreScreen(
    navigation: HSNavigation,
    request: WCRequest,
    onFinish: () -> Unit,
    viewModel: WCRequestPreViewModel = koinViewModel { parametersOf(request) },
) {
    val uiState = viewModel.uiState

    if (uiState is DataState.Success) {
        WcRequestScreen(navigation, request, uiState.data, onFinish)
    } else if (uiState is DataState.Error) {
        ListErrorView(uiState.error.message ?: "Error") { }
    }
}
