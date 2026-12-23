package cash.p.terminal.modules.coin.page

import cash.p.terminal.modules.market.chart.ChartSeries
import cash.p.terminal.modules.market.chart.TimeRange
import cash.p.terminal.modules.market.home.GAP
import cash.p.terminal.modules.market.home.HoldingCell
import cash.p.terminal.modules.market.home.LoadStatus
import cash.p.terminal.modules.market.home.Trend
import cash.p.terminal.network.data.entity.ChartPeriod

enum class CoinStatus { Loading, Content, NotFound, Error }

/** Ready text of a change; [GAP] when the value is missing. */
data class ChangeCell(val text: String, val trend: Trend)

/** Texts are [GAP] while there is no value. [symbol] is the coin id until the coin is loaded. */
data class CoinHeader(
    val id: String,
    val status: CoinStatus,
    val symbol: String,
    val name: String?,
    val imageUrl: String?,
    val rank: Int?,
    val price: String,
    /** For the period of the open tab. */
    val change: ChangeCell,
    val isFavorite: Boolean,
)

data class BitcoinPrice(val btc: String, val satoshi: String)

data class CoinChartLine(val kind: ChartLineKind, val name: String, val series: ChartSeries)

data class LegendItem(val kind: ChartLineKind, val name: String, val isVisible: Boolean)

enum class ChartNotice { SelectLines, NoCommonData, NoData }

/** On an error or while something is loading [lines] holds the series that are already there. */
data class CoinChartState(
    val lines: List<CoinChartLine>,
    /** The whole period; null without lines. */
    val range: TimeRange?,
    val status: LoadStatus,
    val notice: ChartNotice?,
    /** Empty when there is nothing to switch. */
    val legend: List<LegendItem>,
)

/** Null [coinB] and [ratio] outside a comparison. */
data class ChangeRow(
    val period: ChartPeriod,
    val coinA: ChangeCell,
    val coinB: ChangeCell?,
    val ratio: ChangeCell?,
    val canSelect: Boolean,
)

/** [rate] is how many coins B one coin A costs at the end of the chosen period. */
data class ComparisonState(val coinB: CoinHeader, val rate: String, val change: ChangeCell)

data class MarketFacts(val rank: Int?, val marketCap: String, val volume24h: String)

data class CoinPageState(
    val key: CoinPageKey,
    val currencyCode: String,
    val coin: CoinHeader,
    /** Null for BTC itself and for a coin without such a price. */
    val bitcoinPrice: BitcoinPrice?,
    /** Neighbours by rank; null at the ends of the list. */
    val previousCoinId: String?,
    val nextCoinId: String?,
    val chart: CoinChartState,
    val changes: List<ChangeRow>,
    /** Null outside a comparison, also while the hybrid chart hides it. */
    val comparison: ComparisonState?,
    /** Null when the coin is not in the wallet. */
    val holding: HoldingCell?,
    val facts: MarketFacts,
    /** Null outside its tab. */
    val analytics: CoinAnalytics?,
    /** Null outside its tab. */
    val markets: CoinMarkets?,
    val networks: List<NetworkRow>,
    val about: CoinAbout,
    val shareUrl: String,
) {
    /** The wallet panel has something to show: the balance or a network to add. */
    val hasWalletPanel get() = holding != null || networks.any { it.walletState != NetworkWalletState.Unavailable }
}
