package cash.p.terminal.ui.compose.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import cash.p.terminal.ui_compose.components.rememberHudMessenger

/** One failure to report. Compared by identity, so a repeat with the same text is shown again. */
class ErrorHudEvent(val message: String)

/** Shows [event] once as an error HUD, then calls [onDisplay]. */
@Composable
fun ErrorHudEffect(event: ErrorHudEvent?, onDisplay: () -> Unit) {
    val hud = rememberHudMessenger()
    val currentOnDisplay by rememberUpdatedState(onDisplay)
    LaunchedEffect(event) {
        event ?: return@LaunchedEffect
        hud.showError(event.message)
        currentOnDisplay()
    }
}
