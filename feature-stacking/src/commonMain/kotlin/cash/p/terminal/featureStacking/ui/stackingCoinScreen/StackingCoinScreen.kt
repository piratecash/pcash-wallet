package cash.p.terminal.featureStacking.ui.stackingCoinScreen

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import cash.p.terminal.featureStacking.ui.StakingChartDisplayMode
import cash.p.terminal.featureStacking.ui.staking.StackingType
import cash.p.terminal.premium.domain.usecase.PremiumType
import cash.p.terminal.resources.Button_Retry
import cash.p.terminal.resources.Hud_Text_Copied
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.buy_to_activate_premium
import cash.p.terminal.resources.how_my_income_grows
import cash.p.terminal.resources.ic_no_investment
import cash.p.terminal.resources.no_active_stacking
import cash.p.terminal.resources.no_active_stacking_cosanta_description
import cash.p.terminal.resources.no_active_stacking_cosanta_description_no_roi
import cash.p.terminal.resources.no_active_stacking_pirate_description
import cash.p.terminal.resources.no_active_stacking_pirate_description_no_roi
import cash.p.terminal.resources.payouts_history
import cash.p.terminal.resources.staking_data_unavailable
import cash.p.terminal.resources.staking_data_unavailable_description
import cash.p.terminal.resources.staking_history_error
import cash.p.terminal.resources.staking_no_bsc_address
import cash.p.terminal.resources.staking_pool_data_unavailable
import cash.p.terminal.resources.staking_wdash_empty_description
import cash.p.terminal.resources.staking_wdash_empty_minimum
import cash.p.terminal.resources.staking_wdash_empty_title
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.ButtonSecondaryDefault
import cash.p.terminal.ui_compose.components.HSCircularProgressIndicator
import cash.p.terminal.ui_compose.components.HSSwipeRefresh
import cash.p.terminal.ui_compose.components.LocalHudMessenger
import cash.p.terminal.ui_compose.components.LocalUrlOpener
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.Token
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

internal interface StackingCoinActions {
    fun onBuy(token: Token)
    fun onCalculator(prefill: String)
    fun onCoinInfo(coinUid: String)
    fun onToggleBalanceVisibility()
    fun onRetry()
    fun onLoadMoreHistory()
    fun onRetryReserves()
    fun onRetryChart()
    fun onSelectChartWindow(window: StakingChartWindow)
    fun onSelectChartUnit(unit: StakingChartDisplayMode)
    fun onCopy(text: String)
    fun onOpenUrl(url: String)
}

@Composable
internal fun StackingCoinScreen(
    onBuyClicked: (Token) -> Unit,
    onCalculatorClicked: (String) -> Unit,
    onChartClicked: (String) -> Unit,
    viewModel: StackingCoinViewModel,
) {
    LifecycleResumeEffect(Unit) {
        viewModel.loadData()
        onPauseOrDispose { viewModel.cancelLoad() }
    }
    val hud = LocalHudMessenger.current
    val clipboard = LocalClipboardManager.current
    val urlOpener = LocalUrlOpener.current
    val copiedText = stringResource(Res.string.Hud_Text_Copied)
    val actions = remember(
        viewModel, onBuyClicked, onCalculatorClicked, onChartClicked, hud, clipboard, urlOpener, copiedText
    ) {
        object : StackingCoinActions {
            override fun onBuy(token: Token) = onBuyClicked(token)
            override fun onCalculator(prefill: String) = onCalculatorClicked(prefill)
            override fun onCoinInfo(coinUid: String) = onChartClicked(coinUid)
            override fun onToggleBalanceVisibility() {
                viewModel.toggleBalanceVisibility()
                hud.vibrate()
            }

            override fun onRetry() {
                viewModel.retry()
            }

            override fun onLoadMoreHistory() = viewModel.loadMoreHistory()
            override fun onRetryReserves() = viewModel.retryReserves()
            override fun onRetryChart() = viewModel.retryChart()
            override fun onSelectChartWindow(window: StakingChartWindow) = viewModel.selectChartWindow(window)
            override fun onSelectChartUnit(unit: StakingChartDisplayMode) = viewModel.selectChartUnit(unit)
            override fun onCopy(text: String) {
                clipboard.setText(AnnotatedString(text))
                hud.showSuccess(copiedText)
            }

            override fun onOpenUrl(url: String) = urlOpener.open(url)
        }
    }
    val uiState = viewModel.uiState.value
    HSSwipeRefresh(refreshing = uiState.refreshing, onRefresh = { viewModel.refresh() }) {
        StackingCoinScreenContent(uiState = uiState, actions = actions)
    }
}

