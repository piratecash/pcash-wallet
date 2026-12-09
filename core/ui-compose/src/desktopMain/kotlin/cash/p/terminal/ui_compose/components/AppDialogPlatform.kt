package cash.p.terminal.ui_compose.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.window.DialogProperties
import cash.p.terminal.ui_compose.ModalOverlayTracker

@OptIn(ExperimentalComposeUiApi::class)
internal actual fun appDialogProperties(animate: Boolean) =
    DialogProperties(
        // The scrim drawn by AppDialog covers the whole layer and starts a back event on a click instead.
        dismissOnClickOutside = false,
        usePlatformDefaultWidth = false,
        scrimColor = Color.Transparent,
        animateTransition = animate,
    )

@Composable
internal actual fun DisablePlatformDialogDim() = Unit

@Composable
internal actual fun TrackDialogForeground() = ModalOverlayTracker.TrackForeground()
