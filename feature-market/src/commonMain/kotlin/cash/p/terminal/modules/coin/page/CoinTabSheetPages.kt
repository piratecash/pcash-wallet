package cash.p.terminal.modules.coin.page

import androidx.compose.runtime.Composable
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.network.data.entity.ChartPeriod

internal class AnalyticsHelpSheet(
    viewModel: CoinPageViewModel,
    ui: CoinPageUi,
    private val section: AnalyticsHelp,
) : CoinStateSheet(viewModel, ui) {
    @Composable
    override fun Content(state: CoinPageState, actions: CoinPageActions, navigation: HSNavigation) =
        AnalyticsHelpSheetContent(section, state.coin.symbol, navigation::navigateUpSafely)
}

internal class MarketsHelpSheet(viewModel: CoinPageViewModel, ui: CoinPageUi) : CoinStateSheet(viewModel, ui) {
    @Composable
    override fun Content(state: CoinPageState, actions: CoinPageActions, navigation: HSNavigation) =
        MarketsHelpSheetContent(state.coin.symbol, navigation::navigateUpSafely)
}

internal class MarketsSettingsSheet(viewModel: CoinPageViewModel, ui: CoinPageUi) : CoinStateSheet(viewModel, ui) {
    @Composable
    override fun Content(state: CoinPageState, actions: CoinPageActions, navigation: HSNavigation) {
        val markets = state.markets ?: return
        MarketsSettingsSheetContent(
            settings = markets.settings,
            canFilterVerified = markets.canFilterVerified,
            currencyCode = state.currencyCode,
            symbol = state.coin.symbol,
            onApply = {
                actions.onApplyMarketsSettings(it)
                navigation.navigateUpSafely()
            },
            onReset = {
                actions.onApplyMarketsSettings(MarketsSettings())
                navigation.navigateUpSafely()
            },
            onClose = navigation::navigateUpSafely,
        )
    }
}

internal class QuoteSheet(viewModel: CoinPageViewModel, ui: CoinPageUi) : CoinStateSheet(viewModel, ui) {
    @Composable
    override fun Content(state: CoinPageState, actions: CoinPageActions, navigation: HSNavigation) {
        val markets = state.markets ?: return
        QuoteSheetContent(
            markets = markets,
            symbol = state.coin.symbol,
            onPick = {
                actions.onApplyMarketsSettings(markets.settings.copy(quote = it))
                navigation.navigateUpSafely()
            },
            onClose = navigation::navigateUpSafely,
        )
    }
}

/** Shows the row as it was when it was tapped. */
internal class MarketSheet(
    viewModel: CoinPageViewModel,
    ui: CoinPageUi,
    private val row: CoinMarketRow,
) : CoinStateSheet(viewModel, ui) {
    @Composable
    override fun Content(state: CoinPageState, actions: CoinPageActions, navigation: HSNavigation) =
        MarketSheetContent(
            row = row,
            onCompare = {
                actions.onOpenChart(it, ChartPeriod.DAY)
                navigation.navigateUpSafely()
            },
            onConvert = {
                actions.onOpenConverter(it)
                navigation.navigateUpSafely()
            },
            onClose = navigation::navigateUpSafely,
        )
}
