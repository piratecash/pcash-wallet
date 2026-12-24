package cash.p.terminal.modules.coin.page

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import cash.p.terminal.core.IClipboardManager
import cash.p.terminal.modules.market.MarketPages
import cash.p.terminal.modules.market.converter.ConverterEvent
import cash.p.terminal.modules.market.converter.ConverterSide
import cash.p.terminal.modules.market.converter.ConverterUnit
import cash.p.terminal.wallet.StackingType
import cash.p.terminal.modules.market.picker.PickerPurpose
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.resources.Hud_Text_Copied
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.coin_link_copied
import cash.p.terminal.ui_compose.components.LocalHudMessenger
import cash.p.terminal.ui_compose.components.LocalUrlOpener
import cash.p.terminal.ui_compose.components.rememberTextShare
import cash.p.terminal.wallet.navigation.WalletPages
import io.horizontalsystems.core.MarketSettingsStore
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

/** Wires the screen to the view model, the navigation and the platform; the sheets build their own with theirs. */
@Composable
internal fun rememberCoinPageActions(
    navigation: HSNavigation,
    viewModel: CoinPageViewModel,
    ui: CoinPageUi,
    coinId: String,
): CoinPageActions {
    val share = rememberTextShare()
    val hud = LocalHudMessenger.current
    val urlOpener = LocalUrlOpener.current
    val clipboard = koinInject<IClipboardManager>()
    val walletPages = koinInject<WalletPages>()
    val marketPages = koinInject<MarketPages>()
    val isWatchlistEnabled = koinInject<MarketSettingsStore>().marketsTabEnabled
    val copied = stringResource(Res.string.Hud_Text_Copied)
    val linkCopied = stringResource(Res.string.coin_link_copied)
    return remember(
        navigation, viewModel, ui, share, hud, urlOpener, clipboard, walletPages, marketPages, isWatchlistEnabled,
        copied, linkCopied, coinId,
    ) {
        viewModel.flow(navigation, ui, walletPages, marketPages).actions(
            isWatchlistEnabled = isWatchlistEnabled,
            coinId = coinId,
            onShare = {
                val url = viewModel.uiState.value.shareUrl
                if (share.isAvailable) {
                    share.share(url)
                } else {
                    clipboard.copyText(url)
                    hud.showSuccess(linkCopied)
                }
            },
            onCopy = {
                clipboard.copyText(it)
                hud.showSuccess(copied)
            },
            onOpenLink = urlOpener::open,
        )
    }
}

private fun CoinPageViewModel.flow(
    navigation: HSNavigation,
    ui: CoinPageUi,
    walletPages: WalletPages,
    marketPages: MarketPages,
) = CoinPageFlow(navigation, this, ui, walletPages, marketPages)

private fun ConverterUnit.coinId() = (this as? ConverterUnit.Coin)?.id

