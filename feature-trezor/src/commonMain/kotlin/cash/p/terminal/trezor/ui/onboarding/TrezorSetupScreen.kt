package cash.p.terminal.trezor.ui.onboarding

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.connect_trezor
import cash.p.terminal.resources.invalid_height_format
import cash.p.terminal.resources.monero_restore_error
import cash.p.terminal.resources.restore_monero
import cash.p.terminal.resources.restoreheight_hint
import cash.p.terminal.resources.restoreheight_title
import cash.p.terminal.resources.trezor_setup_description
import cash.p.terminal.resources.trezor_wallet
import cash.p.terminal.trezor.ui.TrezorMoneroRestoreMode
import cash.p.terminal.trezor.ui.TrezorMoneroRestoreUiState
import cash.p.terminal.trezor.ui.TrezorSetupUiState
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.HeaderText
import cash.p.terminal.ui_compose.components.HsBackButton
import cash.p.terminal.ui_compose.components.InputField
import cash.p.terminal.ui_compose.components.RestoreHeightMode
import cash.p.terminal.ui_compose.components.RestoreHeightScreen
import cash.p.terminal.ui_compose.components.caption_lucian
import cash.p.terminal.ui_compose.components.hardware.HardwareSetupScreen
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.stringResource

@Composable
fun TrezorSetupScreen(
    uiState: TrezorSetupUiState,
    onConnect: () -> Unit,
    onOpenSetupGuide: () -> Unit,
    onDismissSetupPrompt: () -> Unit,
    onSelectMoneroRestoreMode: (TrezorMoneroRestoreMode) -> Unit,
    onMoneroRestoreHeightChange: (String) -> Unit,
    onSubmitMoneroRestore: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (uiState.moneroRestore.visible) {
        RestoreHeightScreen(
            mode = when (uiState.moneroRestore.mode) {
                TrezorMoneroRestoreMode.NewWallet -> RestoreHeightMode.NewWallet
                TrezorMoneroRestoreMode.ExistingWallet -> RestoreHeightMode.ExistingWallet
                null -> null
            },
            onModeSelect = { mode ->
                onSelectMoneroRestoreMode(
                    when (mode) {
                        RestoreHeightMode.NewWallet -> TrezorMoneroRestoreMode.NewWallet
                        RestoreHeightMode.ExistingWallet ->
                            TrezorMoneroRestoreMode.ExistingWallet
                    },
                )
            },
            doneEnabled = uiState.moneroRestore.canSubmit,
            onDoneClick = onSubmitMoneroRestore,
            topBar = {
                AppBar(
                    title = stringResource(Res.string.restore_monero),
                    navigationIcon = {
                        HsBackButton(onClick = onBack)
                    },
                )
            },
            modifier = modifier,
            existingWalletContent = {
                Spacer(Modifier.height(16.dp))
                HeaderText(stringResource(Res.string.restoreheight_title))
                InputField(
                    value = uiState.moneroRestore.heightOrDate,
                    onValueChange = onMoneroRestoreHeightChange,
                    placeholderText = stringResource(Res.string.restoreheight_hint),
                    modifier = Modifier.padding(horizontal = 16.dp),
                    keyboardType = KeyboardType.Ascii,
                )
                if (uiState.moneroRestore.invalidHeight) {
                    Spacer(Modifier.height(8.dp))
                    caption_lucian(
                        text = stringResource(Res.string.invalid_height_format),
                        modifier = Modifier.padding(horizontal = 32.dp),
                    )
                }
            },
            additionalContent = {
                if (uiState.moneroRestore.automaticHeightUnavailable) {
                    Spacer(Modifier.height(8.dp))
                    caption_lucian(
                        text = stringResource(Res.string.monero_restore_error),
                        modifier = Modifier.padding(horizontal = 32.dp),
                    )
                }
            },
        )
        return
    }

    HardwareSetupScreen(
        title = stringResource(Res.string.trezor_wallet),
        description = stringResource(Res.string.trezor_setup_description),
        connectButtonTitle = stringResource(Res.string.connect_trezor),
        loading = uiState.loading,
        onConnect = onConnect,
        onBack = onBack,
        modifier = modifier,
    )

    if (uiState.showNotInitialized) {
        TrezorNotInitializedDialog(
            onOpenSetupGuide = onOpenSetupGuide,
            onDismiss = onDismissSetupPrompt
        )
    }

    uiState.osSetupProblem?.let {
        TrezorOsSetupDialog(problem = it, onOpenInstructions = onOpenSetupGuide, onDismiss = onDismissSetupPrompt)
    }
}

@Preview
@Composable
private fun TrezorSetupScreenPreview() {
    ComposeAppTheme {
        TrezorSetupScreen(
            uiState = TrezorSetupUiState(),
            onConnect = {},
            onOpenSetupGuide = {},
            onDismissSetupPrompt = {},
            onSelectMoneroRestoreMode = {},
            onMoneroRestoreHeightChange = {},
            onSubmitMoneroRestore = {},
            onBack = {}
        )
    }
}

@Preview(name = "Monero restore")
@Composable
private fun TrezorSetupMoneroRestorePreview() {
    ComposeAppTheme {
        TrezorSetupScreen(
            uiState = TrezorSetupUiState(
                moneroRestore = TrezorMoneroRestoreUiState(
                    visible = true,
                    mode = TrezorMoneroRestoreMode.ExistingWallet,
                    heightOrDate = "2024-01-01",
                ),
            ),
            onConnect = {},
            onOpenSetupGuide = {},
            onDismissSetupPrompt = {},
            onSelectMoneroRestoreMode = {},
            onMoneroRestoreHeightChange = {},
            onSubmitMoneroRestore = {},
            onBack = {},
        )
    }
}
