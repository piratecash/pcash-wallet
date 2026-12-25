package cash.p.terminal.modules.coin.page

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.modules.market.home.GAP
import cash.p.terminal.modules.market.home.LoadStatus
import cash.p.terminal.modules.market.home.LoadingBox
import cash.p.terminal.modules.market.home.MarketIconButton
import cash.p.terminal.modules.market.home.MarketText
import cash.p.terminal.modules.market.home.PillSegments
import cash.p.terminal.modules.market.home.Sparkline
import cash.p.terminal.modules.market.home.Trend
import cash.p.terminal.modules.market.home.color
import cash.p.terminal.modules.market.home.segmentRes
import cash.p.terminal.modules.market.home.topDivider
import cash.p.terminal.ui_compose.components.HSCircularProgressIndicator
import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.resources.Button_Retry
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.coin_ath_label
import cash.p.terminal.resources.coin_atl_label
import cash.p.terminal.resources.coin_circulating
import cash.p.terminal.resources.coin_fdv
import cash.p.terminal.resources.coin_history_title
import cash.p.terminal.resources.coin_max_supply
import cash.p.terminal.resources.coin_no_data
import cash.p.terminal.resources.coin_open_price_chart
import cash.p.terminal.resources.coin_pair_add
import cash.p.terminal.resources.coin_pair_column
import cash.p.terminal.resources.coin_pairs_title
import cash.p.terminal.resources.coin_period_month_short
import cash.p.terminal.resources.coin_range_high
import cash.p.terminal.resources.coin_range_low
import cash.p.terminal.resources.coin_range_title
import cash.p.terminal.resources.coin_rank_by_cap
import cash.p.terminal.resources.coin_supply_of_max
import cash.p.terminal.resources.coin_supply_of_total
import cash.p.terminal.resources.coin_supply_title
import cash.p.terminal.resources.coin_total_supply
import cash.p.terminal.resources.ic_market_circle_plus
import cash.p.terminal.resources.ic_market_maximize
import cash.p.terminal.resources.market_period_day
import cash.p.terminal.resources.market_period_week
import cash.p.terminal.resources.market_sort_cap
import cash.p.terminal.resources.market_volume_caption
import cash.p.terminal.ui_compose.components.ButtonSecondaryDefault
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import io.horizontalsystems.core.helpers.DateHelper
import org.jetbrains.compose.resources.stringResource

/** The blocks of the "Analytics" tab; each one has a note behind its info button. */
enum class AnalyticsHelp { Price, Pairs, History, Market, Supply }

