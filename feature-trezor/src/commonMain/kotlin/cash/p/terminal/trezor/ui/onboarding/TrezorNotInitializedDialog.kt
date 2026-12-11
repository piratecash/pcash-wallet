package cash.p.terminal.trezor.ui.onboarding

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.trezor_not_initialized_cta
import cash.p.terminal.resources.trezor_not_initialized_description
import cash.p.terminal.resources.trezor_not_initialized_title
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.stringResource

@Composable
fun TrezorNotInitializedDialog(
    onOpenSetupGuide: () -> Unit,
    onDismiss: () -> Unit
) {
    TrezorSetupActionDialog(
        title = stringResource(Res.string.trezor_not_initialized_title),
        description = stringResource(Res.string.trezor_not_initialized_description),
        actionButtonTitle = stringResource(Res.string.trezor_not_initialized_cta),
        onAction = onOpenSetupGuide,
        onDismiss = onDismiss
    )
}

@Preview
@Composable
private fun TrezorNotInitializedDialogPreview() {
    ComposeAppTheme {
        TrezorNotInitializedDialog(onOpenSetupGuide = {}, onDismiss = {})
    }
}
