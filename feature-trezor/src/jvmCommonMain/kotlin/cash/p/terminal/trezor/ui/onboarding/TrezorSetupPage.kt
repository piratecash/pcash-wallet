package cash.p.terminal.trezor.ui.onboarding

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.trezor_connect_failed
import cash.p.terminal.trezor.ui.TrezorSideEffect
import cash.p.terminal.trezor.ui.TrezorWalletViewModel
import cash.p.terminal.ui_compose.components.LocalHudMessenger
import cash.p.terminal.ui_compose.components.LocalUrlOpener
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

class TrezorSetupPage(val input: Input) : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel = koinViewModel<TrezorWalletViewModel>(
            parameters = { parametersOf(input.accountName) }
        )
        val urlOpener = LocalUrlOpener.current
        val hudMessenger = LocalHudMessenger.current
        val connectFailedMessage = stringResource(Res.string.trezor_connect_failed)

        LaunchedEffect(viewModel.uiState.success) {
            if (viewModel.uiState.success) {
                navigation.setResult(this@TrezorSetupPage, Result(success = true))
                navigation.navigateUp()
            }
        }

        LaunchedEffect(connectFailedMessage) {
            viewModel.sideEffects.collect { effect ->
                when (effect) {
                    is TrezorSideEffect.OpenUrl -> urlOpener.open(effect.url)
                    is TrezorSideEffect.ShowError -> hudMessenger.showError(
                        effect.message ?: connectFailedMessage,
                    )
                }
            }
        }

        TrezorSetupScreen(
            uiState = viewModel.uiState,
            onConnect = viewModel::connectTrezor,
            onOpenSetupGuide = viewModel::openSetupGuide,
            onDismissSetupPrompt = viewModel::dismissSetupPrompt,
            onSelectMoneroRestoreMode = viewModel::selectMoneroRestoreMode,
            onMoneroRestoreHeightChange = viewModel::setMoneroRestoreHeight,
            onSubmitMoneroRestore = viewModel::submitMoneroRestore,
            onBack = navigation::navigateUp
        )
    }

    data class Input(val accountName: String)

    data class Result(val success: Boolean)
}