@Composable
internal fun ColumnScope.AnalyticsTab(state: CoinPageState, actions: CoinPageActions) {
    val analytics = state.analytics ?: return LoadingBox()
    Column(
        modifier = Modifier.fillMaxWidth().testTag("analytics").padding(top = 9.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RangePanel(analytics.range, actions)
        PairsPanel(state, analytics.pairs, actions)
        HistoryPanel(analytics, actions)
        CapitalizationPanel(state, analytics, actions)
        SupplyPanel(state, analytics.supply, actions)
    }
}

@Composable
private fun RangePanel(range: PriceRange, actions: CoinPageActions) {
    val openChart = { actions.onOpenChart(null, range.period) }
    Panel("arange") {
        TabPanelHead(stringResource(Res.string.coin_range_title),
            { actions.onOpenAnalyticsHelp(AnalyticsHelp.Price) }) {
            MarketIconButton(
                icon = Res.drawable.ic_market_maximize,
                label = stringResource(Res.string.coin_open_price_chart),
                tint = ComposeAppTheme.colors.textSecondary,
                size = 44.dp, iconSize = 18.dp,
                onClick = openChart,
                modifier = Modifier.testTag("aopen"),
            )
        }
        when (range.status) {
            LoadStatus.Content -> RangePlot(range, openChart)
            LoadStatus.Loading -> Box(Modifier.fillMaxWidth().height(143.dp),
                Alignment.Center) { HSCircularProgressIndicator() }
            LoadStatus.Error -> RangeError(actions.onRetry)
        }
        PeriodBar(range.period, actions.onSelectAnalysisPeriod)
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
private fun RangeError(onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().height(143.dp).testTag("arangeError"),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        MarketText(
            stringResource(Res.string.coin_no_data), ComposeAppTheme.typography.subhead2,
            ComposeAppTheme.colors.textSecondary, 18,
        )
        ButtonSecondaryDefault(stringResource(Res.string.Button_Retry), onRetry)
    }
}

@Composable
private fun RangePlot(range: PriceRange, onClick: () -> Unit) {
    val trend = range.trend
    val isUp = trend.size < 2 || trend.last() >= trend.first()
    val tint = if (isUp) ComposeAppTheme.colors.statusSuccess else ComposeAppTheme.colors.statusError
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).testTag("aplot")) {
        Spacer(Modifier.height(2.dp))
        Sparkline(trend, Trend.Neutral, Modifier.fillMaxWidth().height(70.dp).testTag("atrend"), hasEndDot = true)
        Spacer(Modifier.height(7.dp))
        Row(Modifier.fillMaxWidth().testTag("alowhigh"), horizontalArrangement = Arrangement.SpaceBetween) {
            RangeEdge(stringResource(Res.string.coin_range_low), range.low, Alignment.Start)
            RangeEdge(stringResource(Res.string.coin_range_high), range.high, Alignment.End)
        }
        Spacer(Modifier.height(12.dp))
        RangeMeter(range.position ?: 0f, tint, hasPin = range.position != null)
        Spacer(Modifier.height(10.dp))
    }
}

@Composable
private fun RangeEdge(label: String, value: String, alignment: Alignment.Horizontal) {
    Column(horizontalAlignment = alignment, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        MarketText(label, ComposeAppTheme.typography.caption, ComposeAppTheme.colors.textSecondary, 18)
        MarketText(value, ComposeAppTheme.typography.subhead1, ComposeAppTheme.colors.textPrimary, 17)
    }
}

/** A thin track filled up to [fraction]; the pin marks a position and is ringed with the panel colour. */
@Composable
private fun RangeMeter(fraction: Float, fill: Color, hasPin: Boolean, modifier: Modifier = Modifier) {
    val colors = ComposeAppTheme.colors
    Canvas(modifier.fillMaxWidth().height(5.dp).testTag("ameter")) {
        val radius = CornerRadius(size.height)
        drawRoundRect(colors.borderDivider, size = size, cornerRadius = radius)
        drawRoundRect(fill, size = Size(size.width * fraction, size.height), cornerRadius = radius)
        if (hasPin) {
            val center = Offset(size.width * fraction, size.height / 2)
            drawCircle(colors.surfacePrimary, 7.5.dp.toPx(), center)
            drawCircle(colors.textPrimary, 5.5.dp.toPx(), center)
        }
    }
}

@Composable
private fun PeriodBar(selected: ChartPeriod, onSelect: (ChartPeriod) -> Unit) {
    PillSegments(
        options = ChartPeriod.entries,
        selected = selected,
        label = { stringResource(it.segmentRes()) },
        onSelect = onSelect,
        itemTag = { "atime" },
        modifier = Modifier.fillMaxWidth().bleed(6.dp, 6.dp).testTag("atimebar"),
    )
}

