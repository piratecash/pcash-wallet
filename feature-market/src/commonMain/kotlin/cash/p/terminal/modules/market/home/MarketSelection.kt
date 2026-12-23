package cash.p.terminal.modules.market.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import kotlinx.coroutines.launch

private val TEXT_ACTION_BLEED = 8.dp

/** A pill at most 32 dp tall, centred in the bounds. */
private object TextActionShape : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val height = minOf(size.height, with(density) { 32.dp.toPx() })
        val top = (size.height - height) / 2
        return Outline.Rounded(RoundRect(0f, top, size.width, top + height, CornerRadius(height / 2)))
    }
}

/**
 * The whole bounds take the tap; hover and ripple are a pill around the text that reaches a little past it,
 * so the text does not touch their edges. Layout is unchanged.
 */
@Composable
internal fun Modifier.textActionClickable(onClick: () -> Unit): Modifier {
    val interaction = remember { MutableInteractionSource() }
    return clickable(interaction, indication = null, onClick = onClick)
        .layout { measurable, constraints ->
            val extra = TEXT_ACTION_BLEED.roundToPx()
            val placeable = measurable.measure(constraints.offset(horizontal = 2 * extra))
            layout(placeable.width - 2 * extra, placeable.height) { placeable.place(-extra, 0) }
        }
        .clip(TextActionShape)
        .indication(interaction, LocalIndication.current)
        .padding(horizontal = TEXT_ACTION_BLEED)
}

/** Same motion as the indicator of the app's Tabs; tints and alphas of a selection follow it too. */
internal fun <T> selectionMotion() = tween<T>(durationMillis = 250, easing = FastOutSlowInEasing)

/** Text and icon tint of a selectable item: fades along with the sliding selection. */
@Composable
internal fun selectionTint(color: Color): Color = animateColorAsState(color, selectionMotion(), label = "tint").value

@Composable
internal fun selectionTint(
    isSelected: Boolean,
    enabled: Boolean = true,
    selected: Color = ComposeAppTheme.colors.brandDefault,
    idle: Color = ComposeAppTheme.colors.textSecondary,
): Color = selectionTint(
    when {
        !enabled -> ComposeAppTheme.colors.textDisabled
        isSelected -> selected
        else -> idle
    },
)

/** Where each of [count] items of a row sits, for [slidingIndicator]; filled by [itemBounds]. */
@Composable
internal fun rememberItemBounds(count: Int): SnapshotStateList<Rect?> =
    remember(count) { mutableStateListOf<Rect?>().apply { repeat(count) { add(null) } } }

/** A pager may still place a page it has already detached; its coordinates are unreadable then. */
internal fun Modifier.itemBounds(bounds: SnapshotStateList<Rect?>, index: Int) =
    onPlaced { if (it.isAttached) bounds[index] = it.boundsInParent() }

/**
 * Draws [indicator] behind the row's items over [target] and slides it there from the previous item; the first
 * position is taken without motion. Goes after the row's padding: item bounds are in its content box.
 */
@Composable
internal fun Modifier.slidingIndicator(target: Rect?, indicator: DrawScope.(Rect) -> Unit): Modifier {
    val left = remember { Animatable(0f) }
    val width = remember { Animatable(0f) }
    LaunchedEffect(target) {
        target ?: return@LaunchedEffect
        if (width.value == 0f) {
            left.snapTo(target.left)
            width.snapTo(target.width)
        } else {
            launch { left.animateTo(target.left, selectionMotion()) }
            width.animateTo(target.width, selectionMotion())
        }
    }
    return drawBehind {
        target?.let { indicator(Rect(left.value, it.top, left.value + width.value, it.bottom)) }
    }
}

/**
 * The whole area takes the tap, but the ripple is drawn only by the pill: [pill] adds the given modifier
 * after clipping to its own shape.
 */
@Composable
internal fun PillTouchArea(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    pill: @Composable BoxScope.(ripple: Modifier) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier.clickable(interaction, indication = null, enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        pill(Modifier.indication(interaction, LocalIndication.current))
    }
}

/** The tinted rounded background of the selected item, sliding between items. */
@Composable
internal fun Modifier.slidingSelection(target: Rect?, cornerRadius: Dp): Modifier {
    val color = ComposeAppTheme.colors.brandDefault15
    return slidingIndicator(target) { drawRoundRect(color, it.topLeft, it.size, CornerRadius(cornerRadius.toPx())) }
}

private val PILL_HEIGHT = 32.dp

/** A sliding 32 dp pill, vertically centred in the selected item and [inset] from its sides. */
@Composable
internal fun Modifier.slidingPill(target: Rect?, inset: Dp = 0.dp): Modifier {
    val color = ComposeAppTheme.colors.brandDefault15
    return slidingIndicator(target) {
        val height = PILL_HEIGHT.toPx()
        val top = it.top + (it.height - height) / 2
        drawRoundRect(
            color,
            Offset(it.left + inset.toPx(), top),
            Size(it.width - 2 * inset.toPx(), height),
            CornerRadius(height / 2),
        )
    }
}

/** Equal-width 44 dp segments without a track; the selected one sits in a sliding 32 dp pill. */
@Composable
internal fun <T> PillSegments(
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    itemTag: (T) -> String,
    modifier: Modifier = Modifier,
    spacing: Dp = 0.dp,
    isEnabled: (T) -> Boolean = { true },
) {
    val bounds = rememberItemBounds(options.size)
    Row(
        modifier = modifier.height(44.dp).slidingPill(bounds.getOrNull(options.indexOf(selected)), inset = 1.dp),
        horizontalArrangement = Arrangement.spacedBy(spacing),
    ) {
        options.forEachIndexed { index, option ->
            val enabled = isEnabled(option)
            PillTouchArea(
                onClick = { onSelect(option) },
                modifier = Modifier.testTag(itemTag(option)).weight(1f).fillMaxHeight().itemBounds(bounds, index),
                enabled = enabled,
            ) { ripple ->
                Box(
                    Modifier.fillMaxWidth().padding(horizontal = 1.dp).height(PILL_HEIGHT).clip(CircleShape)
                        .then(ripple),
                )
                MarketText(
                    text = label(option),
                    style = ComposeAppTheme.typography.subhead1,
                    color = selectionTint(option == selected, enabled),
                    lineHeight = 17,
                )
            }
        }
    }
}
