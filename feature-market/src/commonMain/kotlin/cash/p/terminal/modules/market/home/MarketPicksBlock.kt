package cash.p.terminal.modules.market.home

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.SyncError
import cash.p.terminal.resources.ic_market_chevron_down
import cash.p.terminal.resources.ic_market_chevron_left
import cash.p.terminal.resources.ic_market_chevron_right
import cash.p.terminal.resources.img_pcash_wordmark
import cash.p.terminal.resources.market_all
import cash.p.terminal.resources.market_all_count
import cash.p.terminal.resources.market_dynamics_period
import cash.p.terminal.resources.market_next_coins
import cash.p.terminal.resources.market_not_found
import cash.p.terminal.resources.market_previous_coins
import cash.p.terminal.resources.market_volume_caption
import cash.p.terminal.ui_compose.components.HSCircularProgressIndicator
import cash.p.terminal.ui_compose.components.HsImageCircle
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private val CardGap = 8.dp
private const val VISIBLE_CARDS = 3
private const val LONG_VALUE_LENGTH = 10
private const val UNSELECTED_LOGO_ALPHA = 0.65f

@Composable
fun MarketPicksBlock(state: MarketHomeState, actions: MarketHomeActions, modifier: Modifier = Modifier) {
    val cardsState = rememberLazyListState()
    Column(modifier.testTag("featured")) {
        PickSelector(state.pick, actions.onSelectPick)
        Spacer(Modifier.height(6.dp))
        val openPeriod = pickPeriod(state.pick, state.period)
        PickCards(state.picks, cardsState, { actions.onOpenCoin(it, openPeriod) }, actions.onRefresh)
        PickCaption(state, cardsState, actions)
    }
}

@Composable
private fun PickSelector(selected: PickKind, onSelect: (PickKind) -> Unit) {
    val bounds = rememberItemBounds(PickKind.entries.size)
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).slidingPill(bounds.getOrNull(selected.ordinal)),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        PickKind.entries.forEachIndexed { index, kind ->
            val area = Modifier.testTag("pick").height(44.dp).itemBounds(bounds, index)
            PillTouchArea({ onSelect(kind) }, area) { ripple ->
                PickPill(kind, kind == selected, Modifier.clip(CircleShape).then(ripple))
            }
        }
    }
}

@Composable
private fun PickPill(kind: PickKind, isSelected: Boolean, modifier: Modifier = Modifier) {
    val color = selectionTint(isSelected)
    Row(
        modifier = modifier
            .testTag("pill")
            .height(32.dp)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (kind == PickKind.PCash) {
            Wordmark(isSelected)
        } else {
            MarketText(
                text = stringResource(kind.labelRes()),
                style = ComposeAppTheme.typography.subhead1,
                color = color,
                lineHeight = 17,
            )
        }
    }
}

/** The two-tone logo is light; Modulate darkens it for the light theme. */
@Composable
private fun Wordmark(isSelected: Boolean) {
    Image(
        painter = painterResource(Res.drawable.img_pcash_wordmark),
        contentDescription = stringResource(PickKind.PCash.labelRes()),
        modifier = Modifier.testTag("wordmark").size(68.dp, 16.dp),
        alpha = animateFloatAsState(if (isSelected) 1f else UNSELECTED_LOGO_ALPHA, selectionMotion(), label = "logo")
            .value,
        colorFilter = ColorFilter.tint(ComposeAppTheme.colors.textPrimary, BlendMode.Modulate),
    )
}

@Composable
private fun PickCards(picks: PicksState, listState: LazyListState, onOpenCoin: (String) -> Unit, onRetry: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        val cardWidth = (maxWidth - CardGap * (VISIBLE_CARDS - 1)) / VISIBLE_CARDS
        val items = picks.items
        val cardHeight = if (items.isNotEmpty() && items.all { it.isLongValue() }) 112.7.dp else 115.2.dp
        LazyRow(
            state = listState,
            horizontalArrangement = Arrangement.spacedBy(CardGap),
            modifier = Modifier.testTag("cards"),
        ) {
            if (items.isEmpty() && picks.status != LoadStatus.Error) {
                item { PlaceholderCard(maxWidth, cardHeight, picks.status, onRetry) }
            } else if (items.isEmpty()) {
                items(VISIBLE_CARDS) { PlaceholderCard(cardWidth, cardHeight, picks.status, onRetry) }
            }
            itemsIndexed(items, key = { _, item -> item.id }) { _, item ->
                PickCard(item, cardWidth, cardHeight) { onOpenCoin(item.id) }
            }
        }
    }
}

private fun PickItem.isLongValue() = primary.length >= LONG_VALUE_LENGTH

