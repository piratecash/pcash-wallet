package cash.p.terminal.modules.coin.page

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cash.p.terminal.modules.market.home.MarketIcon
import cash.p.terminal.modules.market.home.MarketIconButton
import cash.p.terminal.modules.market.home.MarketText
import cash.p.terminal.modules.market.home.topDivider
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.coin_info_label
import cash.p.terminal.resources.ic_market_chevron_right
import cash.p.terminal.resources.ic_market_info
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.stringResource

/** Lets a child reach over the padding of its parent. */
internal fun Modifier.bleed(start: Dp = 0.dp, end: Dp = 0.dp): Modifier = layout { measurable, constraints ->
    val extra = (start + end).roundToPx()
    val placeable = measurable.measure(constraints.copy(minWidth = 0, maxWidth = constraints.maxWidth + extra))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-start.roundToPx(), 0) }
}

/** The title row of a panel of the "Analytics" and "Markets" tabs; the buttons reach over the panel padding. */
@Composable
internal fun TabPanelHead(
    title: String,
    onInfo: () -> Unit,
    modifier: Modifier = Modifier,
    trailing: @Composable () -> Unit = {},
) {
    Row(
        modifier = modifier.fillMaxWidth().height(48.dp).bleed(end = 10.dp).testTag("ahead"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MarketText(
            text = title,
            style = ComposeAppTheme.typography.headline2,
            color = ComposeAppTheme.colors.textPrimary,
            lineHeight = 20,
            modifier = Modifier.weight(1f).padding(end = 10.dp),
        )
        trailing()
        InfoButton(stringResource(Res.string.coin_info_label, title), onInfo)
    }
}

@Composable
internal fun InfoButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    MarketIconButton(
        icon = Res.drawable.ic_market_info,
        label = label,
        tint = ComposeAppTheme.colors.textSecondary,
        size = 44.dp, iconSize = 18.dp,
        onClick = onClick,
        modifier = modifier.testTag("info"),
    )
}

/** A line of a panel: the muted label on the left, the value on the right; a link value gets a chevron. */
@Composable
internal fun FactRow(
    tag: String,
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val colors = ComposeAppTheme.colors
    val valueColor = if (onClick != null) colors.brandDefault else colors.textPrimary
    Row(
        modifier = modifier.fillMaxWidth().height(48.dp).topDivider(colors.borderDivider).testTag(tag)
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(top = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        MarketText(label, ComposeAppTheme.typography.subhead2, colors.textSecondary, 17, Modifier.weight(1f))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            MarketText(
                value, ComposeAppTheme.typography.subhead1, valueColor, 17,
                Modifier.widthIn(max = 180.dp).testTag("$tag:value"), textAlign = TextAlign.End,
            )
            if (onClick != null) MarketIcon(Res.drawable.ic_market_chevron_right, colors.brandDefault, 15.dp)
        }
    }
}
