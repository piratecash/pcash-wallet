package cash.p.terminal.modules.coin.page

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.modules.market.home.MarketIcon
import cash.p.terminal.modules.market.home.MarketSheetButton
import cash.p.terminal.modules.market.home.MarketSheetFrame
import cash.p.terminal.modules.market.home.MarketText
import cash.p.terminal.modules.market.home.SheetOption
import cash.p.terminal.modules.market.home.textActionClickable
import cash.p.terminal.resources.Button_Cancel
import cash.p.terminal.resources.Button_Done
import cash.p.terminal.resources.Button_GotIt
import cash.p.terminal.resources.Button_Hide
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.coin_add
import cash.p.terminal.resources.coin_add_to_wallet
import cash.p.terminal.resources.coin_chart_settings
import cash.p.terminal.resources.coin_confirm_add_text
import cash.p.terminal.resources.coin_confirm_add_title
import cash.p.terminal.resources.coin_confirm_hide_text
import cash.p.terminal.resources.coin_confirm_hide_title
import cash.p.terminal.resources.coin_confirm_scan_text
import cash.p.terminal.resources.coin_copy_address
import cash.p.terminal.resources.coin_explain_first
import cash.p.terminal.resources.coin_explain_second
import cash.p.terminal.resources.coin_explorer
import cash.p.terminal.resources.coin_in_wallet
import cash.p.terminal.resources.coin_main_network
import cash.p.terminal.resources.coin_main_network_text
import cash.p.terminal.resources.coin_network_subtitle
import cash.p.terminal.resources.coin_networks_title
import cash.p.terminal.resources.coin_option_current
import cash.p.terminal.resources.coin_option_extremes
import cash.p.terminal.resources.coin_option_range
import cash.p.terminal.resources.coin_option_whole_period
import cash.p.terminal.resources.coin_pair_rate_title
import cash.p.terminal.resources.coin_staking_sheet
import cash.p.terminal.resources.coin_to_converter_sheet
import cash.p.terminal.resources.coin_wallet_sheet_title
import cash.p.terminal.resources.ic_market_chevron_right
import cash.p.terminal.resources.ic_market_copy
import cash.p.terminal.resources.ic_market_globe
import cash.p.terminal.resources.ic_market_wallet
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.stringResource

@Composable
fun ChartSettingsSheetContent(ui: CoinPageUi, onClose: () -> Unit, modifier: Modifier = Modifier) {
    MarketSheetFrame(
        title = stringResource(Res.string.coin_chart_settings),
        onClose = onClose,
        modifier = modifier,
        footer = { MarketSheetButton(stringResource(Res.string.Button_Done), onClose) },
    ) {
        SheetOption(
            stringResource(Res.string.coin_option_extremes), ui.showExtremes, { ui.showExtremes = !ui.showExtremes },
        )
        SheetOption(
            stringResource(Res.string.coin_option_current), ui.showCurrent, { ui.showCurrent = !ui.showCurrent },
        )
        SheetOption(
            stringResource(Res.string.coin_option_range), ui.isRangeSelectable,
            { ui.isRangeSelectable = !ui.isRangeSelectable; ui.resetRange() },
        )
        if (ui.isRangeSelectable) {
            SheetOption(stringResource(Res.string.coin_option_whole_period), selected = false, onClick = ui::resetRange)
        }
    }
}

@Composable
fun NetworksSheetContent(
    state: CoinPageState,
    actions: CoinPageActions,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    MarketSheetFrame(stringResource(Res.string.coin_networks_title), onClose, modifier) {
        SheetSubtitle("${state.coin.name ?: state.coin.symbol} · ${state.coin.symbol}")
        state.networks.forEachIndexed { index, row ->
            if (index > 0) HorizontalDivider(color = ComposeAppTheme.colors.borderDivider)
            NetworkListRow(row, actions)
        }
    }
}

@Composable
private fun SheetSubtitle(text: String) {
    MarketText(
        text, ComposeAppTheme.typography.subhead2, ComposeAppTheme.colors.textSecondary, 18,
        Modifier.fillMaxWidth().padding(bottom = 10.dp).testTag("sheetSubtitle"),
    )
}

