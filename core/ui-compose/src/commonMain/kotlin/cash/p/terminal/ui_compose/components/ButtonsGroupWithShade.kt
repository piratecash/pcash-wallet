package cash.p.terminal.ui_compose.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cash.p.terminal.ui_compose.theme.ComposeAppTheme

@Composable
fun ButtonsGroupWithShade(
    modifier: Modifier = Modifier,
    buttonsContent: @Composable (() -> Unit),
) = ButtonsFooter(shade = true, modifier = modifier, content = buttonsContent)

/** A page's bottom action: under a shade on a screen, plain at the bottom of a window. */
@Composable
fun PageFooterButton(
    horizontalPadding: Dp,
    button: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
    windowTopPadding: Dp = 12.dp,
) {
    val inWindow = LocalInWindow.current
    val padding = if (inWindow) {
        Modifier.padding(start = horizontalPadding, top = windowTopPadding, end = horizontalPadding, bottom = 24.dp)
    } else {
        Modifier.padding(horizontal = horizontalPadding)
    }
    ButtonsFooter(shade = !inWindow, modifier = modifier) { button(padding) }
}

@Composable
private fun ButtonsFooter(shade: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(
        modifier = if (shade) modifier.offset(y = -(24.dp)) else modifier,
    ) {
        if (shade) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(24.dp)
                    .background(
                        brush = Brush.verticalGradient(
                            listOf(ComposeAppTheme.colors.transparent, ComposeAppTheme.colors.backgroundBase),
                        ),
                    ),
            )
        }
        Box(
            modifier = if (shade) {
                Modifier
                    .background(ComposeAppTheme.colors.backgroundBase)
                    .padding(bottom = 8.dp)
            } else {
                Modifier
            },
        ) {
            content()
        }
    }
}
