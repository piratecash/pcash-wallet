package cash.p.terminal.modules.coin.page

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.modules.market.converter.ConverterUiState
import cash.p.terminal.modules.market.home.GAP
import cash.p.terminal.modules.market.home.LoadingBox
import cash.p.terminal.modules.market.home.MarketIcon
import cash.p.terminal.modules.market.home.MarketIconButton
import cash.p.terminal.modules.market.home.MarketPageColumn
import cash.p.terminal.modules.market.home.MarketText
import cash.p.terminal.modules.market.home.MessageBox
import cash.p.terminal.modules.market.home.UnderlineTabs
import cash.p.terminal.modules.market.home.color
import cash.p.terminal.modules.market.home.labelRes
import cash.p.terminal.modules.market.home.textActionClickable
import cash.p.terminal.resources.Button_Back
import cash.p.terminal.resources.Button_Retry
import cash.p.terminal.resources.Button_Share
import cash.p.terminal.resources.CoinPage_CoinNotFound
import cash.p.terminal.resources.CoinPage_Favorite
import cash.p.terminal.resources.CoinPage_Unfavorite
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.SyncError
import cash.p.terminal.resources.coin_bitcoin_price
import cash.p.terminal.resources.coin_converter_title
import cash.p.terminal.resources.coin_next_by_rank
import cash.p.terminal.resources.coin_pin_price
import cash.p.terminal.resources.coin_previous_by_rank
import cash.p.terminal.resources.coin_tab_analytics
import cash.p.terminal.resources.coin_tab_markets
import cash.p.terminal.resources.coin_tab_overview
import cash.p.terminal.resources.coin_unpin_price
import cash.p.terminal.resources.ic_back
import cash.p.terminal.resources.ic_filled_star_24
import cash.p.terminal.resources.ic_market_calculator
import cash.p.terminal.resources.ic_market_chevron_down
import cash.p.terminal.resources.ic_market_chevron_left
import cash.p.terminal.resources.ic_market_chevron_right
import cash.p.terminal.resources.ic_market_pin
import cash.p.terminal.resources.ic_market_pin_off
import cash.p.terminal.resources.ic_not_available
import cash.p.terminal.resources.ic_share_24px
import cash.p.terminal.resources.ic_star_24
import cash.p.terminal.resources.ic_sync_error
import cash.p.terminal.ui_compose.components.ButtonSecondaryDefault
import cash.p.terminal.ui_compose.components.HsImageCircle
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** The scroll position after which the price leaves the page and the top bar takes it over. */
private const val PRICE_PIN_OFFSET_DP = 86

private val TAB_ORDER = CoinPageTab.entries

private fun CoinPageTab.title(): StringResource = when (this) {
    CoinPageTab.Overview -> Res.string.coin_tab_overview
    CoinPageTab.Analytics -> Res.string.coin_tab_analytics
    CoinPageTab.Markets -> Res.string.coin_tab_markets
}

/**
 * The coin page. [tabContent] draws the "Analytics" and "Markets" tabs inside the common scroll; the "Overview" tab
 * is drawn here.
 */
@Composable
fun CoinPageScreen(
    state: CoinPageState,
    converter: ConverterUiState?,
    ui: CoinPageUi,
    texts: CoinPageTexts,
    actions: CoinPageActions,
    modifier: Modifier = Modifier,
    tabContent: @Composable ColumnScope.(CoinPageTab) -> Unit = {},
) {
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(ui.isTopRequested) {
        if (!ui.isTopRequested) return@LaunchedEffect
        scroll.scrollTo(0)
        ui.onTopShown()
    }
    val pinOffset = with(LocalDensity.current) { PRICE_PIN_OFFSET_DP.dp.toPx() }
    val isPriceScrolledAway by remember(scroll, pinOffset) { derivedStateOf { scroll.value > pinOffset } }
    MarketPageColumn(modifier) {
        CoinTopBar(
            state = state,
            ui = ui,
            isPriceShown = ui.isPriceCompact && isPriceScrolledAway && !ui.isExpanded,
            hasConverter = converter != null,
            actions = actions,
            onTitleClick = { scope.launch { scroll.animateScrollTo(0) } },
        )
        UnderlineTabs(
            titles = TAB_ORDER.map { stringResource(it.title()) },
            selectedIndex = TAB_ORDER.indexOf(state.key.tab),
            onSelect = { actions.onSelectTab(TAB_ORDER[it]) },
        )
        when (state.coin.status) {
            CoinStatus.Content -> Column(Modifier.weight(1f).verticalScroll(scroll)) {
                CoinPageBody(state, converter, ui, texts, actions, tabContent)
            }

            CoinStatus.Loading -> LoadingBox()
            CoinStatus.NotFound -> MessageBox(
                stringResource(Res.string.CoinPage_CoinNotFound, state.coin.id), Res.drawable.ic_not_available,
            ) {}

            CoinStatus.Error -> MessageBox(stringResource(Res.string.SyncError), Res.drawable.ic_sync_error) {
                ButtonSecondaryDefault(stringResource(Res.string.Button_Retry), actions.onRetry)
            }
        }
    }
}

