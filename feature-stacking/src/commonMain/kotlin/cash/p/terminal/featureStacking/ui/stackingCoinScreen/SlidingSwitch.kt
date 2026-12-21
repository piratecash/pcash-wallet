package cash.p.terminal.featureStacking.ui.stackingCoinScreen

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import kotlin.math.roundToInt

internal const val SWITCH_HIGHLIGHT_TAG = "sliding_switch_highlight"
private const val SLIDE_MS = 250

internal class SlidingSwitchStyle(
    val shape: Shape,
    val highlight: Color,
    val selectedText: Color,
    val selectedWeight: FontWeight? = null,
    val elevation: Dp = 0.dp,
    val gap: Dp = 0.dp,
    val verticalInset: Dp = 0.dp,
)

/** Equal-width options with one highlight that slides to the selected option. */
@Composable
internal fun SlidingSwitch(
    titles: List<String>,
    selectedIndex: Int,
    groupLabel: String,
    style: SlidingSwitchStyle,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val position = animateFloatAsState(selectedIndex.toFloat(), tween(SLIDE_MS))
    Box(modifier) {
        Box(
            Modifier
                .matchParentSize()
                .padding(vertical = style.verticalInset)
                .switchSlot(titles.size, style.gap) { position.value }
                .testTag(SWITCH_HIGHLIGHT_TAG)
                .shadow(style.elevation, style.shape)
                .background(style.highlight, style.shape)
        )
        Row(
            modifier = Modifier.selectableGroup().semantics { contentDescription = groupLabel },
            horizontalArrangement = Arrangement.spacedBy(style.gap),
        ) {
            titles.forEachIndexed { index, title ->
                SwitchOption(title, index == selectedIndex, style, { onSelect(index) }, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun SwitchOption(
    title: String,
    selected: Boolean,
    style: SlidingSwitchStyle,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val color by animateColorAsState(
        if (selected) style.selectedText else ComposeAppTheme.colors.textSecondary,
        tween(SLIDE_MS),
    )
    var focused by remember { mutableStateOf(false) }
    val focusBorder = if (focused && !selected) {
        ComposeAppTheme.colors.brandDefault
    } else {
        ComposeAppTheme.colors.transparent
    }
    Box(
        modifier = modifier
            .defaultMinSize(minHeight = 44.dp)
            .padding(vertical = style.verticalInset)
            .clip(style.shape)
            .border(1.dp, focusBorder, style.shape)
            .onFocusChanged { focused = it.isFocused }
            // The ripple would cover the highlight at the end of its slide; the border shows keyboard focus instead.
            .selectable(
                selected = selected,
                interactionSource = null,
                indication = null,
                role = Role.RadioButton,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = title,
            style = ComposeAppTheme.typography.subhead1.merge(
                fontWeight = style.selectedWeight.takeIf { selected }
            ),
            color = color,
            maxLines = 1,
        )
    }
}

/** One of [count] equal slots; [position] is read on placement only, so sliding does not recompose. */
private fun Modifier.switchSlot(count: Int, gap: Dp, position: () -> Float) = layout { measurable, constraints ->
    val step = (constraints.maxWidth + gap.toPx()) / count
    val slot = measurable.measure(Constraints.fixed((step - gap.toPx()).roundToInt(), constraints.maxHeight))
    layout(constraints.maxWidth, constraints.maxHeight) {
        slot.placeRelative((step * position()).roundToInt(), 0)
    }
}

@Preview(widthDp = 360)
@Composable
private fun SlidingSwitchPreview() {
    StakingPreviewFrame {
        var selected by remember { mutableIntStateOf(1) }
        SlidingSwitch(
            titles = listOf("wDASH", "USD", "Both"),
            selectedIndex = selected,
            groupLabel = "Units",
            style = SlidingSwitchStyle(
                shape = RoundedCornerShape(10.dp),
                highlight = ComposeAppTheme.colors.surfaceElevated,
                selectedText = ComposeAppTheme.colors.textPrimary,
            ),
            onSelect = { selected = it },
        )
    }
}
