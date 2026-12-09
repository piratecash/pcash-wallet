package cash.p.terminal.trezor.ui.onboarding

import androidx.compose.runtime.Composable
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Alert_Cancel
import io.horizontalsystems.core.ui.dialogs.ConfirmationDialogBottomSheet
import org.jetbrains.compose.resources.stringResource

/**
 * Shared bottom-sheet for Trezor onboarding prompts: a title, a description, one action button and a
 * cancel. Keeps the [ConfirmationDialogBottomSheet] wiring in one place for the onboarding dialogs.
 */
@Composable
fun TrezorSetupActionDialog(
    title: String,
    description: String,
    actionButtonTitle: String,
    onAction: () -> Unit,
    onDismiss: () -> Unit
) {
    ConfirmationDialogBottomSheet(
        title = title,
        iconPainter = null,
        warningTitle = null,
        warningText = description,
        actionButtonTitle = actionButtonTitle,
        transparentButtonTitle = stringResource(Res.string.Alert_Cancel),
        onCloseClick = onDismiss,
        onActionButtonClick = onAction,
        onTransparentButtonClick = onDismiss
    )
}