@Composable
private fun SheetText(text: String) {
    MarketText(
        text, ComposeAppTheme.typography.subhead2, ComposeAppTheme.colors.textPrimary, 22,
        Modifier.fillMaxWidth().padding(vertical = 8.dp).testTag("sheetText"), maxLines = 8,
    )
}

@Composable
fun NetworkSheetContent(
    row: NetworkRow,
    state: CoinPageState,
    actions: CoinPageActions,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    MarketSheetFrame(
        title = row.name,
        onClose = onClose,
        modifier = modifier,
        footer = if (row.walletState.hasAction) {
            { NetworkWalletButton(row, actions) }
        } else {
            null
        },
    ) {
        val kind = row.contract?.shortened() ?: stringResource(Res.string.coin_main_network)
        NetworkIdentity(row.imageUrl, stringResource(Res.string.coin_network_subtitle, state.coin.symbol, kind))
        Spacer(Modifier.height(8.dp))
        if (row.contract != null) ContractBlock(row.contract, actions) else MarketText(
            stringResource(Res.string.coin_main_network_text, state.coin.name ?: state.coin.symbol),
            ComposeAppTheme.typography.subhead2, ComposeAppTheme.colors.textSecondary, 21,
            Modifier.fillMaxWidth().testTag("odetail"), maxLines = 8,
        )
        Spacer(Modifier.height(12.dp))
        row.explorerUrl?.let { url ->
            InfoRow(
                "oexplore", Res.drawable.ic_market_globe, stringResource(Res.string.coin_explorer),
                url.hostOf(), { actions.onOpenLink(url) },
            )
        }
    }
}

@Composable
private fun NetworkIdentity(imageUrl: String?, subtitle: String) {
    Row(
        Modifier.fillMaxWidth().height(32.dp).testTag("osub"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        NetworkAvatar(imageUrl)
        MarketText(subtitle, ComposeAppTheme.typography.headline2, ComposeAppTheme.colors.textPrimary, 21)
    }
}

internal fun String.hostOf(): String = substringAfter("://").substringBefore('/').removePrefix("www.")

@Composable
private fun ContractBlock(contract: String, actions: CoinPageActions) {
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        MarketText(
            contract, ComposeAppTheme.typography.subhead2, ComposeAppTheme.colors.textPrimary, 20,
            Modifier.fillMaxWidth().testTag("oaddress"), maxLines = 3,
        )
        Row(
            Modifier.testTag("ocopy").height(44.dp).textActionClickable { actions.onCopy(contract) },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MarketIcon(Res.drawable.ic_market_copy, ComposeAppTheme.colors.brandDefault, 17.dp)
            MarketText(
                stringResource(Res.string.coin_copy_address), ComposeAppTheme.typography.subhead1,
                ComposeAppTheme.colors.brandDefault, 17,
            )
        }
    }
}

@Composable
private fun NetworkWalletButton(row: NetworkRow, actions: CoinPageActions) {
    val isHeld = row.walletState != NetworkWalletState.NotAdded
    MarketSheetButton(
        text = stringResource(if (isHeld) Res.string.coin_in_wallet else Res.string.coin_add_to_wallet),
        onClick = { actions.onNetworkAction(row) },
        icon = Res.drawable.ic_market_wallet,
    )
}

