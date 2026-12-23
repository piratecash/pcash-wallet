package cash.p.terminal.modules.market.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cash.p.terminal.resources.Button_Close
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ic_close_24
import cash.p.terminal.resources.ic_market_check
import cash.p.terminal.ui_compose.components.LocalInWindow
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun Trend.color(): Color = when (this) {
    Trend.Up -> ComposeAppTheme.colors.statusSuccess
    Trend.Down -> ComposeAppTheme.colors.statusError
    Trend.Neutral -> ComposeAppTheme.colors.textSecondary
}

private val ExactLineHeight = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)

/** Text with an explicit line height: the reference fixes the height of every line. */
@Composable
internal fun MarketText(
    text: String,
    style: TextStyle,
    color: Color,
    lineHeight: Int,
    modifier: Modifier = Modifier,
    textAlign: TextAlign = TextAlign.Unspecified,
    maxLines: Int = 1,
) {
    Text(
        text = text,
        modifier = modifier,
        style = style.copy(lineHeight = lineHeight.sp, lineHeightStyle = ExactLineHeight),
        color = color,
        textAlign = textAlign,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
internal fun MarketIcon(icon: DrawableResource, tint: Color, size: Dp, modifier: Modifier = Modifier) {
    Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = modifier.size(size))
}

/** A line over the top edge: it takes no height of its own. */
internal fun Modifier.topDivider(color: Color): Modifier = drawBehind {
    drawLine(color, Offset.Zero, Offset(size.width, 0f), 1.dp.toPx())
}

/** A round icon button whose touch area is [size] and whose glyph is [iconSize]; [label] is for screen readers. */
@Composable
internal fun MarketIconButton(
    icon: DrawableResource,
    label: String,
    tint: Color,
    size: Dp,
    iconSize: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = size,
    enabled: Boolean = true,
) {
    Box(
        modifier = modifier
            .size(size, height)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        MarketIcon(icon, if (enabled) tint else ComposeAppTheme.colors.iconDisabled, iconSize)
    }
}


/** Frame of every markets sheet: grabber, title, close button, [footer] pinned to the bottom. */
@Composable
fun MarketSheetFrame(
    title: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    isFull: Boolean = false,
    footer: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .let { if (isFull) it.fillMaxHeight(FULL_SHEET_HEIGHT) else it }
            .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
            .background(ComposeAppTheme.colors.surfacePrimary)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(start = 16.dp, end = 16.dp, top = 10.dp),
    ) {
        // A desktop window is closed with its button or Esc, not dragged.
        if (!LocalInWindow.current) {
            Box(
                Modifier
                    .testTag("grabber")
                    .align(Alignment.CenterHorizontally)
                    .size(34.dp, 4.dp)
                    .background(ComposeAppTheme.colors.borderDivider, CircleShape),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().height(62.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MarketText(
                text = title,
                style = ComposeAppTheme.typography.headline1,
                color = ComposeAppTheme.colors.textPrimary,
                lineHeight = 26,
                modifier = Modifier.weight(1f).testTag("sheetTitle"),
            )
            MarketIconButton(
                icon = Res.drawable.ic_close_24,
                label = stringResource(Res.string.Button_Close),
                tint = ComposeAppTheme.colors.iconSecondary,
                size = 44.dp, iconSize = 21.dp,
                onClick = onClose,
                modifier = Modifier.testTag("close"),
            )
        }
        Column(
            modifier = Modifier.weight(1f, fill = isFull).verticalScroll(rememberScrollState()),
            content = content,
        )
        if (footer != null) {
            Spacer(Modifier.height(14.dp))
            footer()
        }
        Spacer(Modifier.height(22.dp))
    }
}

private const val FULL_SHEET_HEIGHT = 0.94f

private val PAGE_CONTENT_MAX_WIDTH = 800.dp

/** A page background across the window with its single column capped and centred, as on wide desktop windows. */
@Composable
internal fun MarketPageColumn(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Box(modifier.fillMaxSize().background(ComposeAppTheme.colors.backgroundBase), Alignment.TopCenter) {
        Column(Modifier.widthIn(max = PAGE_CONTENT_MAX_WIDTH).fillMaxSize().statusBarsPadding(), content = content)
    }
}

/** The primary button at the bottom of a sheet. */
@Composable
fun MarketSheetButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: DrawableResource? = null,
) {
    Row(
        modifier = modifier
            .testTag("apply")
            .fillMaxWidth()
            .height(46.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(ComposeAppTheme.colors.brandDefault)
            .clickable(onClick = onClick),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon?.let { MarketIcon(it, ComposeAppTheme.colors.buttonPrimaryBrandContent, 18.dp) }
        MarketText(
            text, ComposeAppTheme.typography.headline2,
            ComposeAppTheme.colors.buttonPrimaryBrandContent, lineHeight = 20,
        )
    }
}

@Composable
internal fun SheetSectionTitle(text: String, modifier: Modifier = Modifier) {
    MarketText(
        text = text,
        style = ComposeAppTheme.typography.subhead1,
        color = ComposeAppTheme.colors.textSecondary,
        lineHeight = 18,
        modifier = modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp).testTag("sectionTitle"),
    )
}

/** An option row: selected one is highlighted and gets a check. */
@Composable
internal fun SheetOption(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    dense: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
) {
    Box(
        modifier = modifier.testTag("option").fillMaxWidth().height(52.dp).clickable(onClick = onClick),
    ) {
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            MarketText(
                text = text,
                style = sheetOptionStyle(selected, dense),
                color = if (selected) ComposeAppTheme.colors.brandDefault else ComposeAppTheme.colors.textPrimary,
                lineHeight = if (dense) 18 else 22,
                modifier = Modifier.weight(1f),
            )
            when {
                trailing != null -> trailing()
                selected -> MarketIcon(Res.drawable.ic_market_check, ComposeAppTheme.colors.brandDefault, 19.dp)
            }
        }
        HorizontalDivider(Modifier.align(Alignment.BottomStart), color = ComposeAppTheme.colors.borderDivider)
    }
}

