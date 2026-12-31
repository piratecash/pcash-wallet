package cash.p.terminal.ui.compose.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import cash.p.terminal.ui_compose.theme.ComposeAppTheme

@Composable
fun BoxTyler44(
    borderTop: Boolean = false,
    borderBottom: Boolean = false,
    content: @Composable () -> Unit
) {
    Box44(
        borderTop = borderTop,
        borderBottom = borderBottom,
        color = ComposeAppTheme.colors.backgroundBase,
        content = content
    )
}

@Composable
fun Box44(
    borderTop: Boolean = false,
    borderBottom: Boolean = false,
    color: Color = ComposeAppTheme.colors.transparent,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp),
        color = color,
    ) {
        Box {
            if (borderTop) {
                HorizontalDivider(
                    thickness = 1.dp,
                    color = ComposeAppTheme.colors.borderDivider,
                    modifier = Modifier.align(Alignment.TopCenter)
                )
            }

            if (borderBottom) {
                HorizontalDivider(
                    thickness = 1.dp,
                    color = ComposeAppTheme.colors.borderDivider,
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            }

            content.invoke()
        }
    }
}