@Composable
private fun PickCard(item: PickItem, width: Dp, height: Dp, onClick: () -> Unit) {
    val long = item.isLongValue()
    Box(
        modifier = Modifier
            .testTag("pickCard")
            .size(width, height)
            .clip(RoundedCornerShape(12.dp))
            .background(ComposeAppTheme.colors.surfacePrimary)
            .clickable(onClick = onClick),
    ) {
        Column(Modifier.padding(start = 8.dp, end = 8.dp, top = 8.dp)) {
            Row(
                modifier = Modifier.testTag("pickTicker").fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                HsImageCircle(modifier = Modifier.size(21.dp), url = item.imageUrl)
                MarketText(
                    text = item.symbol,
                    style = ComposeAppTheme.typography.subhead1,
                    color = ComposeAppTheme.colors.textPrimary,
                    lineHeight = 21,
                )
            }
            Spacer(Modifier.height(8.dp))
            MarketText(
                text = item.primary,
                style = if (long) ComposeAppTheme.typography.caption else ComposeAppTheme.typography.subhead1,
                color = ComposeAppTheme.colors.textPrimary,
                lineHeight = if (long) 16 else 18,
                modifier = Modifier.testTag("pickValue").fillMaxWidth(),
            )
            MarketText(
                text = item.change,
                style = ComposeAppTheme.typography.caption,
                color = item.trend.color(),
                lineHeight = 17,
                modifier = Modifier.testTag("pickChange").fillMaxWidth(),
            )
        }
        Sparkline(
            item.sparkline,
            item.trend,
            Modifier.testTag("pickSpark").align(Alignment.BottomStart).fillMaxWidth().height(36.dp),
        )
    }
}

@Composable
private fun PlaceholderCard(width: Dp, height: Dp, status: LoadStatus, onRetry: () -> Unit) {
    Box(
        modifier = Modifier
            .size(width, height)
            .clip(RoundedCornerShape(12.dp))
            .background(ComposeAppTheme.colors.surfacePrimary)
            .clickable(enabled = status == LoadStatus.Error, onClick = onRetry),
        contentAlignment = Alignment.Center,
    ) {
        val text = when (status) {
            LoadStatus.Loading -> null
            LoadStatus.Content -> Res.string.market_not_found
            LoadStatus.Error -> Res.string.SyncError
        }
        if (text == null) {
            HSCircularProgressIndicator()
        } else {
            MarketText(
                text = stringResource(text),
                style = ComposeAppTheme.typography.caption,
                color = ComposeAppTheme.colors.textSecondary,
                lineHeight = 16,
                modifier = Modifier.padding(8.dp),
                maxLines = 3,
            )
        }
    }
}

@Composable
private fun PickCaption(state: MarketHomeState, cardsState: LazyListState, actions: MarketHomeActions) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(44.dp).testTag("caption"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            when (state.pick) {
                PickKind.PCash -> CaptionButton(
                    text = stringResource(
                        Res.string.market_dynamics_period, stringResource(state.period.labelRes())
                    ),
                    tag = "periods",
                    onClick = actions.onOpenPeriods,
                )

                PickKind.Volume -> MarketText(
                    text = stringResource(Res.string.market_volume_caption),
                    style = ComposeAppTheme.typography.caption,
                    color = ComposeAppTheme.colors.textSecondary,
                    lineHeight = 16,
                )

                PickKind.Gainers, PickKind.Losers -> {
                    CaptionButton(
                        text = state.rankLimit.label(),
                        tag = "limit",
                        onClick = actions.onOpenRankLimit,
                    )
                    Spacer(Modifier.width(12.dp))
                    CaptionButton(
                        text = stringResource(state.period.labelRes()),
                        tag = "periods",
                        onClick = actions.onOpenPeriods,
                    )
                }
            }
        }
        if (state.pick == PickKind.PCash) PickRail(cardsState)
        AllLink(state, actions.onOpenAll)
    }
}

@Composable
private fun CaptionButton(text: String, tag: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier.testTag(tag).height(44.dp).textActionClickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        MarketText(
            text = text,
            style = ComposeAppTheme.typography.caption,
            color = ComposeAppTheme.colors.textSecondary,
            lineHeight = 16,
        )
        MarketIcon(Res.drawable.ic_market_chevron_down, ComposeAppTheme.colors.textSecondary, 16.dp)
    }
}

@Composable
private fun PickRail(listState: LazyListState) {
    val scope = rememberCoroutineScope()
    Row(Modifier.testTag("rail")) {
        RailArrow(
            Res.drawable.ic_market_chevron_left, Res.string.market_previous_coins, listState.canScrollBackward,
        ) {
            scope.launch {
                listState.animateScrollToItem((listState.firstVisibleItemIndex - VISIBLE_CARDS).coerceAtLeast(0))
            }
        }
        RailArrow(
            Res.drawable.ic_market_chevron_right, Res.string.market_next_coins, listState.canScrollForward,
        ) {
            scope.launch { listState.animateScrollToItem(listState.firstVisibleItemIndex + VISIBLE_CARDS) }
        }
    }
}

@Composable
private fun RailArrow(icon: DrawableResource, label: StringResource, enabled: Boolean, onClick: () -> Unit) {
    MarketIconButton(
        icon = icon,
        label = stringResource(label),
        tint = ComposeAppTheme.colors.iconSecondary,
        size = 44.dp, iconSize = 18.dp,
        onClick = onClick,
        modifier = Modifier.testTag("railArrow"),
        enabled = enabled,
    )
}

@Composable
private fun AllLink(state: MarketHomeState, onClick: () -> Unit) {
    val text = state.picks.totalCount?.let { stringResource(Res.string.market_all_count, it) }
        ?: stringResource(Res.string.market_all)
    Row(
        modifier = Modifier.testTag("showcase").height(44.dp).textActionClickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        MarketText(text, ComposeAppTheme.typography.caption, ComposeAppTheme.colors.brandDefault, lineHeight = 16)
        MarketIcon(Res.drawable.ic_market_chevron_right, ComposeAppTheme.colors.brandDefault, 16.dp)
    }
}
