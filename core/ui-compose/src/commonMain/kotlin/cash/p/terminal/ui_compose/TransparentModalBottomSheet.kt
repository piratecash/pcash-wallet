package cash.p.terminal.ui_compose

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheetDefaults
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import cash.p.terminal.ui_compose.components.AppDialogDefaultMaxWidth

/**
 * A sheet on Android, a window on desktop (desktop draws no bottom sheets). Desktop only: [closeOnClickOutside],
 * false for a sheet holding input, and [windowMaxWidth].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
expect fun TransparentModalBottomSheet(
    onDismissRequest: () -> Unit,
    sheetState: SheetState,
    properties: ModalBottomSheetProperties = ModalBottomSheetDefaults.properties,
    closeOnClickOutside: Boolean = true,
    windowMaxWidth: Dp = AppDialogDefaultMaxWidth,
    content: @Composable ColumnScope.() -> Unit,
)

/** For sheets that open at their full content height, without the half-open step. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberExpandedSheetState(confirmValueChange: (SheetValue) -> Boolean = { true }): SheetState =
    rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        confirmValueChange = confirmValueChange,
    )
