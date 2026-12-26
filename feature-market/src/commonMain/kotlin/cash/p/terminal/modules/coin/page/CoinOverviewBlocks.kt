package cash.p.terminal.modules.coin.page

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import cash.p.terminal.modules.market.converter.ConverterUiState
import cash.p.terminal.modules.market.home.GAP
import cash.p.terminal.modules.market.home.HIDDEN_BALANCE
import cash.p.terminal.modules.market.home.HoldingCell
import cash.p.terminal.modules.market.home.MarketIcon
import cash.p.terminal.modules.market.home.MarketIconButton
import cash.p.terminal.modules.market.home.MarketText
import cash.p.terminal.modules.market.home.textActionClickable
import cash.p.terminal.modules.market.home.topDivider
import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.coin_about_title
import cash.p.terminal.resources.coin_action_about
import cash.p.terminal.resources.coin_action_converter
import cash.p.terminal.resources.coin_action_networks
import cash.p.terminal.resources.coin_action_wallet
import cash.p.terminal.resources.coin_add
import cash.p.terminal.resources.coin_add_to_wallet
import cash.p.terminal.resources.coin_api_id
import cash.p.terminal.resources.coin_chart_rank
import cash.p.terminal.resources.coin_day_price_answer
import cash.p.terminal.resources.coin_faq_circulating
import cash.p.terminal.resources.coin_faq_day_price
import cash.p.terminal.resources.coin_faq_top_market
import cash.p.terminal.resources.coin_group_community
import cash.p.terminal.resources.coin_group_explorers
import cash.p.terminal.resources.coin_group_source
import cash.p.terminal.resources.coin_group_website
import cash.p.terminal.resources.coin_group_websites
import cash.p.terminal.resources.coin_in_wallet
import cash.p.terminal.resources.coin_link_all_markets
import cash.p.terminal.resources.coin_link_day_chart
import cash.p.terminal.resources.coin_link_emission
import cash.p.terminal.resources.coin_links_title
import cash.p.terminal.resources.coin_main_network
import cash.p.terminal.resources.coin_market_title
import cash.p.terminal.resources.coin_my_networks
import cash.p.terminal.resources.coin_networks_title
import cash.p.terminal.resources.coin_tab_analytics
import cash.p.terminal.resources.coin_to_converter
import cash.p.terminal.resources.coin_top_market_answer
import cash.p.terminal.resources.coin_wallet_title
import cash.p.terminal.resources.ic_coins_stacking
import cash.p.terminal.resources.ic_market_arrow_right
import cash.p.terminal.resources.ic_market_blocks
import cash.p.terminal.resources.ic_market_braces
import cash.p.terminal.resources.ic_market_calculator
import cash.p.terminal.resources.ic_market_chart_no_axes
import cash.p.terminal.resources.ic_market_chart_pie
import cash.p.terminal.resources.ic_market_chevron_down
import cash.p.terminal.resources.ic_market_chevron_right
import cash.p.terminal.resources.ic_market_chevron_up
import cash.p.terminal.resources.ic_market_code
import cash.p.terminal.resources.ic_market_globe
import cash.p.terminal.resources.ic_market_info
import cash.p.terminal.resources.ic_market_layers
import cash.p.terminal.resources.ic_market_list_ordered
import cash.p.terminal.resources.ic_market_plus
import cash.p.terminal.resources.ic_market_users
import cash.p.terminal.resources.ic_market_wallet
import cash.p.terminal.resources.ic_market_wallet_minimal
import cash.p.terminal.resources.market_finance_staking
import cash.p.terminal.resources.market_sort_cap
import cash.p.terminal.resources.market_volume_caption
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** Where the quick actions and the wallet buttons take the user inside the page. */
private class OverviewSections {
    val wallet = BringIntoViewRequester()
    val converter = BringIntoViewRequester()
    val networks = BringIntoViewRequester()
    val about = BringIntoViewRequester()
}

