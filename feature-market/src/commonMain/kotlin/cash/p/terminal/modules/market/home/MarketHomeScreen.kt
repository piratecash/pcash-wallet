package cash.p.terminal.modules.market.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cash.p.terminal.modules.market.MarketModule.Tab
import cash.p.terminal.modules.market.finance.FinanceTab
import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.resources.Button_Retry
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.SyncError
import cash.p.terminal.resources.ic_search
import cash.p.terminal.resources.ic_star_24
import cash.p.terminal.resources.ic_sync_error
import cash.p.terminal.resources.ic_wallet_24
import cash.p.terminal.resources.market_clear_search
import cash.p.terminal.resources.market_coins_count
import cash.p.terminal.resources.market_empty_favorites
import cash.p.terminal.resources.market_found_count
import cash.p.terminal.resources.market_not_found
import cash.p.terminal.resources.market_show_more
import cash.p.terminal.resources.market_tab_all_coins
import cash.p.terminal.resources.market_wallet_no_account
import cash.p.terminal.resources.market_wallet_no_coins
import cash.p.terminal.ui.compose.components.ScreenMessageWithAction
import cash.p.terminal.ui_compose.components.ButtonSecondaryDefault
import cash.p.terminal.ui_compose.components.HSCircularProgressIndicator
import cash.p.terminal.ui_compose.components.HSSwipeRefresh
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** Everything the home screen can ask for; the screen itself owns no state. */
class MarketHomeActions(
    val onFinance: (FinanceTab) -> Unit = {},
    val onOpenSearch: () -> Unit = {},
    val onCloseSearch: () -> Unit = {},
    val onSearchQuery: (String) -> Unit = {},
    val onClearSearch: () -> Unit = {},
    val onOpenSettings: () -> Unit = {},
    val onSelectTab: (Tab) -> Unit = {},
    val onToggleBalance: () -> Unit = {},
    val onSelectPick: (PickKind) -> Unit = {},
    val onOpenPeriods: () -> Unit = {},
    val onOpenRankLimit: () -> Unit = {},
    val onOpenAll: () -> Unit = {},
    val onOpenSort: () -> Unit = {},
    val onOpenMetricMenu: () -> Unit = {},
    val onOpenConfigure: () -> Unit = {},
    val onOpenCoin: (String, ChartPeriod) -> Unit = { _, _ -> },
    val onToggleFavorite: (String) -> Unit = {},
    val onSwipeMetric: (next: Boolean) -> Unit = {},
    val onShowMore: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onRefresh: () -> Unit = {},
    val onVisibleRows: (List<String>) -> Unit = {},
)

@Composable
fun MarketHomeScreen(state: MarketHomeState, actions: MarketHomeActions, modifier: Modifier = Modifier) {
    val search = state.search
    MarketPageColumn(modifier) {
        if (search == null) {
            MarketTopBar({ actions.onFinance(FinanceTab.Staking) }, actions.onOpenSearch, actions.onOpenSettings)
        } else {
            MarketSearchBar(search.query, search.resetCount, state.tab, actions.onSearchQuery, actions.onCloseSearch)
        }
        HSSwipeRefresh(
            refreshing = state.list.status == LoadStatus.Loading && state.list.rows.isNotEmpty(),
            onRefresh = actions.onRefresh,
        ) {
            HomeList(state, actions)
        }
    }
}

@Composable
private fun HomeList(state: MarketHomeState, actions: MarketHomeActions) {
    val listState = rememberLazyListState()
    // Per tab: the view model forgets the rows on a tab change, and equal rows of the next tab are not a change.
    LaunchedEffect(listState, state.tab) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.mapNotNull { rowIdOf(it.key) } }
            .collect(actions.onVisibleRows)
    }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
    ) {
        if (state.search == null && state.showCollections) {
            item(key = "picks") { MarketPicksBlock(state, actions) }
        }
        item(key = "tabs") { MarketTabs(state.tab, actions.onSelectTab) }
        if (state.tab == Tab.Wallet) {
            state.walletSummary?.let { summary ->
                item(key = "summary") { WalletSummaryCard(summary, state, actions) }
            }
        } else {
            item(key = "bar") { MarketListBar(state, actions) }
        }
        listContent(state, actions)
    }
}

private fun LazyListScope.listContent(state: MarketHomeState, actions: MarketHomeActions) {
    val list = state.list
    when {
        list.rows.isEmpty() && list.status == LoadStatus.Loading -> item(key = "loading") { LoadingBox() }
        list.rows.isEmpty() && list.status == LoadStatus.Error -> item(key = "error") {
            MessageBox(stringResource(Res.string.SyncError), Res.drawable.ic_sync_error) {
                ButtonSecondaryDefault(stringResource(Res.string.Button_Retry), actions.onRetry)
            }
        }
        list.rows.isEmpty() -> item(key = "empty") { EmptyState(state, actions) }
        else -> {
            rows(state, actions)
            item(key = "footer") { ListFooter(state, actions) }
        }
    }
}

