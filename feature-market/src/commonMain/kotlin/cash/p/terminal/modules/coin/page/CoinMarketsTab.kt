package cash.p.terminal.modules.coin.page

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.modules.market.home.LoadStatus
import cash.p.terminal.modules.market.home.LoadingBox
import cash.p.terminal.modules.market.home.MarketIcon
import cash.p.terminal.modules.market.home.MarketIconButton
import cash.p.terminal.modules.market.home.MarketText
import cash.p.terminal.modules.market.home.MessageBox
import cash.p.terminal.modules.market.home.PillTouchArea
import cash.p.terminal.modules.market.home.topDivider
import cash.p.terminal.resources.Button_Retry
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.SyncError
import cash.p.terminal.resources.coin_info_label
import cash.p.terminal.resources.coin_markets_configure
import cash.p.terminal.resources.coin_markets_empty
import cash.p.terminal.resources.coin_markets_none
import cash.p.terminal.resources.coin_markets_reset_filters
import cash.p.terminal.resources.coin_markets_title
import cash.p.terminal.resources.coin_quote_all
import cash.p.terminal.resources.coin_quote_others
import cash.p.terminal.resources.ic_market_badge_check
import cash.p.terminal.resources.ic_market_chevron_down
import cash.p.terminal.resources.ic_market_sliders_horizontal
import cash.p.terminal.resources.ic_not_available
import cash.p.terminal.resources.ic_sync_error
import cash.p.terminal.resources.market_show_more
import cash.p.terminal.resources.market_volume_caption
import cash.p.terminal.ui_compose.components.ButtonSecondaryDefault
import cash.p.terminal.ui_compose.components.HsImage
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun ColumnScope.MarketsTab(state: CoinPageState, actions: CoinPageActions) {
    val markets = state.markets ?: return LoadingBox()
    when {
        markets.status == LoadStatus.Loading -> LoadingBox()
        markets.status == LoadStatus.Error ->
            MessageBox(stringResource(Res.string.SyncError), Res.drawable.ic_sync_error) {
                ButtonSecondaryDefault(stringResource(Res.string.Button_Retry), actions.onRetry)
            }

        markets.quotes.isEmpty() ->
            MessageBox(stringResource(Res.string.coin_markets_none), Res.drawable.ic_not_available) {}

        else -> Column(
            modifier = Modifier.fillMaxWidth().testTag("markets").padding(top = 9.dp, bottom = 24.dp),
        ) {
            SummaryPanel(markets, actions)
            Spacer(Modifier.height(8.dp))
            ListBar(markets, actions)
            ListPanel(markets, actions)
        }
    }
}