@Composable
private fun ColumnScope.CoinPageBody(
    state: CoinPageState,
    converter: ConverterUiState?,
    ui: CoinPageUi,
    texts: CoinPageTexts,
    actions: CoinPageActions,
    tabContent: @Composable ColumnScope.(CoinPageTab) -> Unit,
) {
    val isOverview = state.key.tab == CoinPageTab.Overview
    if (!ui.isExpanded) {
        CoinIdentityRow(state, isOverview, actions)
        CoinValueBox(state, isOverview)
    }
    if (isOverview) {
        CoinChartBlock(state, ui, actions, texts)
        CoinOverviewBlocks(state, converter, ui, texts, actions)
    } else {
        tabContent(state.key.tab)
    }
}

@Composable
private fun CoinTopBar(
    state: CoinPageState,
    ui: CoinPageUi,
    isPriceShown: Boolean,
    hasConverter: Boolean,
    actions: CoinPageActions,
    onTitleClick: () -> Unit,
) {
    val colors = ComposeAppTheme.colors
    Row(Modifier.fillMaxWidth().height(62.dp).testTag("top"), verticalAlignment = Alignment.CenterVertically) {
        MarketIconButton(
            icon = Res.drawable.ic_back,
            label = stringResource(Res.string.Button_Back),
            tint = colors.brandDefault,
            size = 48.dp, iconSize = 24.dp,
            onClick = actions.onBack,
            modifier = Modifier.padding(start = 2.dp).testTag("back"),
        )
        Column(
            modifier = Modifier.testTag("otop").height(44.dp).textActionClickable(onClick = onTitleClick),
            verticalArrangement = Arrangement.Center,
        ) {
            if (isPriceShown) {
                MarketText(state.coin.symbol, ComposeAppTheme.typography.headline2, colors.textPrimary, 20)
                MarketText(state.coin.price, ComposeAppTheme.typography.caption, colors.textPrimary, 16)
            } else {
                MarketText(
                    state.coin.symbol, ComposeAppTheme.typography.title3, colors.textPrimary, 32,
                    modifier = Modifier.testTag("title"),
                )
            }
        }
        Spacer(Modifier.weight(1f))
        if (state.key.tab == CoinPageTab.Overview && !ui.isExpanded) {
            PinButton(ui)
        } else if (hasConverter) {
            ConverterButton(ui, actions)
        }
        MarketIconButton(
            icon = Res.drawable.ic_share_24px,
            label = stringResource(Res.string.Button_Share),
            tint = colors.iconSecondary,
            size = 48.dp, iconSize = 24.dp,
            onClick = actions.onShare,
            modifier = Modifier.testTag("share"),
        )
        val isFavorite = state.coin.isFavorite
        // A coin that did not load cannot become a favourite; an existing one can still be removed.
        actions.onToggleFavorite?.takeIf { isFavorite || state.coin.status == CoinStatus.Content }?.let { onToggle ->
            MarketIconButton(
                icon = if (isFavorite) Res.drawable.ic_filled_star_24 else Res.drawable.ic_star_24,
                label = stringResource(
                    if (isFavorite) Res.string.CoinPage_Unfavorite else Res.string.CoinPage_Favorite,
                ),
                tint = if (isFavorite) colors.brandDefault else colors.iconSecondary,
                size = 48.dp, iconSize = 24.dp,
                onClick = onToggle,
                modifier = Modifier.padding(end = 6.dp).testTag("fav"),
            )
        }
    }
}

@Composable
private fun ConverterButton(ui: CoinPageUi, actions: CoinPageActions) {
    MarketIconButton(
        icon = Res.drawable.ic_market_calculator,
        label = stringResource(Res.string.coin_converter_title),
        tint = ComposeAppTheme.colors.iconSecondary,
        size = 48.dp, iconSize = 21.dp,
        onClick = {
            actions.onSelectTab(CoinPageTab.Overview)
            ui.requestConverter()
        },
        modifier = Modifier.testTag("toConverter"),
    )
}

@Composable
private fun PinButton(ui: CoinPageUi) {
    val isPinned = ui.isPriceCompact
    MarketIconButton(
        icon = if (isPinned) Res.drawable.ic_market_pin else Res.drawable.ic_market_pin_off,
        label = stringResource(if (isPinned) Res.string.coin_unpin_price else Res.string.coin_pin_price),
        tint = if (isPinned) ComposeAppTheme.colors.brandDefault else ComposeAppTheme.colors.iconSecondary,
        size = 48.dp, iconSize = 21.dp,
        onClick = { ui.isPriceCompact = !ui.isPriceCompact },
        modifier = Modifier.testTag("opin"),
    )
}

