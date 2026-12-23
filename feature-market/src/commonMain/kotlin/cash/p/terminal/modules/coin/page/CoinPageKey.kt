package cash.p.terminal.modules.coin.page

import cash.p.terminal.modules.market.converter.QUOTE_CODES
import cash.p.terminal.modules.market.picker.PickerPurpose
import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.ui_compose.CoinFragmentInput

enum class CoinPageTab { Overview, Analytics, Markets }

enum class ChartMode { Price, Rank, Hybrid }

enum class PairSide { A, B }

enum class ChartLineKind { PriceA, PriceB, Ratio, RankA, RankB }

/** Everything the user chose: what is loaded and shown depends on this value only. */
data class CoinPageKey(
    val coinA: String,
    val coinB: String? = null,
    val period: ChartPeriod = ChartPeriod.DAY,
    val mode: ChartMode = ChartMode.Price,
    val tab: CoinPageTab = CoinPageTab.Overview,
    /** The analytics have a period of their own. */
    val analysisPeriod: ChartPeriod = ChartPeriod.DAY,
) {
    val coins get() = listOfNotNull(coinA, coinB)

    /** The hybrid chart is about one coin: the pair is kept but not shown. */
    val isComparing get() = coinB != null && mode != ChartMode.Hybrid

    /** What the change next to the price is about. */
    val headerPeriod
        get() = when (tab) {
            CoinPageTab.Overview -> period
            CoinPageTab.Analytics -> analysisPeriod
            CoinPageTab.Markets -> ChartPeriod.DAY
        }

    /** Ranks have no hourly history, and a coin is never compared with itself. */
    fun normalized() = copy(
        coinB = coinB?.takeIf { it != coinA },
        period = if (canSelect(period)) period else ChartPeriod.DAY,
    )

    fun canSelect(period: ChartPeriod) = period != ChartPeriod.HOUR || mode == ChartMode.Price

    fun withSide(side: PairSide, id: String): CoinPageKey = when {
        id in coins -> this
        side == PairSide.A -> copy(coinA = id)
        else -> copy(coinB = id)
    }

    fun swapped() = if (coinB == null) this else copy(coinA = coinB, coinB = coinA)

    /** The picker for [side]: the coin of the other side is not offered, the one [side] holds is marked. */
    fun comparePurpose(side: PairSide) = PickerPurpose.CompareWith(
        opposite = if (side == PairSide.B) coinA else coinB ?: coinA,
        current = if (side == PairSide.A) coinA else coinB,
        period = period,
    )

    /** A chart asked for from another tab; without [coinB] it is about the coin alone. */
    fun withChart(coinB: String?, period: ChartPeriod, mode: ChartMode = ChartMode.Price) =
        copy(coinB = coinB, period = period, mode = mode, tab = CoinPageTab.Overview)
}

fun CoinFragmentInput.toPageKey() = CoinPageKey(
    coinA = coinUid,
    coinB = compareUid,
    period = ChartPeriod.entries.find { it.name == period } ?: ChartPeriod.DAY,
    mode = ChartMode.entries.find { it.name == mode } ?: ChartMode.Price,
    tab = CoinPageTab.entries.find { it.name == tab } ?: CoinPageTab.Overview,
)

internal data class SeriesKey(val id: String, val period: ChartPeriod, val isRank: Boolean = false)

internal fun CoinPageKey.chartSeries(): List<SeriesKey> = when (mode) {
    ChartMode.Price -> coins.map { SeriesKey(it, period) }
    ChartMode.Rank -> coins.map { SeriesKey(it, period, isRank = true) }
    ChartMode.Hybrid -> listOf(SeriesKey(coinA, period), SeriesKey(coinA, period, isRank = true))
}

internal val PAIR_PERIODS = listOf(ChartPeriod.DAY, ChartPeriod.WEEK, ChartPeriod.MONTH)

/** The coins the analytics compare the coin with: the added one, BTC and ETH. */
internal fun CoinPageKey.pairCoins(): List<String> = (listOfNotNull(coinB) + QUOTE_CODES.keys).distinct() - coinA

private fun CoinPageKey.analysisSeries(): List<SeriesKey> {
    if (tab != CoinPageTab.Analytics) return emptyList()
    val pairs = (listOf(coinA) + pairCoins()).flatMap { id -> PAIR_PERIODS.map { SeriesKey(id, it) } }
    return listOf(SeriesKey(coinA, analysisPeriod)) + pairs
}

/** What is on the screen comes first, then the other periods the comparison table is counted from. */
internal fun CoinPageKey.neededSeries(): List<SeriesKey> {
    val table = if (isComparing) ChartPeriod.entries.flatMap { p -> coins.map { SeriesKey(it, p) } } else emptyList()
    return (analysisSeries() + chartSeries() + table).distinct()
}
