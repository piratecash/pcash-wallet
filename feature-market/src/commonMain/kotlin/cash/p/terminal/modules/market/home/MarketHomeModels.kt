package cash.p.terminal.modules.market.home

import cash.p.terminal.modules.market.MarketModule.Tab
import cash.p.terminal.modules.market.SortingField
import cash.p.terminal.modules.market.settings.MarketMetric
import cash.p.terminal.network.data.entity.ChartPeriod
import java.math.BigDecimal

/** What stands in place of a missing value. */
const val GAP = "—"

enum class PickKind(val isMover: Boolean) {
    PCash(false), Volume(false), Gainers(true), Losers(true)
}

/** Rank cut-off of the movers picks; the server reads `-1` as "all coins". */
enum class RankLimit(val fromTop: Int) { Top100(100), Top500(500), Top1000(1000), All(-1) }

enum class Trend { Up, Down, Neutral }

enum class LoadStatus { Loading, Content, Error }

enum class EmptyReason { NoFavorites, NoWalletAccount, NoWalletCoins, NothingFound }

/** Ready text of one metric. [primary] is [GAP] when the value is missing. */
data class MetricCell(val primary: String, val secondary: String? = null, val trend: Trend = Trend.Neutral)

/** Balance of a wallet row; for a hidden one no text exists at all. */
data class HoldingCell(
    val isHidden: Boolean,
    val value: String?,
    val amount: String?,
    val share: BigDecimal?,
    val isPartlyExcluded: Boolean,
)

data class MarketRow(
    val id: String,
    val symbol: String,
    val name: String,
    val imageUrl: String?,
    val rank: Int?,
    val isFavorite: Boolean,
    /** `false` for a wallet-only token that has no page. */
    val canOpen: Boolean,
    /** A metric absent from the map has not arrived yet; a loaded gap is [GAP]. */
    val cells: Map<MarketMetric, MetricCell>,
    /** `null`: no series (yet or the request failed). */
    val sparkline: List<Double>?,
    val holding: HoldingCell? = null,
)

data class ListState(
    val rows: List<MarketRow> = emptyList(),
    /** Error keeps the rows that are already loaded. */
    val status: LoadStatus = LoadStatus.Loading,
    val totalCount: Int = 0,
    val hasMore: Boolean = false,
    val nextPortion: Int = 0,
    val isLoadingMore: Boolean = false,
    val emptyReason: EmptyReason? = null,
)

/** [resetCount] grows when the query is set from outside the field. */
data class SearchState(val query: String, val foundCount: Int, val resetCount: Int = 0)

data class PickItem(
    val id: String,
    val symbol: String,
    val name: String,
    val imageUrl: String?,
    val rank: Int?,
    /** Price; the volume for the volume pick. */
    val primary: String,
    val change: String,
    val trend: Trend,
    val sparkline: List<Double>?,
)

data class PicksState(
    val items: List<PickItem> = emptyList(),
    val status: LoadStatus = LoadStatus.Loading,
    /** "All N": known only for the fixed P.CASH pick. */
    val totalCount: Int? = null,
)

data class WalletSummary(
    val total: String?,
    val change: String?,
    val changeTrend: Trend,
    /** Shown only for the visible rows when the total is visible. */
    val subtotal: String?,
)

data class MarketHomeState(
    val tab: Tab,
    val currencyCode: String,
    val period: ChartPeriod,
    val pick: PickKind,
    val rankLimit: RankLimit,
    val sorting: SortingField,
    val showCollections: Boolean,
    val showSparklines: Boolean,
    val metrics: List<MarketMetric>,
    val activeMetric: MarketMetric,
    /** Period of the row sparklines and of the coin page a row opens. */
    val rowPeriod: ChartPeriod,
    val maxPeriodAvailable: Boolean,
    val search: SearchState?,
    val picks: PicksState,
    val list: ListState,
    /** Only on the wallet tab and only when there is something to sum. */
    val walletSummary: WalletSummary?,
) {
    /** The metric a horizontal swipe over a row switches to; the set is a circle. */
    fun neighbourMetric(next: Boolean): MarketMetric {
        val index = metrics.indexOf(activeMetric) + if (next) 1 else -1
        return metrics[index.mod(metrics.size)]
    }
}