@Composable
internal fun StackingCoinScreenContent(
    uiState: StackingCoinUIState,
    actions: StackingCoinActions,
    initialExpandedId: Long? = null,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalStakingCompact provides (maxWidth <= COMPACT_WIDTH)) {
            when {
                uiState.loading -> Box(Modifier.fillMaxSize()) {
                    HSCircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                }

                uiState.screen == StakingScreenKind.NO_COINS -> NoCoins(uiState, actions)
                uiState.screen == StakingScreenKind.CONTENT -> StakingContent(uiState, actions, initialExpandedId)
                else -> Unavailable(uiState, actions)
            }
        }
    }
}

@Composable
private fun StakingContent(uiState: StackingCoinUIState, actions: StackingCoinActions, initialExpandedId: Long?) {
    var expandedId by remember { mutableStateOf(initialExpandedId) }
    LazyColumn(state = rememberLazyListState()) {
        item { StakingBalanceBlock(uiState, actions::onToggleBalanceVisibility) }
        uiState.notice?.let { notice ->
            item { StakingNoticeCard(uiState.type, notice, Modifier.padding(top = 20.dp)) }
        }
        item { StakingActionRow(uiState, actions) }
        uiState.summary?.let { summary -> item { StakingSummaryCard(uiState, summary, Modifier.padding(top = 24.dp)) } }
        uiState.pool?.let { pool ->
            item { MasternodePoolCard(pool, actions::onRetryReserves, Modifier.padding(top = 24.dp)) }
        }
        uiState.chart?.let { chart ->
            item { SectionDivider(Modifier.padding(top = 24.dp)) }
            item {
                StakingSectionTitle(
                    stringResource(Res.string.how_my_income_grows),
                    Modifier.padding(vertical = 14.dp),
                )
            }
            item { StakingIncomeChart(chart, actions) }
        }
        historyItems(
            history = uiState.history,
            type = uiState.type,
            expandedId = expandedId,
            onToggle = { id -> expandedId = id.takeIf { it != expandedId } },
            actions = actions,
        )
        item { Box(Modifier.height(24.dp)) }
    }
}

@Composable
private fun SectionDivider(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(ComposeAppTheme.colors.borderDivider))
}

private fun LazyListScope.historyItems(
    history: StakingHistoryUi,
    type: StackingType,
    expandedId: Long?,
    onToggle: (Long) -> Unit,
    actions: StackingCoinActions,
) {
    if (history.isEmpty) return
    item { SectionDivider() }
    item { StakingSectionTitle(stringResource(Res.string.payouts_history), Modifier.padding(vertical = 14.dp)) }
    history.rows.forEachIndexed { index, row ->
        if (index == 0 || history.rows[index - 1].day != row.day) {
            item(key = "day-${row.id}") { StakingDayHeader(row.day) }
        }
        item(key = row.id) {
            StakingHistoryCard(row, row.id == expandedId, { onToggle(row.id) }, actions, type)
        }
    }
    when {
        history.error -> item(key = "history-error") { HistoryError(actions::onLoadMoreHistory) }
        history.canLoadMore -> item(key = "history-more") {
            // Composed only when the list scrolls near its end: that is what asks for the next page.
            LaunchedEffect(history.nextPage, history.loadingMore) { actions.onLoadMoreHistory() }
            HistoryLoader()
        }
        history.loading -> item(key = "history-loading") { HistoryLoader() }
    }
}