@Composable
internal fun ColumnScope.CoinOverviewBlocks(
    state: CoinPageState,
    converter: ConverterUiState?,
    ui: CoinPageUi,
    texts: CoinPageTexts,
    actions: CoinPageActions,
) {
    val sections = remember { OverviewSections() }
    val scope = rememberCoroutineScope()
    val scrollTo: (BringIntoViewRequester) -> Unit = { target -> scope.launch { target.bringIntoView() } }
    LaunchedEffect(ui.isConverterRequested) {
        if (!ui.isConverterRequested) return@LaunchedEffect
        // The section has no place on the screen before the first frame.
        withFrameNanos {}
        sections.converter.bringIntoView()
        ui.onConverterShown()
    }
    Column(
        modifier = Modifier.fillMaxWidth().testTag("detail")
            .padding(top = if (ui.isExpanded) 4.dp else 11.dp, bottom = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (!ui.isExpanded) QuickActions(hasConverter = converter != null, actions, sections, scrollTo)
        val convertBalance = {
            actions.onConvertBalance()
            scrollTo(sections.converter)
        }
        if (state.hasWalletPanel) {
            WalletPanel(state, sections, actions, onToConverter = convertBalance.takeIf { converter != null })
        }
        converter?.let {
            Box(Modifier.padding(bottom = 3.dp).bringIntoViewRequester(sections.converter)) {
                ConverterPanel(it, texts, actions)
            }
        }
        MarketPanel(state, actions)
        Box(Modifier.bringIntoViewRequester(sections.networks)) { NetworksPanel(state, actions) }
        Box(Modifier.bringIntoViewRequester(sections.about)) { AboutPanel(state, ui, actions) }
        LinksPanel(state.about, actions)
    }
}

@Composable
private fun QuickActions(
    hasConverter: Boolean,
    actions: CoinPageActions,
    sections: OverviewSections,
    scrollTo: (BringIntoViewRequester) -> Unit,
) {
    Row(Modifier.padding(start = 7.dp, end = 7.dp, bottom = 4.dp).fillMaxWidth().height(72.dp).testTag("oacts")) {
        QuickAction("owallet", Res.drawable.ic_market_wallet, Res.string.coin_action_wallet, actions.onOpenWallet)
        if (hasConverter) {
            QuickAction("tofx", Res.drawable.ic_market_calculator, Res.string.coin_action_converter) {
                scrollTo(sections.converter)
            }
        }
        QuickAction("onetlist", Res.drawable.ic_market_layers, Res.string.coin_action_networks, actions.onOpenNetworks)
        QuickAction("oabout", Res.drawable.ic_market_info, Res.string.coin_action_about) { scrollTo(sections.about) }
    }
}

@Composable
private fun RowScope.QuickAction(
    tag: String,
    icon: DrawableResource,
    label: StringResource,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier.testTag(tag).weight(1f).fillMaxHeight()
            .clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick)
            .padding(top = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier.size(42.dp).background(ComposeAppTheme.colors.brandDefault15, CircleShape),
            contentAlignment = Alignment.Center,
        ) { MarketIcon(icon, ComposeAppTheme.colors.brandDefault, 21.dp) }
        MarketText(
            stringResource(label), ComposeAppTheme.typography.captionSB, ComposeAppTheme.colors.textPrimary, 16,
        )
    }
}

@Composable
internal fun Panel(tag: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = modifier.padding(horizontal = 12.dp).fillMaxWidth().testTag(tag).clip(RoundedCornerShape(12.dp))
            .background(ComposeAppTheme.colors.surfacePrimary).padding(horizontal = 12.dp),
        content = content,
    )
}

@Composable
internal fun PanelHead(title: String, trailing: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().height(51.dp).testTag("ohead"), verticalAlignment = Alignment.CenterVertically) {
        MarketText(
            text = title,
            style = ComposeAppTheme.typography.headline2,
            color = ComposeAppTheme.colors.textPrimary,
            lineHeight = 21,
            modifier = Modifier.weight(1f),
        )
        trailing()
    }
}

