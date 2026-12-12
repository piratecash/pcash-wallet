package cash.p.terminal.modules.premium.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.button_disable
import cash.p.terminal.resources.button_do_not_disable
import cash.p.terminal.resources.icon_24_warning_2
import cash.p.terminal.resources.push_notification
import cash.p.terminal.resources.set_duress_when_push_enabled_warning
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import io.horizontalsystems.core.ui.dialogs.ConfirmationDialogBottomSheet
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** Shown before turning on a privacy feature that push notifications would weaken. */
@Composable
@Suppress("ModifierMissing")
internal fun DisablePushNotificationsWarningDialog(
    warningText: String,
    onCloseClick: () -> Unit,
    onDisablePushClick: () -> Unit,
    onKeepPushClick: () -> Unit,
    visible: Boolean,
) {
    if (!visible) return

    CloseSheetOnPause(onCloseClick)

    ConfirmationDialogBottomSheet(
        title = stringResource(Res.string.push_notification),
        iconPainter = painterResource(Res.drawable.icon_24_warning_2),
        warningTitle = null,
        warningText = warningText,
        actionButtonTitle = stringResource(Res.string.button_disable),
        transparentButtonTitle = stringResource(Res.string.button_do_not_disable),
        onCloseClick = onCloseClick,
        onActionButtonClick = onDisablePushClick,
        onTransparentButtonClick = onKeepPushClick,
    )
}

/** A sheet has its own window: left open, it would show above the PIN screen. */
@Composable
internal fun CloseSheetOnPause(onClose: () -> Unit) {
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { onClose() }
}

@Preview
@Composable
private fun DisablePushNotificationsWarningDialogPreview() {
    ComposeAppTheme {
        DisablePushNotificationsWarningDialog(
            warningText = stringResource(Res.string.set_duress_when_push_enabled_warning),
            onCloseClick = {},
            onDisablePushClick = {},
            onKeepPushClick = {},
            visible = true,
        )
    }
}
