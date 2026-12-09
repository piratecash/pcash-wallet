package cash.p.terminal.ui_compose.components

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material.ExperimentalMaterialApi
import androidx.compose.material.ModalBottomSheetState
import androidx.compose.runtime.Composable

/**
 * Material 2 [androidx.compose.material.ModalBottomSheetLayout] with the app-wide modal overlay scrim and
 * a transparent sheet background (the sheet content draws its own background); a window on desktop.
 * [closeOnClickOutside] applies on desktop only.
 *
 * Transitional: consolidates the scrim for legacy Material 2 screens only. New screens must use
 * the Material 3 [cash.p.terminal.ui_compose.TransparentModalBottomSheet].
 */
@Deprecated("Material 2 modal. New code must use the Material 3 TransparentModalBottomSheet.")
@OptIn(ExperimentalMaterialApi::class)
@Composable
expect fun AppModalBottomSheetLayout(
    sheetState: ModalBottomSheetState,
    sheetContent: @Composable ColumnScope.() -> Unit,
    closeOnClickOutside: Boolean = true,
    content: @Composable () -> Unit,
)