@Composable
fun WalletSheetContent(
    state: CoinPageState,
    actions: CoinPageActions,
    onToConverter: (() -> Unit)?,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val holding = state.holding
    val toConverter = onToConverter.takeIf { holding != null && !holding.isHidden }
    val onOpenStaking = actions.onOpenStaking
    MarketSheetFrame(
        title = stringResource(Res.string.coin_wallet_sheet_title, state.coin.symbol),
        onClose = onClose,
        modifier = modifier,
        footer = if (toConverter != null || onOpenStaking != null) {
            {
                toConverter?.let { MarketSheetButton(stringResource(Res.string.coin_to_converter_sheet), it) }
                onOpenStaking?.let {
                    val text = stringResource(Res.string.coin_staking_sheet, state.coin.symbol)
                    SheetLinkButton("ostake", text, null, it)
                }
            }
        } else {
            null
        },
    ) {
        holding?.let {
            HoldingLine(it)
            Spacer(Modifier.height(4.dp))
        }
        state.networks.forEachIndexed { index, row ->
            if (index > 0) HorizontalDivider(color = ComposeAppTheme.colors.borderDivider)
            NetworkListRow(row, actions)
        }
    }
}

@Composable
fun ConfirmNetworkSheetContent(
    row: NetworkRow,
    symbol: String,
    isHide: Boolean,
    onConfirm: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    needsScan: Boolean = false,
) {
    val text = when {
        isHide -> Res.string.coin_confirm_hide_text
        needsScan -> Res.string.coin_confirm_scan_text
        else -> Res.string.coin_confirm_add_text
    }
    MarketSheetFrame(
        title = stringResource(if (isHide) Res.string.coin_confirm_hide_title else Res.string.coin_confirm_add_title),
        onClose = onClose,
        modifier = modifier,
        footer = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MarketSheetButton(
                    stringResource(if (isHide) Res.string.Button_Hide else Res.string.coin_add), onConfirm,
                )
                SheetCancelButton(onClose)
            }
        },
    ) {
        SheetSubtitle(stringResource(Res.string.coin_network_subtitle, symbol, row.name))
        SheetText(stringResource(text))
    }
}

@Composable
private fun SheetCancelButton(onClick: () -> Unit) {
    Box(
        Modifier.testTag("cancel").fillMaxWidth().height(46.dp).clip(RoundedCornerShape(12.dp))
            .background(ComposeAppTheme.colors.backgroundBase).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        MarketText(
            stringResource(Res.string.Button_Cancel), ComposeAppTheme.typography.headline2,
            ComposeAppTheme.colors.textPrimary, 20,
        )
    }
}

@Composable
fun LinksSheetContent(
    group: LinkGroup,
    coinName: String,
    onOpen: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    MarketSheetFrame(stringResource(group.kind.title(group.links.size)), onClose, modifier) {
        SheetSubtitle("$coinName · p.cash")
        group.links.forEachIndexed { index, link ->
            if (index > 0) HorizontalDivider(color = ComposeAppTheme.colors.borderDivider)
            Row(
                modifier = Modifier.testTag("ourl").fillMaxWidth().height(54.dp).clickable { onOpen(link.url) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MarketIcon(group.kind.icon(), ComposeAppTheme.colors.textSecondary, 17.dp)
                Column(Modifier.weight(1f)) {
                    MarketText(link.host, ComposeAppTheme.typography.subhead1, ComposeAppTheme.colors.textPrimary, 20)
                    val path = link.url.substringAfter(link.host, "").trimStart('/')
                    if (path.isNotEmpty()) {
                        MarketText(path, ComposeAppTheme.typography.caption, ComposeAppTheme.colors.textSecondary, 16)
                    }
                }
                MarketIcon(Res.drawable.ic_market_chevron_right, ComposeAppTheme.colors.iconSecondary, 16.dp)
            }
        }
    }
}

@Composable
fun ExplainSheetContent(
    first: String,
    second: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    MarketSheetFrame(
        title = stringResource(Res.string.coin_pair_rate_title, first, second),
        onClose = onClose,
        modifier = modifier,
        footer = { MarketSheetButton(stringResource(Res.string.Button_GotIt), onClose) },
    ) {
        SheetText(stringResource(Res.string.coin_explain_first, first, second))
        SheetText(stringResource(Res.string.coin_explain_second, first, second))
    }
}

@Preview
@Composable
private fun CoinSheetsPreview() {
    ComposeAppTheme {
        Column(Modifier.size(360.dp, 560.dp)) {
            ChartSettingsSheetContent(CoinPageUi(), onClose = {})
        }
    }
}
