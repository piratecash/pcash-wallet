package cash.p.terminal.modules.coin.page

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import cash.p.terminal.modules.market.chart.RangeSelection
import cash.p.terminal.modules.market.chart.TimeRange
import cash.p.terminal.modules.market.converter.ConverterEvent
import cash.p.terminal.modules.market.converter.ConverterSide
import cash.p.terminal.modules.market.converter.ConverterUnit
import cash.p.terminal.network.data.entity.ChartPeriod
import io.horizontalsystems.core.helpers.DateHelper
import java.math.BigDecimal

/** What only the screen knows: view options of the chart, the pinned price and the open answer. */
@Stable
class CoinPageUi {
    var showExtremes by mutableStateOf(true)
    var showCurrent by mutableStateOf(true)
    var isRangeSelectable by mutableStateOf(false)
    var selection by mutableStateOf(RangeSelection())
    var isExpanded by mutableStateOf(false)
    var isScaleJoined by mutableStateOf(false)
    var hiddenBounds by mutableStateOf(emptySet<ChartLineKind>())
    var isPriceCompact by mutableStateOf(true)
    var openedAnswer by mutableStateOf(NO_ANSWER)

    /** The page has to scroll to the converter as soon as it is drawn. */
    var isConverterRequested by mutableStateOf(false)
        private set

    /** Another tab, coin or chart was opened: the page is shown from its top. */
    var isTopRequested by mutableStateOf(false)
        private set

    /** The handles are shown after "Range selection" is switched on and in the expanded chart. */
    val hasRangeStrip get() = isRangeSelectable || isExpanded

    fun visibleRange(whole: TimeRange?): TimeRange? =
        whole?.let { if (hasRangeStrip) selection.toTimeRange(it) else it }

    fun resetRange() {
        selection = RangeSelection()
    }

    fun requestTop() {
        isExpanded = false
        isTopRequested = true
    }

    fun onTopShown() {
        isTopRequested = false
    }

    fun requestConverter() {
        isExpanded = false
        isTopRequested = false
        isConverterRequested = true
    }

    /** The first step back from the expanded chart only collapses it. */
    fun goBack(leavePage: () -> Unit) {
        if (isExpanded) isExpanded = false else leavePage()
    }

    fun onConverterShown() {
        isConverterRequested = false
    }

    fun toggleBounds(kind: ChartLineKind) {
        hiddenBounds = if (kind in hiddenBounds) hiddenBounds - kind else hiddenBounds + kind
    }

    fun toggleAnswer(index: Int) {
        openedAnswer = if (openedAnswer == index) NO_ANSWER else index
    }

    companion object {
        const val NO_ANSWER = -1
    }
}

/** Everything the page can do; the page that shows it decides what each action means. */
class CoinPageActions(
    val onBack: () -> Unit = {},
    val onShare: () -> Unit = {},
    /** Null while the Markets tab, and with it the watchlist, is switched off. */
    val onToggleFavorite: (() -> Unit)? = {},
    val onSelectTab: (CoinPageTab) -> Unit = {},
    val onSelectPeriod: (ChartPeriod) -> Unit = {},
    val onSelectMode: (ChartMode) -> Unit = {},
    val onOpenCoin: (String) -> Unit = {},
    val onOpenRankList: () -> Unit = {},
    val onCompare: () -> Unit = {},
    val onReplaceSide: (PairSide) -> Unit = {},
    val onSwapSides: () -> Unit = {},
    val onCloseComparison: () -> Unit = {},
    val onToggleLine: (ChartLineKind) -> Unit = {},
    val onOpenChartSettings: () -> Unit = {},
    val onExplainChange: () -> Unit = {},
    val onOpenWallet: () -> Unit = {},
    val onOpenNetworks: () -> Unit = {},
    val onOpenNetwork: (NetworkRow) -> Unit = {},
    val onNetworkAction: (NetworkRow) -> Unit = {},
    val onOpenLinks: (LinkGroup) -> Unit = {},
    val onOpenLink: (String) -> Unit = {},
    val onCopy: (String) -> Unit = {},
    val onOpenAnalytics: () -> Unit = {},
    val onOpenMarkets: () -> Unit = {},
    val onOpenDayChart: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onConverterEvent: (ConverterEvent) -> Unit = {},
    val onInsertBalance: (ConverterSide) -> Unit = {},
    val onConvertBalance: () -> Unit = {},
    val onPickConverterUnit: (ConverterSide) -> Unit = {},
    val onRefreshConverter: () -> Unit = {},
    val onSelectAnalysisPeriod: (ChartPeriod) -> Unit = {},
    val onOpenChart: (coinB: String?, period: ChartPeriod) -> Unit = { _, _ -> },
    val onOpenRankChart: (ChartPeriod) -> Unit = {},
    val onToggleQuote: (String) -> Unit = {},
    val onApplyMarketsSettings: (MarketsSettings) -> Unit = {},
    val onShowMoreMarkets: () -> Unit = {},
    val onOpenConverter: (ConverterUnit) -> Unit = {},
    val onOpenAnalyticsHelp: (AnalyticsHelp) -> Unit = {},
    val onOpenMarketsHelp: () -> Unit = {},
    val onOpenMarketsSettings: () -> Unit = {},
    val onOpenQuotes: () -> Unit = {},
    val onOpenMarket: (CoinMarketRow) -> Unit = {},
    /** Null unless the app can stake the coin of the page. */
    val onOpenStaking: (() -> Unit)? = null,
)

/** Numbers as the page writes them. */
interface CoinPageTexts {
    fun chartText(kind: ChartLineKind, value: Double): String

    /** [value] is in the currency of the app. */
    fun priceText(value: BigDecimal): String

    /** An amount of [unit] without its ticker. */
    fun amountText(value: BigDecimal, unit: ConverterUnit): String
}

/** The hour for short periods, the day for medium ones, the month for long ones. */
fun chartTimeText(period: ChartPeriod, epochSeconds: Long): String = when (period) {
    ChartPeriod.HOUR, ChartPeriod.DAY -> DateHelper.timeOfEpochSeconds(epochSeconds)
    ChartPeriod.WEEK, ChartPeriod.MONTH -> DateHelper.formatEpochSeconds(epochSeconds, "d.MM")
    ChartPeriod.YEAR, ChartPeriod.MAX -> DateHelper.formatEpochSeconds(epochSeconds, "MMM yy")
}