@Composable
private fun sheetOptionStyle(selected: Boolean, dense: Boolean): TextStyle {
    val typography = ComposeAppTheme.typography
    return when {
        dense -> if (selected) typography.subhead1 else typography.subhead2
        else -> if (selected) typography.headline2 else typography.body
    }
}

/** Equal-width segments in a rounded track; the selected one is tinted. */
@Composable
internal fun <T> SegmentedControl(
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    isEnabled: (T) -> Boolean = { true },
    cornerRadius: Dp = 20.dp,
    leading: (@Composable (T) -> Unit)? = null,
) {
    val bounds = rememberItemBounds(options.size)
    Row(
        modifier = modifier
            .testTag("segments")
            .fillMaxWidth()
            .height(46.dp)
            .clip(RoundedCornerShape(cornerRadius))
            .background(ComposeAppTheme.colors.backgroundBase)
            .padding(3.dp)
            .slidingSelection(bounds.getOrNull(options.indexOf(selected)), cornerRadius - 2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        options.forEachIndexed { index, option ->
            val isSelected = option == selected
            Box(
                modifier = Modifier
                    .testTag("segment")
                    .weight(1f)
                    .fillMaxHeight()
                    .itemBounds(bounds, index)
                    .clip(RoundedCornerShape(cornerRadius - 2.dp))
                    .clickable(enabled = isEnabled(option)) { onSelect(option) },
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    leading?.invoke(option)
                    MarketText(
                        text = label(option),
                        style = ComposeAppTheme.typography.subhead1,
                        color = selectionTint(isSelected, isEnabled(option)),
                        lineHeight = 18,
                    )
                }
            }
        }
    }
}
