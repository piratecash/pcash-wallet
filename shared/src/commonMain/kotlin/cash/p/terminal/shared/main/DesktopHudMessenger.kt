package cash.p.terminal.shared.main

import cash.p.terminal.ui_compose.components.AppSnackbarVariant
import cash.p.terminal.ui_compose.components.HudAction
import cash.p.terminal.ui_compose.components.HudMessenger
import cash.p.terminal.ui_compose.components.SnackbarDuration
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.jetbrains.compose.resources.DrawableResource

data class HudMessage(
    val text: String,
    val variant: AppSnackbarVariant,
    val icon: DrawableResource? = null,
    val action: HudAction? = null,
)

/** Collects messages for the snackbar overlay of [DesktopNavHost]. */
class DesktopHudMessenger : HudMessenger {
    private val _messages = MutableSharedFlow<HudMessage?>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    /** `null` hides the current message. */
    val messages: SharedFlow<HudMessage?> = _messages

    private val _persistentHint = MutableStateFlow<HudMessage?>(null)
    val persistentHint: StateFlow<HudMessage?> = _persistentHint.asStateFlow()

    fun setPersistentHint(message: HudMessage?) {
        _persistentHint.value = message
    }

    override fun showSuccess(text: String, duration: SnackbarDuration) = show(text, AppSnackbarVariant.Success)

    override fun showSuccess(text: String, icon: DrawableResource) = show(text, AppSnackbarVariant.Success, icon)

    override fun showMessage(text: String, icon: DrawableResource?, duration: SnackbarDuration) =
        show(text, AppSnackbarVariant.Message, icon)

    override fun showMessage(text: String, action: HudAction) =
        show(text, AppSnackbarVariant.Message, action = action)

    override fun showInProgress(text: String, duration: SnackbarDuration) = show(text, AppSnackbarVariant.InProgress)

    override fun showError(text: String) = show(text, AppSnackbarVariant.Error)

    override fun showError(text: String, icon: DrawableResource) = show(text, AppSnackbarVariant.Error, icon)

    override fun showWarning(text: String, duration: SnackbarDuration) = show(text, AppSnackbarVariant.Warning)

    override fun showPremium(text: String, duration: SnackbarDuration) = show(text, AppSnackbarVariant.Premium)

    override fun vibrate() = Unit

    override fun dismiss() {
        _messages.tryEmit(null)
    }

    private fun show(
        text: String,
        variant: AppSnackbarVariant,
        icon: DrawableResource? = null,
        action: HudAction? = null,
    ) {
        _messages.tryEmit(HudMessage(text, variant, icon, action))
    }
}
