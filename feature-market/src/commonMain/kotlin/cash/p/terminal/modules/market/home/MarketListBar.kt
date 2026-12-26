package cash.p.terminal.modules.market.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import cash.p.terminal.modules.market.MarketModule.Tab
import cash.p.terminal.modules.market.finance.FinanceTab
import cash.p.terminal.modules.market.settings.MarketMetric
import cash.p.terminal.resources.Market_Tab_Watchlist
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ic_market_chevron_down
import cash.p.terminal.resources.ic_market_chevron_right
import cash.p.terminal.resources.ic_market_sliders_vertical
import cash.p.terminal.resources.ic_sort_h2l_20
import cash.p.terminal.resources.ic_sort_l2h_20
import cash.p.terminal.resources.market_configure_metrics
import cash.p.terminal.resources.market_metric_header_price
import cash.p.terminal.resources.market_sort_cap
import cash.p.terminal.resources.market_sort_change
import cash.p.terminal.resources.market_sort_price
import cash.p.terminal.resources.market_sort_volume
import cash.p.terminal.resources.market_tab_all_coins
import cash.p.terminal.resources.market_tab_wallet
import cash.p.terminal.resources.market_wallet_assets
import cash.p.terminal.resources.market_wallet_by_query
import cash.p.terminal.resources.market_wallet_portfolio
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.stringResource

private val TabTitles = mapOf(
    Tab.Coins to Res.string.market_tab_all_coins,
    Tab.Watchlist to Res.string.Market_Tab_Watchlist,
    Tab.Wallet to Res.string.market_tab_wallet,
)

@Composable
fun MarketTabs(selected: Tab, onSelect: (Tab) -> Unit, modifier: Modifier = Modifier) {
    UnderlineTabs(
        titles = Tab.entries.map { stringResource(TabTitles.getValue(it)) },
        selectedIndex = Tab.entries.indexOf(selected),
        onSelect = { onSelect(Tab.entries[it]) },
        modifier = modifier,
    )
}

/** Titles spread over the width, the selected one underlined; the row ends with a divider. */
@Composable
internal fun UnderlineTabs(
    titles: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tabBounds = rememberItemBounds(titles.size)
    val underline = ComposeAppTheme.colors.brandDefault
    Column(modifier.testTag("tabs")) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)
                .slidingIndicator(tabBounds.getOrNull(selectedIndex)) {
                    val thickness = 2.dp.toPx()
                    drawRect(underline, Offset(it.left, size.height - thickness), Size(it.width, thickness))
                },
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            titles.forEachIndexed { index, title ->
                val isSelected = index == selectedIndex
                Box(
                    modifier = Modifier.testTag("tab").height(44.dp)
                        .itemBounds(tabBounds, index)
                        // The ripple pill reaches back over this padding, as wide as the underline.
                        .padding(horizontal = 8.dp)
                        .textActionClickable { onSelect(index) },
                    contentAlignment = Alignment.Center,
                ) {
                    MarketText(
                        text = title,
                        style = ComposeAppTheme.typography.subhead1,
                        color = selectionTint(isSelected, selected = ComposeAppTheme.colors.textPrimary),
                        lineHeight = 17,
                    )
                }
            }
        }
        HorizontalDivider(color = ComposeAppTheme.colors.borderDivider)
    }
}

@Composable
internal fun SortChoice.label(periodLabel: String): String = when (kind) {
    SortKind.Cap -> stringResource(Res.string.market_sort_cap)
    SortKind.Price -> stringResource(Res.string.market_sort_price)
    SortKind.Change -> stringResource(Res.string.market_sort_change, periodLabel)
    SortKind.Volume -> stringResource(Res.string.market_sort_volume)
}

@Composable
internal fun MarketMetric.header(periodLabel: String): String =
    if (this == MarketMetric.PriceWithChange) {
        stringResource(Res.string.market_metric_header_price, periodLabel)
    } else {
        stringResource(titleRes())
    }

@Composable
fun MarketListBar(state: MarketHomeState, actions: MarketHomeActions, modifier: Modifier = Modifier) {
    val periodLabel = stringResource(state.period.labelRes())
    val choice = state.sorting.toChoice()
    Row(
        modifier = modifier.testTag("bar").fillMaxWidth().height(44.dp).padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.testTag("sort").height(44.dp).textActionClickable(onClick = actions.onOpenSort),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MarketIcon(
                if (choice.descending) Res.drawable.ic_sort_h2l_20 else Res.drawable.ic_sort_l2h_20,
                ComposeAppTheme.colors.textSecondary, 20.dp,
            )
            MarketText(
                text = choice.label(periodLabel),
                style = ComposeAppTheme.typography.subhead2,
                color = ComposeAppTheme.colors.textSecondary,
                lineHeight = 17,
            )
        }
        Box(Modifier.weight(1f))
        Row(
            modifier = Modifier.testTag("metric").height(44.dp).textActionClickable(onClick = actions.onOpenMetricMenu),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            MarketText(
                text = state.activeMetric.header(periodLabel),
                style = ComposeAppTheme.typography.subhead2,
                color = ComposeAppTheme.colors.textPrimary,
                lineHeight = 17,
            )
            MarketIcon(Res.drawable.ic_market_chevron_down, ComposeAppTheme.colors.textPrimary, 13.dp)
        }
        MarketIconButton(
            Res.drawable.ic_market_sliders_vertical, stringResource(Res.string.market_configure_metrics),
            ComposeAppTheme.colors.textSecondary,
            size = 40.dp, iconSize = 17.dp, onClick = actions.onOpenConfigure, height = 44.dp,
            modifier = Modifier.testTag("configure"),
        )
    }
}