@Composable
private fun SummaryPanel(markets: CoinMarkets, actions: CoinPageActions) {
    val colors = ComposeAppTheme.colors
    Panel("msummary") {
        Row(Modifier.fillMaxWidth().height(44.dp).bleed(end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            MarketText(
                stringResource(Res.string.market_volume_caption), ComposeAppTheme.typography.subhead2,
                colors.textSecondary, 18, Modifier.weight(1f),
            )
            InfoButton(
                stringResource(Res.string.coin_info_label, stringResource(Res.string.coin_markets_title)),
                actions.onOpenMarketsHelp,
            )
        }
        Row(Modifier.fillMaxWidth().testTag("mtotal"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MarketText(
                markets.volumeFiat, ComposeAppTheme.typography.headline1, colors.textPrimary, 29,
                Modifier.weight(1f).alignBy(LastBaseline).testTag("mtotal:fiat"),
            )
            MarketText(
                markets.volumeCoins, ComposeAppTheme.typography.subhead2, colors.textSecondary, 18,
                Modifier.alignBy(LastBaseline).testTag("mtotal:coins"),
            )
        }
        Spacer(Modifier.height(14.dp))
        QuoteBar(markets.groups)
        QuoteLegend(markets.groups, actions)
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun quoteColors(): List<Color> = with(ComposeAppTheme.colors.portfolioShares) { listOf(this[1], this[0],
    this[2]) }

@Composable
private fun QuoteBar(groups: List<QuoteShare>) {
    val tones = quoteColors()
    Row(
        Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp)).testTag("mbar"),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        groups.forEachIndexed { index, group ->
            Box(
                Modifier.weight(group.fraction.coerceAtLeast(MIN_BAR_WEIGHT)).fillMaxHeight()
                    .background(tones[index % tones.size]),
            )
        }
    }
}

private const val MIN_BAR_WEIGHT = 0.01f

@Composable
private fun QuoteLegend(groups: List<QuoteShare>, actions: CoinPageActions) {
    val tones = quoteColors()
    Row(Modifier.fillMaxWidth().height(44.dp).testTag("mlegend"), horizontalArrangement = Arrangement.SpaceBetween) {
        groups.forEachIndexed { index, group ->
            val accent = if (group.isSelected) ComposeAppTheme.colors.brandDefault else null
            Row(
                Modifier.fillMaxHeight().testTag("mquote").clickable {
                    if (group.quote == null) actions.onOpenQuotes() else actions.onToggleQuote(group.quote)
                },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(Modifier.size(7.dp).background(tones[index % tones.size], CircleShape))
                MarketText(
                    group.quote ?: stringResource(Res.string.coin_quote_others), ComposeAppTheme.typography.caption,
                    accent ?: ComposeAppTheme.colors.textPrimary, 16,
                )
                MarketText(
                    group.share, ComposeAppTheme.typography.caption,
                    accent ?: ComposeAppTheme.colors.textSecondary, 18,
                )
            }
        }
    }
}

@Composable
private fun ListBar(markets: CoinMarkets, actions: CoinPageActions) {
    val colors = ComposeAppTheme.colors
    val settings = markets.settings
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(54.dp).testTag("mbarTools"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MarketText(
            stringResource(Res.string.coin_markets_title), ComposeAppTheme.typography.headline2, colors.textPrimary, 22,
        )
        Spacer(Modifier.width(7.dp))
        MarketText(
            markets.foundCount.toString(), ComposeAppTheme.typography.subhead2, colors.textSecondary, 18,
            Modifier.testTag("mcount"),
        )
        Spacer(Modifier.weight(1f))
        QuotePill(settings.quote, actions.onOpenQuotes)
        Spacer(Modifier.width(3.dp))
        MarketIconButton(
            icon = Res.drawable.ic_market_sliders_horizontal,
            label = stringResource(Res.string.coin_markets_configure),
            tint = if (settings.verifiedOnly || settings.unit != VolumeUnit.Fiat) {
                colors.brandDefault
            } else {
                colors.textSecondary
            },
            size = 44.dp, iconSize = 18.dp,
            onClick = actions.onOpenMarketsSettings,
            modifier = Modifier.testTag("mconfig"),
        )
    }
}

/** A 34 dp pill inside a 44 dp touch area. */
@Composable
private fun QuotePill(quote: String?, onClick: () -> Unit) {
    val colors = ComposeAppTheme.colors
    val tint = if (quote == null) colors.textPrimary else colors.brandDefault
    PillTouchArea(onClick, Modifier.height(44.dp)) { ripple ->
        Row(
            Modifier.height(34.dp).testTag("mquotes").clip(RoundedCornerShape(16.dp))
                .background(if (quote == null) colors.surfacePrimary else colors.brandDefault15)
                .then(ripple)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            MarketText(quote ?: stringResource(Res.string.coin_quote_all), ComposeAppTheme.typography.subhead2, tint,
                17)
            MarketIcon(Res.drawable.ic_market_chevron_down, tint, 15.dp)
        }
    }
}

@Composable
private fun ListPanel(markets: CoinMarkets, actions: CoinPageActions) {
    Panel("mlist") {
        if (markets.rows.isEmpty()) {
            NothingFound(actions)
            return@Panel
        }
        markets.rows.forEachIndexed { index, row -> MarketRowItem(row, index > 0, actions) }
        if (markets.nextPortion > 0) {
            Row(
                Modifier.fillMaxWidth().height(48.dp).topDivider(ComposeAppTheme.colors.borderDivider)
                    .clickable(onClick = actions.onShowMoreMarkets).testTag("mmore"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            ) {
                MarketText(
                    stringResource(Res.string.market_show_more, markets.nextPortion),
                        ComposeAppTheme.typography.subhead1,
                    ComposeAppTheme.colors.brandDefault, 17,
                )
                MarketIcon(Res.drawable.ic_market_chevron_down, ComposeAppTheme.colors.brandDefault, 17.dp)
            }
        }
    }
}

@Composable
private fun NothingFound(actions: CoinPageActions) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 16.dp).testTag("mnone"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MarketText(
            stringResource(Res.string.coin_markets_empty), ComposeAppTheme.typography.caption,
            ComposeAppTheme.colors.textSecondary, 16, textAlign = TextAlign.Center, maxLines = 3,
        )
        ButtonSecondaryDefault(
            stringResource(Res.string.coin_markets_reset_filters),
            { actions.onApplyMarketsSettings(MarketsSettings()) },
        )
    }
}

@Composable
internal fun ExchangeLogo(url: String?, size: Int, modifier: Modifier = Modifier) {
    HsImage(
        url = url,
        modifier = modifier.size(size.dp).clip(RoundedCornerShape(if (size > 32) 12.dp else 8.dp))
            .background(ComposeAppTheme.colors.coinPlaceholder),
    )
}

@Composable
internal fun VerifiedBadge(modifier: Modifier = Modifier) {
    MarketIcon(
        Res.drawable.ic_market_badge_check, ComposeAppTheme.colors.brandDefault, 14.dp, modifier.testTag("mbadge"),
    )
}

@Composable
private fun MarketRowItem(row: CoinMarketRow, hasDivider: Boolean, actions: CoinPageActions) {
    val colors = ComposeAppTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 66.dp).let {
            if (hasDivider) it.topDivider(colors.borderDivider) else it
        }.clickable { actions.onOpenMarket(row) }.padding(vertical = 8.dp).testTag("mrow"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MarketText(
            row.number.toString(), ComposeAppTheme.typography.caption, colors.textSecondary, 16,
            Modifier.width(15.dp).testTag("mindex"), textAlign = TextAlign.Center,
        )
        ExchangeLogo(row.exchangeImageUrl, 32, Modifier.testTag("mlogo"))
        ExchangeTitle(row, Modifier.weight(1f))
        Column(Modifier.widthIn(max = 120.dp).testTag("mnum"), horizontalAlignment = Alignment.End) {
            MarketText(row.volume, ComposeAppTheme.typography.subhead1, colors.textPrimary, 18,
                textAlign = TextAlign.End)
            Spacer(Modifier.height(4.dp))
            MarketText(
                row.secondaryVolume, ComposeAppTheme.typography.caption, colors.textSecondary, 18,
                    textAlign = TextAlign.End,
            )
        }
    }
}

@Composable
private fun ExchangeTitle(row: CoinMarketRow, modifier: Modifier = Modifier) {
    Column(modifier.testTag("mwho"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            MarketText(
                row.exchange, ComposeAppTheme.typography.subhead1, ComposeAppTheme.colors.textPrimary, 18,
                Modifier.weight(1f, fill = false).testTag("mname"), maxLines = 2,
            )
            if (row.isVerified == true) VerifiedBadge()
        }
        MarketText(
            "${row.base}/${row.quote}", ComposeAppTheme.typography.caption, ComposeAppTheme.colors.textSecondary, 18,
            Modifier.testTag("mpair"),
        )
    }
}

@Preview
@Composable
private fun CoinMarketsTabPreview() {
    ComposeAppTheme {
        Column(Modifier.fillMaxSize().background(ComposeAppTheme.colors.backgroundBase)) {
            MarketsTab(CoinTabSamples.markets, CoinPageActions())
        }
    }
}

@Preview
@Composable
private fun CoinMarketsNothingFoundPreview() {
    ComposeAppTheme {
        Column(Modifier.fillMaxSize().background(ComposeAppTheme.colors.backgroundBase)) {
            MarketsTab(CoinTabSamples.marketsNothingFound, CoinPageActions())
        }
    }
}