@Composable
private fun HistoryLoader() {
    Box(Modifier.fillMaxWidth().padding(16.dp), Alignment.Center) { HSCircularProgressIndicator() }
}

@Composable
private fun HistoryError(onRetry: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = stringResource(Res.string.staking_history_error),
            style = ComposeAppTheme.typography.subhead2,
            color = ComposeAppTheme.colors.textSecondary,
        )
        ButtonSecondaryDefault(
            title = stringResource(Res.string.Button_Retry),
            onClick = onRetry,
            modifier = Modifier.padding(top = 12.dp),
        )
    }
}

@Composable
private fun EmptyMessage(title: String, texts: List<String>, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = title,
            style = ComposeAppTheme.typography.body.copy(fontWeight = FontWeight.Medium),
            color = ComposeAppTheme.colors.textPrimary,
            textAlign = TextAlign.Center,
        )
        texts.forEachIndexed { index, text ->
            Text(
                text = text,
                style = ComposeAppTheme.typography.subhead2,
                color = ComposeAppTheme.colors.textSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = if (index == 0) 4.dp else 16.dp),
            )
        }
    }
}

@Composable
private fun NoCoins(uiState: StackingCoinUIState, actions: StackingCoinActions) {
    val wdash = uiState.type == StackingType.WDASH
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier.padding(start = 52.dp, end = 52.dp, top = 78.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (wdash) {
                StakingCoinImage(uiState.type)
            } else {
                Image(painterResource(Res.drawable.ic_no_investment), null, Modifier.size(100.dp))
            }
            EmptyMessage(
                title = stringResource(
                    if (wdash) Res.string.staking_wdash_empty_title else Res.string.no_active_stacking
                ),
                texts = noCoinsTexts(uiState),
                modifier = Modifier.padding(top = if (wdash) 24.dp else 12.dp),
            )
            StakingBuyButton(uiState, actions, Modifier.fillMaxWidth().padding(top = 16.dp))
        }
        uiState.pool?.let { MasternodePoolCard(it, actions::onRetryReserves, Modifier.padding(top = 42.dp)) }
    }
}

@Composable
private fun noCoinsTexts(uiState: StackingCoinUIState): List<String> = when (uiState.type) {
    StackingType.WDASH -> listOf(
        stringResource(Res.string.staking_wdash_empty_description),
        stringResource(Res.string.staking_wdash_empty_minimum),
    )

    StackingType.PCASH -> listOfNotNull(
        withRoi(
            uiState.roi,
            Res.string.no_active_stacking_pirate_description,
            Res.string.no_active_stacking_pirate_description_no_roi,
        ),
        premiumHint(uiState),
    )

    StackingType.COSANTA -> listOfNotNull(
        withRoi(
            uiState.roi,
            Res.string.no_active_stacking_cosanta_description,
            Res.string.no_active_stacking_cosanta_description_no_roi,
        ),
        premiumHint(uiState),
    )
}

@Composable
private fun premiumHint(uiState: StackingCoinUIState): String? =
    if (uiState.premiumType == PremiumType.NONE) stringResource(Res.string.buy_to_activate_premium) else null

@Composable
private fun withRoi(roi: StakingRoiUi, withRate: StringResource, withoutRate: StringResource): String =
    if (roi is StakingRoiUi.Percent) {
        stringResource(withRate).replace("_annual_interest_", roi.text)
    } else {
        stringResource(withoutRate)
    }

