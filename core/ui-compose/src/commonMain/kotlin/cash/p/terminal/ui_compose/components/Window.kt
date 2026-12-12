package cash.p.terminal.ui_compose.components

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cash.p.terminal.ui_compose.theme.ComposeAppTheme

/** True inside a desktop window; Android sheets and screens never see it set. */
val LocalInWindow = staticCompositionLocalOf { false }

private val WindowVerticalMargin = 48.dp

/** A desktop window sized by its content and never taller than the main window. */
@Composable
internal fun WindowCard(
    onDismissRequest: () -> Unit,
    closeOnClickOutside: Boolean,
    animate: Boolean = true,
    maxWidth: Dp = AppDialogDefaultMaxWidth,
    content: @Composable ColumnScope.() -> Unit,
) {
    val windowHeight = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    AppDialogLayout(
        onDismissRequest = onDismissRequest,
        modifier = Modifier
            .widthIn(max = maxWidth)
            .fillMaxWidth()
            .heightIn(max = windowHeight - WindowVerticalMargin),
        closeOnClickOutside = closeOnClickOutside,
        animate = animate,
        content = content,
    )
}

@Preview
@Composable
private fun WindowCardPreview() {
    ComposeAppTheme {
        WindowCard(onDismissRequest = {}, closeOnClickOutside = true) {
            body_leah(text = "Window content")
        }
    }
}
