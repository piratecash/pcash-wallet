package cash.p.terminal.ui_compose.components

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.ExperimentalMaterialApi
import androidx.compose.material.ModalBottomSheetLayout
import androidx.compose.material.ModalBottomSheetState
import androidx.compose.material.ModalBottomSheetValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterialApi::class)
@Composable
actual fun AppModalBottomSheetLayout(
    sheetState: ModalBottomSheetState,
    sheetContent: @Composable ColumnScope.() -> Unit,
    closeOnClickOutside: Boolean,
    content: @Composable () -> Unit,
) {
    val scope = rememberCoroutineScope()
    // An invisible sheet only gives the state its anchors: without them show() on a restored visible state hides it.
    ModalBottomSheetLayout(
        sheetState = sheetState,
        sheetGesturesEnabled = false,
        sheetElevation = 0.dp,
        sheetBackgroundColor = ComposeAppTheme.colors.transparent,
        scrimColor = ComposeAppTheme.colors.transparent,
        sheetContent = { Spacer(Modifier.height(1.dp)) },
        content = content,
    )
    if (sheetState.targetValue != ModalBottomSheetValue.Hidden) {
        WindowCard(
            onDismissRequest = { scope.launch { sheetState.hide() } },
            closeOnClickOutside = closeOnClickOutside,
            content = sheetContent,
        )
    }
}
