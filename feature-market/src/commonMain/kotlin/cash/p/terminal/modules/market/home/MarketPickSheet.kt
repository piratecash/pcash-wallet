package cash.p.terminal.modules.market.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.resources.Button_Retry
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.SyncError
import cash.p.terminal.resources.ic_market_check
import cash.p.terminal.resources.ic_market_chevron_right
import cash.p.terminal.resources.ic_search
import cash.p.terminal.resources.ic_sync_error
import cash.p.terminal.resources.market_ecosystem
import cash.p.terminal.resources.market_not_found
import cash.p.terminal.resources.market_pick_pcash_title
import cash.p.terminal.resources.market_price_change_section
import cash.p.terminal.resources.market_rank_limit_title
import cash.p.terminal.ui.compose.components.ScreenMessageWithAction
import cash.p.terminal.ui_compose.components.ButtonSecondaryDefault
import cash.p.terminal.ui_compose.components.HsImageCircle
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.stringResource

class MarketPickActions(
    val onOpenCoin: (String, ChartPeriod) -> Unit = { _, _ -> },
    val onSelectPeriod: (ChartPeriod) -> Unit = {},
    val onSelectRankLimit: (RankLimit) -> Unit = {},
    val onShowMore: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onOpenFinance: () -> Unit = {},
    val onClose: () -> Unit = {},
)

/** The full pick ("All N"): a sheet with the same rules as the strip. */
@Composable
fun MarketPickContent(state: MarketPickState, actions: MarketPickActions, modifier: Modifier = Modifier) {
    val title = if (state.pick == PickKind.PCash) {
        stringResource(Res.string.market_pick_pcash_title)
    } else {
        stringResource(state.pick.labelRes())
    }
    MarketSheetFrame(title = title, onClose = actions.onClose, modifier = modifier, isFull = true) {
        if (state.pick == PickKind.PCash) EcosystemBanner(state.items, actions.onOpenFinance)
        if (state.pick.isMover) MoverFilters(state, actions)
        when {
            state.items.isNotEmpty() -> {
                val period = pickPeriod(state.pick, state.period)
                state.items.forEach { PickRow(it, onClick = { actions.onOpenCoin(it.id, period) }) }
                NextPortion(
                    isFailed = state.status == LoadStatus.Error, size = state.nextPortion,
                    isLoading = state.isLoadingMore, onShowMore = actions.onShowMore, onRetry = actions.onRetry,
                )
            }
            state.status == LoadStatus.Error -> ScreenMessageWithAction(
                text = stringResource(Res.string.SyncError),
                icon = Res.drawable.ic_sync_error,
                modifier = Modifier.height(320.dp),
            ) { ButtonSecondaryDefault(stringResource(Res.string.Button_Retry), actions.onRetry) }

            state.status == LoadStatus.Content ->
                MessageBox(stringResource(Res.string.market_not_found), Res.drawable.ic_search) {}

            else -> LoadingBox()
        }
    }
}

@Composable
private fun MoverFilters(state: MarketPickState, actions: MarketPickActions) {
    SheetSectionTitle(stringResource(Res.string.market_rank_limit_title))
    SegmentedControl(
        options = RankLimit.entries,
        selected = state.rankLimit,
        label = { it.label() },
        onSelect = actions.onSelectRankLimit,
    )
    SheetSectionTitle(stringResource(Res.string.market_price_change_section))
    SegmentedControl(
        options = ChartPeriod.entries,
        selected = state.period,
        label = { stringResource(it.segmentRes()) },
        onSelect = actions.onSelectPeriod,
        isEnabled = { it != ChartPeriod.MAX || state.maxPeriodAvailable },
    )
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun EcosystemBanner(items: List<PickItem>, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .padding(top = 6.dp, bottom = 6.dp)
            .testTag("hmore")
            .fillMaxWidth()
            .height(48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(ComposeAppTheme.colors.brandDefault15)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(24.dp + 17.dp * 2)) {
            items.filter { it.id in ECOSYSTEM_IDS }.forEachIndexed { i, item ->
                HsImageCircle(
                    modifier = Modifier.offset(x = 17.dp * i).size(24.dp)
                        .background(ComposeAppTheme.colors.coinPlaceholder, CircleShape),
                    url = item.imageUrl,
                )
            }
        }
        MarketText(
            stringResource(Res.string.market_ecosystem), ComposeAppTheme.typography.subhead2,
            ComposeAppTheme.colors.brandDefault, lineHeight = 18,
            modifier = Modifier.padding(start = 12.dp).weight(1f),
        )
        MarketIcon(Res.drawable.ic_market_chevron_right, ComposeAppTheme.colors.brandDefault, 17.dp)
    }
}

private val ECOSYSTEM_IDS = setOf("piratecash", "cosanta", "wdash")

@Composable
internal fun PickRow(
    item: PickItem,
    onClick: () -> Unit,
    isSelected: Boolean = false,
    hasCheck: Boolean = false,
) {
    val accent = with(ComposeAppTheme.colors) { if (isSelected) brandDefault else textPrimary }
    Box(Modifier.testTag("pickRow").fillMaxWidth().height(62.dp).clickable(onClick = onClick)) {
        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            HsImageCircle(
                modifier = Modifier.size(32.dp).background(ComposeAppTheme.colors.coinPlaceholder, CircleShape),
                url = item.imageUrl,
            )
            Column(Modifier.weight(1f)) {
                MarketText(
                    item.symbol, ComposeAppTheme.typography.headline2, accent, lineHeight = 21,
                )
                MarketText(
                    text = listOfNotNull(item.rank?.let { "#$it" }, item.name).joinToString(" · "),
                    style = ComposeAppTheme.typography.subhead2,
                    color = ComposeAppTheme.colors.textSecondary,
                    lineHeight = 18,
                )
            }
            if (hasCheck) MarketIcon(Res.drawable.ic_market_check, accent, 19.dp)
            Column(horizontalAlignment = Alignment.End) {
                MarketText(
                    item.primary, ComposeAppTheme.typography.headline2, accent,
                    lineHeight = 21, textAlign = TextAlign.End,
                )
                MarketText(
                    item.change, ComposeAppTheme.typography.caption, item.trend.color(),
                    lineHeight = 16, textAlign = TextAlign.End,
                )
            }
        }
        HorizontalDivider(Modifier.align(Alignment.BottomStart), color = ComposeAppTheme.colors.borderDivider)
    }
}