@Composable
private fun Unavailable(uiState: StackingCoinUIState, actions: StackingCoinActions) {
    val noAddress = uiState.screen == StakingScreenKind.NO_ADDRESS
    val title = when {
        noAddress -> Res.string.staking_no_bsc_address
        uiState.type == StackingType.WDASH -> Res.string.staking_pool_data_unavailable
        else -> Res.string.staking_data_unavailable
    }
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        StakingBalanceBlock(uiState, actions::onToggleBalanceVisibility)
        StakingActionRow(uiState, actions)
        Image(
            painter = painterResource(Res.drawable.ic_no_investment),
            contentDescription = null,
            modifier = Modifier.padding(top = 64.dp).size(100.dp),
        )
        EmptyMessage(
            title = stringResource(title),
            texts = if (noAddress) {
                emptyList()
            } else {
                listOf(stringResource(Res.string.staking_data_unavailable_description))
            },
            modifier = Modifier.padding(start = 52.dp, end = 52.dp, top = 12.dp),
        )
        ButtonPrimaryYellow(
            title = stringResource(Res.string.Button_Retry),
            onClick = actions::onRetry,
            modifier = Modifier.fillMaxWidth().padding(start = 52.dp, end = 52.dp, top = 16.dp),
        )
    }
}

@Composable
private fun ScreenPreview(
    uiState: StackingCoinUIState,
    dark: Boolean = true,
    initialExpandedId: Long? = null,
) {
    StakingPreviewFrame(dark) {
        StackingCoinScreenContent(uiState, NoOpStackingCoinActions, initialExpandedId)
    }
}

@Preview(widthDp = 360, heightDp = 1900)
@Composable
private fun WdashActivePreview() = ScreenPreview(previewWdashActive())

@Preview(widthDp = 360, heightDp = 1900)
@Composable
private fun WdashActiveLightPreview() = ScreenPreview(previewWdashActive(), dark = false)

@Preview(widthDp = 360, heightDp = 2400)
@Composable
private fun WdashPayoutsPreview() = ScreenPreview(previewWdashPayouts(), initialExpandedId = PREVIEW_CONFIRMED_ROW_ID)

@Preview(widthDp = 360, heightDp = 1900)
@Composable
private fun WdashModeBothWeekPreview() = ScreenPreview(
    previewWdashActive().copy(
        chart = previewChart(StackingType.WDASH, StakingChartWindow.WEEK, StakingChartDisplayMode.BOTH),
    ),
)

@Preview(widthDp = 360, heightDp = 1900)
@Composable
private fun WdashPrivacyPreview() = ScreenPreview(previewWdashActive(hidden = true))

@Preview(widthDp = 360, heightDp = 1300)
@Composable
private fun WdashZeroPreview() = ScreenPreview(previewWdashZero())

@Preview(widthDp = 360, heightDp = 1900)
@Composable
private fun WdashSmallPreview() = ScreenPreview(previewWdashSmall())

@Preview(widthDp = 360, heightDp = 1500)
@Composable
private fun WdashWaitingPreview() = ScreenPreview(previewWdashWaiting())

@Preview(widthDp = 360, heightDp = 900)
@Composable
private fun WdashOfflinePreview() = ScreenPreview(previewWdashOffline())

@Preview(widthDp = 360, heightDp = 1900)
@Composable
private fun PirateActivePreview() = ScreenPreview(previewPirateActive())

@Preview(widthDp = 360, heightDp = 1300)
@Composable
private fun PirateHistoryLoadingPreview() =
    ScreenPreview(previewPirateActive().copy(history = StakingHistoryUi(loading = true)))

@Preview(widthDp = 360, heightDp = 1500)
@Composable
private fun PirateSmallPreview() = ScreenPreview(previewPirateSmall())

@Preview(widthDp = 360, heightDp = 900)
@Composable
private fun PirateZeroPreview() = ScreenPreview(previewPirateActive().copy(screen = StakingScreenKind.NO_COINS))

@Preview(widthDp = 360, heightDp = 1900)
@Composable
private fun CosaSmallPastPreview() = ScreenPreview(previewCosaSmallPast(), initialExpandedId = 1L)

@Preview(widthDp = 360, heightDp = 600)
@Composable
private fun NoAddressPreview() = ScreenPreview(previewWdashOffline().copy(screen = StakingScreenKind.NO_ADDRESS))