private class CoinPageFlow(
    private val navigation: HSNavigation,
    private val viewModel: CoinPageViewModel,
    private val ui: CoinPageUi,
    private val walletPages: WalletPages,
    private val marketPages: MarketPages,
) {
    private val state get() = viewModel.uiState.value

    fun actions(
        isWatchlistEnabled: Boolean,
        coinId: String,
        onShare: () -> Unit,
        onCopy: (String) -> Unit,
        onOpenLink: (String) -> Unit,
    ) = CoinPageActions(
        onBack = { ui.goBack(navigation::navigateUpSafely) },
        onShare = onShare,
        onToggleFavorite = viewModel::onToggleFavorite.takeIf { isWatchlistEnabled },
        onSelectTab = ::openTab,
        onSelectPeriod = viewModel::onSelectPeriod,
        onSelectMode = viewModel::onSelectMode,
        onOpenCoin = ::openCoin,
        onOpenRankList = ::openRankList,
        onCompare = { openComparePicker(null) },
        onReplaceSide = ::openComparePicker,
        onSwapSides = viewModel::onSwapSides,
        onCloseComparison = viewModel::onCloseComparison,
        onToggleLine = viewModel::onToggleLine,
        onOpenChartSettings = { navigation.slideFromBottom(ChartSettingsSheet(viewModel, ui)) },
        onExplainChange = { navigation.slideFromBottom(ExplainSheet(viewModel, ui)) },
        onOpenWallet = { navigation.slideFromBottom(WalletSheet(viewModel, ui)) },
        onOpenNetworks = { navigation.slideFromBottom(NetworksSheet(viewModel, ui)) },
        onOpenNetwork = { navigation.slideFromBottom(NetworkSheet(viewModel, ui, it.id)) },
        onNetworkAction = ::onNetworkAction,
        onOpenLinks = { navigation.slideFromBottom(LinksSheet(viewModel, ui, it)) },
        onOpenLink = onOpenLink,
        onCopy = onCopy,
        onOpenAnalytics = { openTab(CoinPageTab.Analytics) },
        onOpenMarkets = { openTab(CoinPageTab.Markets) },
        onOpenDayChart = { openChart(null, ChartPeriod.DAY) },
        onRetry = viewModel::onRetry,
        onConverterEvent = viewModel.converter::onEvent,
        onInsertBalance = viewModel.converter::insertBalance,
        onConvertBalance = viewModel.tabs::onConvertBalance,
        onPickConverterUnit = ::openConverterPicker,
        onRefreshConverter = viewModel.converter::refresh,
        onSelectAnalysisPeriod = viewModel.tabs::onSelectAnalysisPeriod,
        onOpenChart = ::openChart,
        onOpenRankChart = ::openRankChart,
        onToggleQuote = viewModel.tabs::onToggleQuote,
        onApplyMarketsSettings = viewModel.tabs::onApplyMarketsSettings,
        onShowMoreMarkets = viewModel.tabs::onShowMoreMarkets,
        onOpenConverter = ::openConverterFromMarket,
        onOpenAnalyticsHelp = { navigation.slideFromBottom(AnalyticsHelpSheet(viewModel, ui, it)) },
        onOpenMarketsHelp = { navigation.slideFromBottom(MarketsHelpSheet(viewModel, ui)) },
        onOpenMarketsSettings = { navigation.slideFromBottom(MarketsSettingsSheet(viewModel, ui)) },
        onOpenQuotes = { navigation.slideFromBottom(QuoteSheet(viewModel, ui)) },
        onOpenMarket = { navigation.slideFromBottom(MarketSheet(viewModel, ui, it)) },
        onOpenStaking = openStaking(coinId),
    )

    /** Null when the coin is not staked in the app or the platform has no staking screen. */
    private fun openStaking(coinId: String): (() -> Unit)? {
        val uid = StackingType.ofCoin(coinId)?.coinUid ?: return null
        marketPages.staking(uid) ?: return null
        return { marketPages.staking(uid)?.let(navigation::slideFromRight) }
    }

    private fun openTab(tab: CoinPageTab) {
        viewModel.tabs.onSelectTab(tab)
        ui.requestTop()
    }

    private fun openCoin(id: String) {
        viewModel.onOpenCoin(id)
        ui.requestTop()
    }

    private fun openChart(coinB: String?, period: ChartPeriod) {
        viewModel.tabs.onOpenChart(coinB, period)
        ui.requestTop()
    }

    private fun openRankChart(period: ChartPeriod) {
        viewModel.tabs.onOpenRankChart(period)
        ui.requestTop()
    }

    private fun openConverterFromMarket(unit: ConverterUnit) {
        viewModel.tabs.onOpenConverter(unit)
        ui.requestConverter()
    }

    private fun openRankList() {
        val purpose = PickerPurpose.ByRank(state.coin.id, state.coin.rank)
        val sheet = CoinPickerSheet(PickerGoal.Rank, purpose, state) { it.coinId()?.let(::openCoin) }
        navigation.slideFromBottom(sheet)
    }

    /** Without a side the second coin is added, or replaced when there is one. */
    private fun openComparePicker(side: PairSide?) {
        val target = side ?: PairSide.B
        navigation.slideFromBottom(
            CoinPickerSheet(PickerGoal.Compare(side), state.key.comparePurpose(target), state) {
                it.coinId()?.let { id -> viewModel.onSelectSide(target, id) }
            },
        )
    }

    private fun openConverterPicker(side: ConverterSide) {
        val converter = viewModel.converter.uiState.value?.converter ?: return
        val purpose = PickerPurpose.ConvertTo(converter.unitAt(side.opposite), converter.unitAt(side))
        navigation.slideFromBottom(
            CoinPickerSheet(PickerGoal.Converter(side), purpose, state) {
                viewModel.converter.onEvent(ConverterEvent.SelectUnit(side, it))
            },
        )
    }

    private fun onNetworkAction(row: NetworkRow) {
        when (row.walletState) {
            NetworkWalletState.NotAdded, NetworkWalletState.CanHide -> navigation.slideFromBottom(
                ConfirmNetworkSheet(viewModel, ui, row.id, isHide = row.walletState == NetworkWalletState.CanHide) {
                    navigation.slideFromRight(walletPages.manageWallets())
                },
            )

            NetworkWalletState.InWallet, NetworkWalletState.BalanceUnknown ->
                row.wallet?.let { navigation.slideFromRight(walletPages.tokenBalance(it)) }

            NetworkWalletState.Unavailable, NetworkWalletState.Loading -> Unit
        }
    }
}
