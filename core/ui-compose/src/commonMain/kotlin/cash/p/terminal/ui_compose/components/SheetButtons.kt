package cash.p.terminal.ui_compose.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import cash.p.terminal.ui_compose.theme.ComposeAppTheme

private val RowGap = 12.dp
private val RowHorizontalPadding = 24.dp
private val RowTopPadding = 24.dp

/**
 * Two actions of a sheet or window. Outside a window both go straight into the caller's column with their own
 * modifiers, as before. In a window: a row (secondary left, primary right) when both labels fit half of it,
 * else that column.
 */
@Composable
fun SheetButtons(
    primary: @Composable (Modifier) -> Unit,
    secondary: @Composable (Modifier) -> Unit,
    primaryModifier: Modifier = Modifier,
    secondaryModifier: Modifier = Modifier,
) {
    if (LocalInWindow.current) {
        WindowButtons(primary, secondary, primaryModifier, secondaryModifier)
    } else {
        StackedButtons(primary, secondary, primaryModifier, secondaryModifier)
    }
}

@Composable
private fun StackedButtons(
    primary: @Composable (Modifier) -> Unit,
    secondary: @Composable (Modifier) -> Unit,
    primaryModifier: Modifier = Modifier,
    secondaryModifier: Modifier = Modifier,
) {
    primary(primaryModifier)
    secondary(secondaryModifier)
}

@Composable
private fun WindowButtons(
    primary: @Composable (Modifier) -> Unit,
    secondary: @Composable (Modifier) -> Unit,
    primaryModifier: Modifier = Modifier,
    secondaryModifier: Modifier = Modifier,
) {
    SubcomposeLayout { constraints ->
        val gap = RowGap.roundToPx()
        val rowWidth = constraints.maxWidth - 2 * RowHorizontalPadding.roundToPx()
        // Measured only, never placed: hidden from semantics so tests and screen readers see one pair.
        val hidden = Modifier.clearAndSetSemantics {}
        val widest = subcompose(Slot.Probe) { StackedButtons(primary, secondary, hidden, hidden) }
            .maxOf { it.maxIntrinsicWidth(Constraints.Infinity) }
        val fitsRow = widest <= (rowWidth - gap) / 2
        val placeable = subcompose(Slot.Layout) {
            if (fitsRow) {
                ButtonsRow(primary, secondary)
            } else {
                Column { StackedButtons(primary, secondary, primaryModifier, secondaryModifier) }
            }
        }.single().measure(constraints.copy(minHeight = 0))
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }
}

@Composable
private fun ButtonsRow(primary: @Composable (Modifier) -> Unit, secondary: @Composable (Modifier) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = RowHorizontalPadding, top = RowTopPadding, end = RowHorizontalPadding),
        horizontalArrangement = Arrangement.spacedBy(RowGap),
    ) {
        secondary(Modifier.weight(1f))
        primary(Modifier.weight(1f))
    }
}

private enum class Slot { Probe, Layout }

@Preview
@Composable
private fun SheetButtonsWindowPreview() {
    ComposeAppTheme {
        CompositionLocalProvider(LocalInWindow provides true) {
            PreviewButtons()
        }
    }
}

@Preview
@Composable
private fun SheetButtonsColumnPreview() {
    ComposeAppTheme {
        Column { PreviewButtons() }
    }
}

@Composable
private fun PreviewButtons() {
    val columnModifier = Modifier.fillMaxWidth().padding(start = 24.dp, top = 12.dp, end = 24.dp)
    SheetButtons(
        primaryModifier = columnModifier,
        secondaryModifier = columnModifier,
        primary = { ButtonPrimaryYellow(modifier = it, title = "Confirm", onClick = {}) },
        secondary = { ButtonPrimaryTransparent(modifier = it, title = "Cancel", onClick = {}) },
    )
}
