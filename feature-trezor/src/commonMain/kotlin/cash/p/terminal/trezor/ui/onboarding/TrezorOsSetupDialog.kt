package cash.p.terminal.trezor.ui.onboarding

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import cash.p.terminal.resources.Error
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.trezor_usb_open_instructions
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.hardware.DesktopUsbSetupException
import cash.p.terminal.wallet.hardware.HardwareVendor
import org.jetbrains.compose.resources.stringResource

@Composable
fun TrezorOsSetupDialog(
    problem: DesktopUsbSetupException.Problem,
    onOpenInstructions: () -> Unit,
    onDismiss: () -> Unit
) {
    TrezorSetupActionDialog(
        title = stringResource(Res.string.Error),
        description = stringResource(problem.messageRes(HardwareVendor.Trezor)),
        actionButtonTitle = stringResource(Res.string.trezor_usb_open_instructions),
        onAction = onOpenInstructions,
        onDismiss = onDismiss
    )
}

@Preview
@Composable
private fun TrezorOsSetupDialogPreview() {
    ComposeAppTheme {
        TrezorOsSetupDialog(
            problem = DesktopUsbSetupException.Problem.DriverMissing,
            onOpenInstructions = {},
            onDismiss = {}
        )
    }
}
