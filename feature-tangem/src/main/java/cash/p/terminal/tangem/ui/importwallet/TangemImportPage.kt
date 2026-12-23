package cash.p.terminal.tangem.ui.importwallet

import android.os.Parcelable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import kotlinx.parcelize.Parcelize
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

class TangemImportPage(val input: Input) : HSPage(screenshotEnabled = false) {

    @Parcelize
    data class Input(
        val accountId: String,
        val resumePending: Boolean = false,
    ) : Parcelable

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel: TangemImportViewModel = koinViewModel(
            key = contentKey(),
            parameters = { parametersOf(input.accountId, input.resumePending) },
        )
        val accessCodeViewModel: TangemImportAccessCodeViewModel = koinViewModel(
            key = "${contentKey()}:accessCode",
        )
        val uiState by viewModel.uiState.collectAsStateWithLifecycle()
        val accessCodeState by accessCodeViewModel.uiState.collectAsStateWithLifecycle()

        TangemImportFlowScreen(
            page = this,
            uiState = uiState,
            accessCodeState = accessCodeState,
            events = viewModel.events,
            navigation = navigation,
            onAction = viewModel::onAction,
            accessCodeCallbacks = TangemImportAccessCodeCallbacks(
                onCodeChange = accessCodeViewModel::onCodeChange,
                onConfirmationChange = accessCodeViewModel::onConfirmationChange,
                onConfirmClick = {
                    val code = accessCodeViewModel.onConfirmClick()
                    if (code != null) {
                        viewModel.onAction(TangemImportAction.ConfirmAccessCode(code))
                    }
                },
                onReset = accessCodeViewModel::reset,
            ),
        )
    }
}
