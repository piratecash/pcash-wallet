package cash.p.terminal.ui_compose

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import cash.p.terminal.ui_compose.components.WindowCard

@OptIn(ExperimentalMaterial3Api::class)
@Composable
actual fun TransparentModalBottomSheet(
    onDismissRequest: () -> Unit,
    sheetState: SheetState,
    properties: ModalBottomSheetProperties,
    closeOnClickOutside: Boolean,
    windowMaxWidth: Dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    WindowCard(
        onDismissRequest = onDismissRequest,
        closeOnClickOutside = closeOnClickOutside && properties.shouldDismissOnClickOutside,
        maxWidth = windowMaxWidth,
        content = content,
    )
}