@Composable
private fun CoinIdentityRow(state: CoinPageState, isOverview: Boolean, actions: CoinPageActions) {
    val colors = ComposeAppTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth().height(if (isOverview) 52.dp else 46.dp).testTag("identity")
            .padding(start = 12.dp, top = 12.dp, end = if (isOverview) 5.dp else 12.dp),
        horizontalArrangement = Arrangement.spacedBy(if (isOverview) 2.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoinAvatar(state.coin.imageUrl, 32)
        MarketText(
            text = state.coin.name ?: state.coin.symbol,
            style = ComposeAppTheme.typography.body,
            color = colors.textSecondary,
            lineHeight = 21,
            modifier = Modifier.weight(1f).padding(start = if (isOverview) 7.dp else 0.dp).testTag("name"),
        )
        if (isOverview) {
            NeighborButton(
                state.previousCoinId, Res.drawable.ic_market_chevron_left, Res.string.coin_previous_by_rank,
                actions.onOpenCoin, "ostep:-1",
            )
        }
        RankButton(state.coin.rank, isOverview, actions.onOpenRankList)
        if (isOverview) {
            NeighborButton(
                state.nextCoinId, Res.drawable.ic_market_chevron_right, Res.string.coin_next_by_rank,
                actions.onOpenCoin, "ostep:1",
            )
        }
    }
}

@Composable
private fun NeighborButton(
    id: String?,
    icon: DrawableResource,
    label: StringResource,
    onOpen: (String) -> Unit,
    tag: String,
) {
    MarketIconButton(
        icon = icon,
        label = stringResource(label),
        tint = ComposeAppTheme.colors.textPrimary,
        size = 37.dp, height = 40.dp, iconSize = 18.dp,
        enabled = id != null,
        onClick = { id?.let(onOpen) },
        modifier = Modifier.testTag(tag),
    )
}

@Composable
private fun RankButton(rank: Int?, isOverview: Boolean, onClick: () -> Unit) {
    val colors = ComposeAppTheme.colors
    Row(
        modifier = Modifier.testTag("neighbors").height(34.dp).textActionClickable(onClick = onClick)
            .padding(horizontal = if (isOverview) 3.dp else 0.dp),
        horizontalArrangement = Arrangement.spacedBy(if (isOverview) 0.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MarketText(
            text = rank?.let { "#$it" } ?: GAP,
            style = if (isOverview) ComposeAppTheme.typography.subhead1 else ComposeAppTheme.typography.subhead2,
            color = if (isOverview) colors.brandDefault else colors.textSecondary,
            lineHeight = 18,
        )
        MarketIcon(
            Res.drawable.ic_market_chevron_down,
            if (isOverview) colors.brandDefault else colors.textSecondary,
            if (isOverview) 13.dp else 18.dp,
        )
    }
}

@Composable
private fun CoinValueBox(state: CoinPageState, isOverview: Boolean) {
    val colors = ComposeAppTheme.colors
    Column(Modifier.fillMaxWidth().testTag("valuebox").padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 6.dp)) {
        Row(Modifier.fillMaxWidth().height(37.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MarketText(
                text = state.coin.price,
                style = ComposeAppTheme.typography.title3,
                color = colors.textPrimary,
                lineHeight = 37,
                modifier = Modifier.alignBy(LastBaseline).testTag("price"),
            )
            MarketText(
                text = state.coin.change.text,
                style = ComposeAppTheme.typography.headline2,
                color = state.coin.change.trend.color(),
                lineHeight = 21,
                modifier = Modifier.alignBy(LastBaseline).testTag("change"),
            )
            MarketText(
                text = stringResource(state.key.headerPeriod.labelRes()),
                style = ComposeAppTheme.typography.subhead2,
                color = colors.textSecondary,
                lineHeight = 17,
                modifier = Modifier.alignBy(LastBaseline).testTag("periodLabel"),
            )
        }
        val bitcoin = state.bitcoinPrice
        if (isOverview && bitcoin != null) {
            Spacer(Modifier.height(2.dp))
            MarketText(
                text = stringResource(Res.string.coin_bitcoin_price, bitcoin.btc, bitcoin.satoshi),
                style = ComposeAppTheme.typography.subhead2,
                color = colors.textSecondary,
                lineHeight = 18,
                modifier = Modifier.testTag("bitcoinPrice"),
            )
        }
    }
}

@Composable
internal fun CoinAvatar(imageUrl: String?, size: Int, modifier: Modifier = Modifier) {
    HsImageCircle(
        modifier = modifier.size(size.dp).background(ComposeAppTheme.colors.coinPlaceholder, CircleShape),
        url = imageUrl,
    )
}

@Preview
@Composable
private fun CoinPageScreenPreview() {
    ComposeAppTheme {
        CoinPageScreen(CoinPageSamples.bitcoin, null, CoinPageUi(), CoinPageSamples.texts, CoinPageActions())
    }
}