@Composable
fun WalletSummaryCard(
    summary: WalletSummary,
    state: MarketHomeState,
    actions: MarketHomeActions,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 6.dp)
            .fillMaxWidth()
            .testTag("hold")
            .clip(RoundedCornerShape(12.dp))
            .background(ComposeAppTheme.colors.surfacePrimary)
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
    ) {
        HoldingHeader(
            title = stringResource(
                if (summary.subtotal == null) Res.string.market_wallet_assets else Res.string.market_wallet_by_query
            ),
            periodLabel = stringResource(state.period.labelRes()),
            onOpenPeriods = actions.onOpenPeriods,
        )
        Row(
            modifier = Modifier.padding(top = 4.dp).fillMaxWidth().testTag("total").clickable(
                interactionSource = null,
                indication = null,
                role = Role.Button,
                onClick = actions.onToggleBalance,
            ),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MarketText(
                summary.subtotal ?: summary.total ?: HIDDEN_BALANCE,
                ComposeAppTheme.typography.headline1, ComposeAppTheme.colors.textPrimary, lineHeight = 29,
            )
            summary.change?.takeIf { summary.subtotal == null }?.let {
                MarketText(
                    it, ComposeAppTheme.typography.subhead1, summary.changeTrend.color(), lineHeight = 18,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }
        }
        ShareBar(state.list.rows.map { it.holding?.share?.toFloat() }, Modifier.padding(top = 12.dp))
        Row(
            modifier = Modifier.padding(top = 8.dp).testTag("portfolio").fillMaxWidth().height(36.dp)
                .textActionClickable { actions.onFinance(FinanceTab.Portfolio) },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.End,
        ) {
            MarketText(
                stringResource(Res.string.market_wallet_portfolio),
                ComposeAppTheme.typography.subhead2, ComposeAppTheme.colors.brandDefault, lineHeight = 18,
                modifier = Modifier.weight(1f),
            )
            MarketIcon(Res.drawable.ic_market_chevron_right, ComposeAppTheme.colors.brandDefault, 16.dp)
        }
    }
}

@Composable
private fun HoldingHeader(title: String, periodLabel: String, onOpenPeriods: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(40.dp), verticalAlignment = Alignment.CenterVertically) {
        MarketText(
            title,
            ComposeAppTheme.typography.caption, ComposeAppTheme.colors.textSecondary, lineHeight = 17,
            modifier = Modifier.weight(1f),
        )
        Row(
            modifier = Modifier.testTag("periods").height(40.dp).textActionClickable(onClick = onOpenPeriods),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            MarketText(
                periodLabel, ComposeAppTheme.typography.subhead2, ComposeAppTheme.colors.brandDefault, lineHeight = 18,
            )
            MarketIcon(Res.drawable.ic_market_chevron_down, ComposeAppTheme.colors.brandDefault, 17.dp)
        }
    }
}

private const val WHOLE_PERCENT = 100f
private const val ROUNDING_PERCENT = 0.5f

/** [row] is the row that owns the segment; `null` is the part of the total no row tells about. */
internal data class ShareSegment(val row: Int?, val percent: Float)

internal fun shareSegments(shares: List<Float?>): List<ShareSegment> {
    val known = shares.mapIndexedNotNull { i, share -> share?.takeIf { it > 0f }?.let { ShareSegment(i, it) } }
    val rest = WHOLE_PERCENT - known.sumOf { it.percent.toDouble() }.toFloat()
    return if (rest > ROUNDING_PERCENT) known + ShareSegment(null, rest) else known
}

/** [shares] are percents of the total by row, `null` for a hidden one. */
@Composable
internal fun ShareBar(shares: List<Float?>, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.testTag("shares").fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp)),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        val colors = ComposeAppTheme.colors.portfolioShares
        shareSegments(shares).forEach { (row, percent) ->
            val color = row?.let { colors[it % colors.size] } ?: ComposeAppTheme.colors.controlTrack
            Box(Modifier.weight(percent).height(7.dp).background(color))
        }
    }
}