@Composable
private fun PairsPanel(state: CoinPageState, pairs: List<PairDynamics>, actions: CoinPageActions) {
    Panel("apairs") {
        TabPanelHead(stringResource(Res.string.coin_pairs_title),
            { actions.onOpenAnalyticsHelp(AnalyticsHelp.Pairs) }) {
            MarketIconButton(
                icon = Res.drawable.ic_market_circle_plus,
                label = stringResource(Res.string.coin_pair_add),
                tint = ComposeAppTheme.colors.brandDefault,
                size = 44.dp, iconSize = 20.dp,
                onClick = actions.onCompare,
                modifier = Modifier.testTag("aadd"),
            )
        }
        PairColumns(stringResource(Res.string.coin_pair_column))
        pairs.forEach { PairRow(state, it, actions) }
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun PairColumns(first: String) {
    val titles = listOf(
        stringResource(Res.string.market_period_day), stringResource(Res.string.market_period_week),
        stringResource(Res.string.coin_period_month_short),
    )
    Row(
        Modifier.fillMaxWidth().testTag("apairHead").padding(bottom = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        PairHeadCell(first, 1.55f, TextAlign.Start)
        titles.forEach { PairHeadCell(it, 1f, TextAlign.End) }
    }
}

@Composable
private fun RowScope.PairHeadCell(text: String, weight: Float, align: TextAlign) {
    MarketText(
        text, ComposeAppTheme.typography.caption, ComposeAppTheme.colors.textSecondary, 16,
        Modifier.weight(weight), textAlign = align,
    )
}

@Composable
private fun PairRow(state: CoinPageState, pair: PairDynamics, actions: CoinPageActions) {
    val colors = ComposeAppTheme.colors
    val isAdded = pair.coinId != null && pair.coinId == state.key.coinB
    Row(
        Modifier.fillMaxWidth().height(49.dp).topDivider(colors.borderDivider).padding(top = 1.dp).testTag("apair"),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            Modifier.weight(1.55f).fillMaxSize().testTag("apairName")
                .clickable { actions.onOpenChart(pair.coinId, state.key.analysisPeriod) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MarketText(
                state.coin.symbol, ComposeAppTheme.typography.captionSB,
                if (isAdded) colors.brandDefault else colors.textPrimary, 16,
            )
            MarketText("/${pair.quote}", ComposeAppTheme.typography.caption, colors.textSecondary, 16)
        }
        PAIR_PERIODS.forEach { period ->
            val cell = pair.changes[period] ?: ChangeCell(GAP, Trend.Neutral)
            Box(
                Modifier.weight(1f).fillMaxSize().testTag("apct").clickable { actions.onOpenChart(pair.coinId,
                    period) },
                contentAlignment = Alignment.CenterEnd,
            ) {
                MarketText(cell.text, ComposeAppTheme.typography.captionSB, cell.trend.color(), 16,
                    textAlign = TextAlign.End)
            }
        }
    }
}

@Composable
private fun HistoryPanel(analytics: CoinAnalytics, actions: CoinPageActions) {
    Panel("ahistory") {
        TabPanelHead(stringResource(Res.string.coin_history_title),
            { actions.onOpenAnalyticsHelp(AnalyticsHelp.History) })
        ExtremeRow("aath", stringResource(Res.string.coin_ath_label), analytics.ath)
        ExtremeRow("aatl", stringResource(Res.string.coin_atl_label), analytics.atl)
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun ExtremeRow(tag: String, title: String, extreme: ExtremePrice) {
    val colors = ComposeAppTheme.colors
    Row(
        Modifier.fillMaxWidth().height(65.dp).topDivider(colors.borderDivider).padding(top = 1.dp).testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f).testTag("$tag:left"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            MarketText(title, ComposeAppTheme.typography.subhead1, colors.textPrimary, 17)
            MarketText(
                extreme.dateMs?.let { DateHelper.formatEpochSeconds(it / 1000, "d MMM yyyy") } ?: GAP,
                ComposeAppTheme.typography.subhead2, colors.textSecondary, 18, Modifier.testTag("$tag:date"),
            )
        }
        Column(
            Modifier.testTag("$tag:right"),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            MarketText(extreme.price, ComposeAppTheme.typography.subhead1, colors.textPrimary, 17,
                textAlign = TextAlign.End)
            MarketText(
                extreme.distance.text, ComposeAppTheme.typography.subhead1, extreme.distance.trend.color(), 17,
                Modifier.testTag("$tag:distance"), textAlign = TextAlign.End,
            )
        }
    }
}

@Composable
private fun CapitalizationPanel(state: CoinPageState, analytics: CoinAnalytics, actions: CoinPageActions) {
    val facts = state.facts
    Panel("acap") {
        TabPanelHead(stringResource(Res.string.market_sort_cap), { actions.onOpenAnalyticsHelp(AnalyticsHelp.Market) })
        BigValue(facts.marketCap, "acapValue")
        Spacer(Modifier.height(12.dp))
        FactRow(
            "arank", stringResource(Res.string.coin_rank_by_cap), facts.rank?.let { "#$it" } ?: GAP,
            onClick = { actions.onOpenRankChart(state.key.analysisPeriod) },
        )
        FactRow(
            "avenues", stringResource(Res.string.market_volume_caption), facts.volume24h,
                onClick = actions.onOpenMarkets,
        )
        FactRow("afdv", stringResource(Res.string.coin_fdv), analytics.fullyDilutedValuation)
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun BigValue(text: String, tag: String) {
    MarketText(
        text, ComposeAppTheme.typography.headline1, ComposeAppTheme.colors.textPrimary, 28,
        Modifier.fillMaxWidth().testTag(tag),
    )
}

@Composable
private fun SupplyPanel(state: CoinPageState, supply: CoinSupply, actions: CoinPageActions) {
    val colors = ComposeAppTheme.colors
    Panel("asupply") {
        TabPanelHead(
            stringResource(Res.string.coin_supply_title, state.coin.symbol),
            { actions.onOpenAnalyticsHelp(AnalyticsHelp.Supply) },
        )
        Row(Modifier.fillMaxWidth().testTag("acirculating"), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            MarketText(
                supply.circulating, ComposeAppTheme.typography.headline1, colors.textPrimary, 28,
                Modifier.alignBy(LastBaseline),
            )
            MarketText(
                stringResource(Res.string.coin_circulating), ComposeAppTheme.typography.subhead2,
                colors.textSecondary, 18, Modifier.alignBy(LastBaseline),
            )
        }
        Spacer(Modifier.height(12.dp))
        RangeMeter(supply.fraction ?: 0f, colors.brandDefault, hasPin = false)
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth().testTag("afraction"), horizontalArrangement = Arrangement.SpaceBetween) {
            MarketText(
                stringResource(supplyBasisLabel(supply.basis)),
                ComposeAppTheme.typography.subhead2, colors.textSecondary, 17, Modifier.weight(1f),
            )
            MarketText(supply.share, ComposeAppTheme.typography.subhead1, colors.brandDefault, 17)
        }
        Spacer(Modifier.height(14.dp))
        FactRow("atotal", stringResource(Res.string.coin_total_supply), supply.total)
        FactRow("amax", stringResource(Res.string.coin_max_supply), supply.max)
        Spacer(Modifier.height(4.dp))
    }
}

@Preview
@Composable
private fun CoinAnalyticsTabPreview() {
    ComposeAppTheme {
        Column(Modifier.fillMaxSize().background(ComposeAppTheme.colors.backgroundBase)) {
            AnalyticsTab(CoinTabSamples.analytics, CoinPageActions())
        }
    }
}

@Preview
@Composable
private fun CoinAnalyticsTabFailedPreview() {
    ComposeAppTheme {
        Column(Modifier.fillMaxSize().background(ComposeAppTheme.colors.backgroundBase)) {
            AnalyticsTab(CoinTabSamples.analyticsFailed, CoinPageActions())
        }
    }
}

private fun supplyBasisLabel(basis: SupplyBasis?) =
    if (basis == SupplyBasis.Total) Res.string.coin_supply_of_total else Res.string.coin_supply_of_max
