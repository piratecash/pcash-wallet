package cash.p.terminal.ui.compose.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cash.p.terminal.ui_compose.components.ButtonSecondary
import cash.p.terminal.ui_compose.components.ButtonSecondaryCircle
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ic_delete_20

val SuggestionsBarHeight: Dp = 44.dp

/** Desktop buttons take focus on press, so a bar shown only while its field is focused would vanish before the click. */
internal fun Modifier.keepTextFieldFocus(): Modifier = focusProperties { canFocus = false }

@Composable
fun SuggestionsBar(
    modifier: Modifier = Modifier,
    percents: List<Int> = listOf(25, 50, 75, 100),
    onDelete: () -> Unit,
    onSelect: (Int) -> Unit,
    selectEnabled: Boolean,
    deleteEnabled: Boolean,
) {
    Box(modifier = modifier) {
        BoxTyler44(borderTop = true) {
            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceAround
            ) {
                percents.forEach { percent ->
                    ButtonSecondary(
                        enabled = selectEnabled,
                        onClick = { onSelect.invoke(percent) }
                    ) {
                        Text(
                            text = "$percent%",
                            style = ComposeAppTheme.typography.subhead2,
                            color = if (selectEnabled) {
                                ComposeAppTheme.colors.textPrimary
                            } else {
                                ComposeAppTheme.colors.textDisabled
                            },
                        )
                    }
                }
                ButtonSecondaryCircle(
                    icon = Res.drawable.ic_delete_20,
                    enabled = deleteEnabled,
                    tint = if (deleteEnabled) {
                        ComposeAppTheme.colors.iconPrimary
                    } else {
                        ComposeAppTheme.colors.iconDisabled
                    },
                    onClick = onDelete
                )
            }
        }
    }
}
