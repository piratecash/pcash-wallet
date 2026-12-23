package cash.p.terminal.modules.coin.page

import cash.p.terminal.modules.market.converter.ConverterController
import cash.p.terminal.modules.market.converter.ConverterSide
import cash.p.terminal.modules.market.converter.ConverterUnit
import cash.p.terminal.network.data.entity.ChartPeriod
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** What the "Analytics" and "Markets" tabs of the coin page can do. */
class CoinTabActions internal constructor(
    private val model: MutableStateFlow<CoinPageModel>,
    private val converter: ConverterController,
) {
    fun onSelectTab(tab: CoinPageTab) = changeKey { it.copy(tab = tab) }

    fun onSelectAnalysisPeriod(period: ChartPeriod) = changeKey { it.copy(analysisPeriod = period) }

    /** Shows the pair with [coinB] on the "Overview" tab, or the price of the coin alone when it is null. */
    fun onOpenChart(coinB: String?, period: ChartPeriod) = openChart { it.withChart(coinB, period) }

    fun onOpenRankChart(period: ChartPeriod) = openChart { it.withChart(coinB = null, period, ChartMode.Rank) }

    /** Asking for the same quote again shows all pairs. */
    fun onToggleQuote(quote: String) = changeMarkets { it.copy(quote = quote.takeIf { _ -> it.quote != quote }) }

    fun onApplyMarketsSettings(settings: MarketsSettings) = changeMarkets { settings }

    fun onShowMoreMarkets() = model.update { it.copy(shownMarkets = it.shownMarkets + MARKETS_PORTION) }

    /** Fills the converter of the "Overview" tab with the coin and [unit] of a [CoinMarketRow]. */
    fun onOpenConverter(unit: ConverterUnit) {
        val (coin, currency) = model.value.converterPair() ?: return
        converter.open(coin, unit, base = currency)
        onSelectTab(CoinPageTab.Overview)
    }

    /** Starts the converter over with the whole balance of the coin. */
    fun onConvertBalance() {
        val (coin, currency) = model.value.converterPair() ?: return
        converter.open(coin, currency)
        converter.insertBalance(ConverterSide.Top)
    }

    /** The chart was asked for, so it is shown even if its line had been hidden. */
    private fun openChart(change: (CoinPageKey) -> CoinPageKey) =
        model.update { it.withKey(change(it.key)).copy(visibleLines = CoinPageModel.DEFAULT_LINES) }

    private fun changeKey(change: (CoinPageKey) -> CoinPageKey) = model.update { it.withKey(change(it.key)) }

    private fun changeMarkets(change: (MarketsSettings) -> MarketsSettings) =
        model.update { it.withMarketsSettings(change(it.marketsSettings)) }
}
