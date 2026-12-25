package cash.p.terminal.ui_compose.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.display_options_bitcoin_unit
import cash.p.terminal.resources.ic_checkmark_20
import cash.p.terminal.resources.ic_down_arrow_20
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.strings.helpers.WithTranslatableTitle
import cash.p.terminal.ui_compose.Select
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** Setting row for a short list of options, picked from a menu under the row. */
@Composable
fun <T : WithTranslatableTitle> HsDropdownSettingCell(
    title: String,
    select: Select<T>,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    value: String = select.selected.title.getString(),
    menuWidth: Dp = 180.dp,
) {
    var expanded by remember { mutableStateOf(false) }

    Box(modifier) {
        HsSettingCell(
            title = title,
            arrowPainter = painterResource(Res.drawable.ic_down_arrow_20),
            value = value,
            onClick = { expanded = true },
        )
        if (expanded) {
            OptionsMenu(
                select = select,
                width = menuWidth,
                onSelect = onSelect,
                onDismiss = { expanded = false },
            )
        }
    }
}

@Composable
private fun <T : WithTranslatableTitle> OptionsMenu(
    select: Select<T>,
    width: Dp,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    val gap = with(LocalDensity.current) { 4.dp.roundToPx() }

    Popup(
        popupPositionProvider = remember(gap) { UnderRowPositionProvider(gap) },
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = ComposeAppTheme.colors.surfaceElevated,
            shadowElevation = 8.dp,
        ) {
            Column(Modifier.width(width).verticalScroll(rememberScrollState()).padding(vertical = 4.dp)) {
                select.options.forEach { option ->
                    val selected = option == select.selected
                    MenuOption(option.title.getString(), selected) {
                        onDismiss()
                        if (!selected) onSelect(option)
                    }
                }
            }
        }
    }
}

/** Material's DropdownMenu keeps 48 dp off the window edges and covers the row when a list does not fit that. */
internal class UnderRowPositionProvider(private val gap: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val below = anchorBounds.bottom + gap
        val above = anchorBounds.top - gap - popupContentSize.height
        val lowest = windowSize.height - popupContentSize.height
        return IntOffset(
            x = when (layoutDirection) {
                LayoutDirection.Ltr -> anchorBounds.right - popupContentSize.width
                LayoutDirection.Rtl -> anchorBounds.left
            },
            y = if (below > lowest && above >= 0) above else below.coerceIn(0, lowest.coerceAtLeast(0)),
        )
    }
}

@Composable
private fun MenuOption(title: String, selected: Boolean, onClick: () -> Unit) {
    val colors = ComposeAppTheme.colors
    DropdownMenuItem(
        text = {
            Text(
                text = title,
                style = ComposeAppTheme.typography.body,
                color = if (selected) colors.brandDefault else colors.textPrimary,
            )
        },
        onClick = onClick,
        modifier = Modifier.semantics { this.selected = selected },
        trailingIcon = if (selected) {
            {
                Icon(
                    painter = painterResource(Res.drawable.ic_checkmark_20),
                    contentDescription = null,
                    tint = colors.brandDefault,
                    modifier = Modifier.size(20.dp),
                )
            }
        } else {
            null
        },
        contentPadding = PaddingValues(horizontal = 16.dp),
    )
}

private enum class PreviewOption : WithTranslatableTitle {
    Btc, Sats;

    override val title = TranslatableString.PlainString(name)
}

@Preview
@Composable
private fun HsDropdownSettingCellPreview() {
    ComposeAppTheme {
        CellUniversalLawrenceSection(
            listOf {
                HsDropdownSettingCell(
                    title = stringResource(Res.string.display_options_bitcoin_unit),
                    select = Select(PreviewOption.Btc, PreviewOption.entries),
                    onSelect = {},
                )
            }
        )
    }
}
