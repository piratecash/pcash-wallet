package cash.p.terminal.modules.market

import cash.p.terminal.network.data.entity.ChartPeriod

object MarketModule {

    enum class Tab {
        Coins, Watchlist, Wallet;

        companion object {
            private val map = entries.associateBy(Tab::name)

            fun fromString(type: String?): Tab? = map[type]
        }
    }
}

enum class SortingField {
    HighestCap, LowestCap, HighestVolume, LowestVolume, TopGainers, TopLosers, HighestPrice, LowestPrice;

    companion object {
        private val map = entries.associateBy(SortingField::name)
        fun fromString(type: String?): SortingField? = map[type]
    }
}

inline fun <T, R : Comparable<R>> Iterable<T>.sortedByDescendingNullLast(crossinline selector: (T) -> R?): List<T> {
    return sortedWith(compareBy(nullsFirst(), selector)).sortedByDescending(selector)
}

inline fun <T, R : Comparable<R>> Iterable<T>.sortedByNullLast(crossinline selector: (T) -> R?): List<T> {
    return sortedWith(compareBy(nullsLast(), selector))
}

enum class TimeDuration(val period: ChartPeriod) {
    OneDay(ChartPeriod.DAY),
    SevenDay(ChartPeriod.WEEK),
    ThirtyDay(ChartPeriod.MONTH),
}