@Composable
private fun WalletPanel(
    state: CoinPageState,
    sections: OverviewSections,
    actions: CoinPageActions,
    onToConverter: (() -> Unit)?,
) {
    val holding = state.holding
    Panel("owalletPanel", Modifier.bringIntoViewRequester(sections.wallet)) {
        PanelHead(stringResource(if (holding != null) Res.string.coin_in_wallet else Res.string.coin_wallet_title))
        if (holding != null) HoldingLine(holding)
        Row(
            modifier = Modifier.padding(top = if (holding != null) 12.dp else 0.dp, bottom = 15.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TonalButton(
                tag = "onetlist",
                icon = if (holding != null) Res.drawable.ic_market_layers else Res.drawable.ic_market_plus,
                label = stringResource(if (holding != null) Res.string.coin_my_networks else Res.string.coin_add),
                onClick = actions.onOpenNetworks,
                modifier = Modifier.weight(1f),
            )
            val onOpenStaking = actions.onOpenStaking
            if (onOpenStaking != null) {
                TonalButton(
                    "ostake", Res.drawable.ic_coins_stacking, stringResource(Res.string.market_finance_staking),
                    onOpenStaking, Modifier.weight(1f),
                )
            } else if (holding != null && !holding.isHidden && onToConverter != null) {
                TonalButton(
                    "obalance", Res.drawable.ic_market_calculator, stringResource(Res.string.coin_to_converter),
                    onToConverter, Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
internal fun HoldingLine(holding: HoldingCell) {
    Row(Modifier.fillMaxWidth().height(26.dp), verticalAlignment = Alignment.Bottom) {
        MarketText(
            text = holding.amount ?: HIDDEN_BALANCE,
            style = ComposeAppTheme.typography.headline1,
            color = ComposeAppTheme.colors.textPrimary,
            lineHeight = 26,
            modifier = Modifier.weight(1f).testTag("obal"),
        )
        MarketText(
            text = holding.value?.let { "≈ $it" } ?: HIDDEN_BALANCE,
            style = ComposeAppTheme.typography.subhead2,
            color = ComposeAppTheme.colors.textSecondary,
            lineHeight = 18,
            modifier = Modifier.padding(bottom = 2.dp).testTag("obalValue"),
        )
    }
}

@Composable
internal fun TonalButton(
    tag: String,
    icon: DrawableResource,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.testTag(tag).height(44.dp).clip(RoundedCornerShape(12.dp))
            .background(ComposeAppTheme.colors.brandDefault15).clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        MarketIcon(icon, ComposeAppTheme.colors.brandDefault, 17.dp)
        Spacer(Modifier.width(8.dp))
        MarketText(label, ComposeAppTheme.typography.subhead1, ComposeAppTheme.colors.brandDefault, 17)
    }
}

@Composable
private fun MarketPanel(state: CoinPageState, actions: CoinPageActions) {
    val facts = state.facts
    val divider = ComposeAppTheme.colors.borderDivider
    Panel("market") {
        PanelHead(stringResource(Res.string.coin_market_title)) {
            Row(
                Modifier.testTag("oanalytics").height(44.dp).textActionClickable(onClick = actions.onOpenAnalytics)
                    .padding(start = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MarketText(
                    stringResource(Res.string.coin_tab_analytics), ComposeAppTheme.typography.subhead1,
                    ComposeAppTheme.colors.brandDefault, 17,
                )
            }
        }
        InfoRow(
            "oRank", Res.drawable.ic_market_list_ordered, stringResource(Res.string.coin_chart_rank),
            facts.rank?.let { "#$it" } ?: GAP, { actions.onOpenRankChart(ChartPeriod.DAY) },
        )
        InfoRow(
            "oanalytics", Res.drawable.ic_market_chart_pie, stringResource(Res.string.market_sort_cap),
            facts.marketCap, actions.onOpenAnalytics, Modifier.topDivider(divider),
        )
        InfoRow(
            "omarkets", Res.drawable.ic_market_chart_no_axes, stringResource(Res.string.market_volume_caption),
            facts.volume24h, actions.onOpenMarkets, Modifier.topDivider(divider),
        )
    }
}

@Composable
internal fun InfoRow(
    tag: String,
    icon: DrawableResource,
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth().height(54.dp).testTag(tag).clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MarketIcon(icon, ComposeAppTheme.colors.textSecondary, 19.dp)
        MarketText(
            label, ComposeAppTheme.typography.subhead2, ComposeAppTheme.colors.textPrimary, 18, Modifier.weight(1f),
        )
        MarketText(
            value, ComposeAppTheme.typography.subhead2, ComposeAppTheme.colors.textSecondary, 17,
            Modifier.widthIn(max = 160.dp).testTag("$tag:value"),
        )
        MarketIcon(Res.drawable.ic_market_chevron_right, ComposeAppTheme.colors.iconSecondary, 16.dp)
    }
}

@Composable
private fun NetworksPanel(state: CoinPageState, actions: CoinPageActions) {
    Panel("onets") {
        PanelHead(stringResource(Res.string.coin_networks_title))
        state.networks.forEachIndexed { index, row ->
            if (index > 0) HorizontalDivider(color = ComposeAppTheme.colors.borderDivider)
            NetworkListRow(row, actions)
        }
    }
}

@Composable
internal fun NetworkListRow(row: NetworkRow, actions: CoinPageActions) {
    Row(Modifier.fillMaxWidth().height(64.dp).testTag("onetwork"), verticalAlignment = Alignment.CenterVertically) {
        Row(
            modifier = Modifier.weight(1f).fillMaxHeight().testTag("onet").clickable { actions.onOpenNetwork(row) },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(11.dp),
        ) {
            NetworkAvatar(row.imageUrl)
            Column(Modifier.weight(1f)) {
                MarketText(row.name, ComposeAppTheme.typography.subhead1, ComposeAppTheme.colors.textPrimary, 20)
                MarketText(
                    text = row.contract?.shortened() ?: stringResource(Res.string.coin_main_network),
                    style = ComposeAppTheme.typography.subhead2,
                    color = ComposeAppTheme.colors.textSecondary,
                    lineHeight = 18,
                )
            }
            MarketIcon(Res.drawable.ic_market_chevron_right, ComposeAppTheme.colors.iconSecondary, 16.dp)
        }
        if (row.walletState.hasAction) {
            Spacer(Modifier.width(6.dp))
            NetworkActionButton(row, actions)
        }
    }
}

/** A network without a picture gets the common sign of networks. */
@Composable
internal fun NetworkAvatar(imageUrl: String?) {
    if (imageUrl != null) return CoinAvatar(imageUrl, 32)
    Box(
        Modifier.size(32.dp).background(ComposeAppTheme.colors.borderDivider, CircleShape),
        contentAlignment = Alignment.Center,
    ) { MarketIcon(Res.drawable.ic_market_layers, ComposeAppTheme.colors.textPrimary, 19.dp) }
}

internal val NetworkWalletState.hasAction
    get() = this != NetworkWalletState.Unavailable && this != NetworkWalletState.Loading

internal fun String.shortened(): String = if (length > 18) "${take(7)}…${takeLast(6)}" else this

@Composable
private fun NetworkActionButton(row: NetworkRow, actions: CoinPageActions) {
    val isHeld = row.walletState != NetworkWalletState.NotAdded
    val colors = ComposeAppTheme.colors
    Box(contentAlignment = Alignment.Center) {
        Box(Modifier.size(34.dp).background(colors.backgroundBase, CircleShape))
        MarketIconButton(
            icon = if (isHeld) Res.drawable.ic_market_wallet else Res.drawable.ic_market_wallet_minimal,
            label = stringResource(if (isHeld) Res.string.coin_in_wallet else Res.string.coin_add_to_wallet),
            tint = if (isHeld) colors.brandDefault else colors.iconSecondary,
            size = 44.dp, iconSize = 20.dp,
            onClick = { actions.onNetworkAction(row) },
            modifier = Modifier.testTag("oadd"),
        )
        if (!isHeld) {
            MarketIcon(
                Res.drawable.ic_market_plus, colors.brandDefault, 14.dp,
                Modifier.align(Alignment.BottomEnd).padding(end = 4.dp, bottom = 5.dp).size(14.dp)
                    .background(colors.surfacePrimary, CircleShape),
            )
        }
    }
}

@Composable
private fun AboutPanel(state: CoinPageState, ui: CoinPageUi, actions: CoinPageActions) {
    val about = state.about
    Panel("oinfo") {
        PanelHead(stringResource(Res.string.coin_about_title, state.coin.symbol))
        about.description?.let {
            MarketText(
                it, ComposeAppTheme.typography.subhead2, ComposeAppTheme.colors.textPrimary, 22,
                Modifier.testTag("odescription"), maxLines = 6,
            )
        }
        if (about.categories.isNotEmpty()) CategoryTags(about.categories)
        FaqRows(state, ui, actions)
    }
}

@Composable
private fun CategoryTags(categories: List<String>) {
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 16.dp).testTag("otags"),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        categories.forEach { tag ->
            Box(
                Modifier.clip(RoundedCornerShape(8.dp)).background(ComposeAppTheme.colors.backgroundBase)
                    .padding(horizontal = 8.dp, vertical = 5.dp),
            ) { MarketText(tag, ComposeAppTheme.typography.caption, ComposeAppTheme.colors.textSecondary, 16) }
        }
    }
}

private class FaqItem(
    val title: String,
    val answer: String,
    val linkLabel: String,
    val onLink: () -> Unit,
)

@Composable
private fun FaqRows(state: CoinPageState, ui: CoinPageUi, actions: CoinPageActions) {
    val faq = state.about.faq
    val symbol = state.coin.symbol
    val items = listOfNotNull(
        faq.topMarket?.let {
            FaqItem(
                stringResource(Res.string.coin_faq_top_market, symbol),
                stringResource(Res.string.coin_top_market_answer, it.exchange, it.pair, it.share),
                stringResource(Res.string.coin_link_all_markets), actions.onOpenMarkets,
            )
        },
        faq.dayPrice?.let {
            FaqItem(
                stringResource(Res.string.coin_faq_day_price),
                stringResource(Res.string.coin_day_price_answer, it.from, it.to, it.change),
                stringResource(Res.string.coin_link_day_chart), actions.onOpenDayChart,
            )
        },
        faq.circulatingSupply?.let {
            FaqItem(
                stringResource(Res.string.coin_faq_circulating, symbol), it,
                stringResource(Res.string.coin_link_emission), actions.onOpenAnalytics,
            )
        },
    )
    items.forEachIndexed { index, item ->
        FaqRow(item, index, ui.openedAnswer == index) { ui.toggleAnswer(index) }
    }
}

@Composable
private fun FaqRow(item: FaqItem, index: Int, isOpen: Boolean, onToggle: () -> Unit) {
    Column(Modifier.fillMaxWidth().testTag("ofaq")) {
        HorizontalDivider(color = ComposeAppTheme.colors.borderDivider)
        Row(
            modifier = Modifier.fillMaxWidth().height(52.dp).testTag("ofaq:$index").clickable(onClick = onToggle),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MarketText(
                item.title, ComposeAppTheme.typography.subhead2, ComposeAppTheme.colors.textPrimary, 18,
                Modifier.weight(1f),
            )
            MarketIcon(
                if (isOpen) Res.drawable.ic_market_chevron_up else Res.drawable.ic_market_chevron_down,
                ComposeAppTheme.colors.iconSecondary, 17.dp,
            )
        }
        if (isOpen) {
            MarketText(
                item.answer, ComposeAppTheme.typography.subhead2, ComposeAppTheme.colors.textSecondary, 22,
                Modifier.testTag("answer:$index"), maxLines = 4,
            )
            Row(
                Modifier.fillMaxWidth().height(40.dp).testTag("answerLink:$index").clickable(onClick = item.onLink),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                MarketText(item.linkLabel, ComposeAppTheme.typography.subhead1, ComposeAppTheme.colors.brandDefault, 17)
                MarketIcon(Res.drawable.ic_market_arrow_right, ComposeAppTheme.colors.brandDefault, 16.dp)
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

@Composable
private fun LinksPanel(about: CoinAbout, actions: CoinPageActions) {
    val divider = ComposeAppTheme.colors.borderDivider
    Panel("olinks") {
        PanelHead(stringResource(Res.string.coin_links_title))
        about.links.forEachIndexed { index, group ->
            InfoRow(
                tag = "orefs",
                icon = group.kind.icon(),
                label = stringResource(group.kind.title(group.links.size)),
                value = group.links.first().host + if (group.links.size > 1) " +${group.links.size - 1}" else "",
                onClick = { actions.onOpenLinks(group) },
                modifier = if (index > 0) Modifier.topDivider(divider) else Modifier,
            )
        }
        InfoRow(
            "oid", Res.drawable.ic_market_braces, stringResource(Res.string.coin_api_id), about.apiId,
            onClick = { actions.onCopy(about.apiId) },
            modifier = if (about.links.isEmpty()) Modifier else Modifier.topDivider(divider),
        )
    }
}

internal fun LinkGroupKind.icon(): DrawableResource = when (this) {
    LinkGroupKind.Websites -> Res.drawable.ic_market_globe
    LinkGroupKind.Explorers -> Res.drawable.ic_market_blocks
    LinkGroupKind.Community -> Res.drawable.ic_market_users
    LinkGroupKind.SourceCode -> Res.drawable.ic_market_code
}

internal fun LinkGroupKind.title(count: Int): StringResource = when (this) {
    LinkGroupKind.Websites -> if (count > 1) Res.string.coin_group_websites else Res.string.coin_group_website
    LinkGroupKind.Explorers -> Res.string.coin_group_explorers
    LinkGroupKind.Community -> Res.string.coin_group_community
    LinkGroupKind.SourceCode -> Res.string.coin_group_source
}