private const val ROW_KEY_PREFIX = "row:"

/** Keys of the rows have a prefix: the other items of the list must not pass for coins. */
internal fun rowKey(id: String) = ROW_KEY_PREFIX + id

internal fun rowIdOf(key: Any): String? =
    (key as? String)?.takeIf { it.startsWith(ROW_KEY_PREFIX) }?.removePrefix(ROW_KEY_PREFIX)

private fun LazyListScope.rows(state: MarketHomeState, actions: MarketHomeActions) {
    val rows = state.list.rows
    items(rows.size, key = { rowKey(rows[it].id) }) { index ->
        val row = rows[index]
        MarketRowItem(
            row = row,
            metric = state.activeMetric,
            onOpen = { actions.onOpenCoin(row.id, state.rowPeriod) },
            onToggleFavorite = { actions.onToggleFavorite(row.id) },
            onSwipeMetric = actions.onSwipeMetric,
            hasSparkline = state.showSparklines,
            hasDivider = index < rows.lastIndex,
        )
    }
}

@Composable
internal fun LoadingBox() {
    Box(Modifier.fillMaxWidth().height(240.dp), contentAlignment = Alignment.Center) {
        HSCircularProgressIndicator()
    }
}

@Composable
internal fun MessageBox(text: String, icon: DrawableResource, action: @Composable () -> Unit) {
    ScreenMessageWithAction(text = text, icon = icon, modifier = Modifier.height(360.dp), actionsComposable = action)
}

@Composable
private fun EmptyState(state: MarketHomeState, actions: MarketHomeActions) {
    when (state.list.emptyReason) {
        EmptyReason.NothingFound -> MessageBox(stringResource(Res.string.market_not_found), Res.drawable.ic_search) {
            ButtonSecondaryDefault(stringResource(Res.string.market_clear_search), actions.onClearSearch)
        }

        EmptyReason.NoFavorites -> MessageBox(
            stringResource(Res.string.market_empty_favorites), Res.drawable.ic_star_24,
        ) {
            ButtonSecondaryDefault(
                stringResource(Res.string.market_tab_all_coins), { actions.onSelectTab(Tab.Coins) },
            )
        }

        EmptyReason.NoWalletAccount ->
            MessageBox(stringResource(Res.string.market_wallet_no_account), Res.drawable.ic_wallet_24) {}

        EmptyReason.NoWalletCoins ->
            MessageBox(stringResource(Res.string.market_wallet_no_coins), Res.drawable.ic_wallet_24) {}

        null -> Box(Modifier.height(240.dp))
    }
}

@Composable
private fun ListFooter(state: MarketHomeState, actions: MarketHomeActions) {
    val list = state.list
    Column(Modifier.fillMaxWidth()) {
        NextPortion(
            isFailed = list.status == LoadStatus.Error, size = if (list.hasMore) list.nextPortion else 0,
            // A first page being reloaded would replace the portion asked for now.
            isLoading = list.isLoadingMore || list.status == LoadStatus.Loading,
            onShowMore = actions.onShowMore, onRetry = actions.onRetry,
        )
        MarketText(
            text = countText(state),
            style = ComposeAppTheme.typography.caption,
            color = ComposeAppTheme.colors.textSecondary,
            lineHeight = 16,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(12.dp).testTag("count"),
        )
    }
}

/** Under the rows: the way to the next [size] of them, or to repeat what failed. */
@Composable
internal fun NextPortion(
    isFailed: Boolean,
    size: Int,
    isLoading: Boolean,
    onShowMore: () -> Unit,
    onRetry: () -> Unit,
) {
    if (isFailed) {
        Row(
            Modifier.fillMaxWidth().height(48.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) { ButtonSecondaryDefault(stringResource(Res.string.Button_Retry), onRetry) }
    } else if (size > 0) {
        Box(
            Modifier.testTag("showMore").fillMaxWidth().height(48.dp).clickable(onClick = onShowMore),
            contentAlignment = Alignment.Center,
        ) {
            if (isLoading) {
                HSCircularProgressIndicator()
            } else {
                MarketText(
                    stringResource(Res.string.market_show_more, size),
                    ComposeAppTheme.typography.subhead2, ComposeAppTheme.colors.brandDefault, lineHeight = 18,
                )
            }
        }
    }
}

@Composable
private fun countText(state: MarketHomeState): String {
    val search = state.search
    return when {
        search != null -> stringResource(Res.string.market_found_count, search.foundCount)
        state.tab == Tab.Coins -> pluralStringResource(
            Res.plurals.market_coins_count, state.list.totalCount, state.list.totalCount,
        )
        else -> stringResource(Res.string.market_found_count, state.list.totalCount)
    }
}
