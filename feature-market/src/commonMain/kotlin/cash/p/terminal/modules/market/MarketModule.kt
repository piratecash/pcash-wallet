package cash.p.terminal.modules.market

import cash.p.terminal.core.getKoinInstance
import io.horizontalsystems.core.entities.Currency
import io.horizontalsystems.core.entities.CurrencyValue
import cash.p.terminal.modules.settings.appearance.PriceChangeInterval
import cash.p.terminal.wallet.entities.FullCoin
import cash.p.terminal.wallet.models.MarketInfo
import io.horizontalsystems.core.PriceChangeIntervalProvider
import java.math.BigDecimal

object MarketModule {

    enum class Tab {
        Coins, Watchlist, Wallet;

        companion object {
            private val map = entries.associateBy(Tab::name)

            fun fromString(type: String?): Tab? = map[type]
        }
    }
}

data class MarketItem(
    val fullCoin: FullCoin,
    val volume: CurrencyValue,
    val rate: CurrencyValue,
    val diff: BigDecimal?,
    val marketCap: CurrencyValue,
) {
    companion object {
        fun createFromCoinMarket(
            marketInfo: MarketInfo,
            currency: Currency,
            period: TimeDuration = TimeDuration.OneDay
        ): MarketItem {
            return MarketItem(
                fullCoin = marketInfo.fullCoin,
                volume = CurrencyValue(currency, marketInfo.totalVolume ?: BigDecimal.ZERO),
                rate = CurrencyValue(currency, marketInfo.price ?: BigDecimal.ZERO),
                diff = marketInfo.priceChangeValue(period),
                marketCap = CurrencyValue(currency, marketInfo.marketCap ?: BigDecimal.ZERO),
            )
        }
    }
}

/** `MarketItem` stores a missing cap, price or volume as zero; such a gap goes last in both directions. */
fun List<MarketItem>.sort(sortingField: SortingField) = when (sortingField) {
    SortingField.HighestCap -> sortedByDescendingNullLast { it.marketCap.positiveOrNull() }
    SortingField.LowestCap -> sortedByNullLast { it.marketCap.positiveOrNull() }
    SortingField.HighestVolume -> sortedByDescendingNullLast { it.volume.positiveOrNull() }
    SortingField.LowestVolume -> sortedByNullLast { it.volume.positiveOrNull() }
    SortingField.HighestPrice -> sortedByDescendingNullLast { it.rate.positiveOrNull() }
    SortingField.LowestPrice -> sortedByNullLast { it.rate.positiveOrNull() }
    SortingField.TopGainers -> sortedByDescendingNullLast { it.diff }
    SortingField.TopLosers -> sortedByNullLast { it.diff }
}

private fun CurrencyValue.positiveOrNull() = value.takeIf { it.signum() > 0 }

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

private fun MarketInfo.priceChangeValue(period: TimeDuration) = when (period) {
    TimeDuration.OneDay -> when (getKoinInstance<PriceChangeIntervalProvider>().interval) {
        PriceChangeInterval.LAST_24H -> priceChange24h
        PriceChangeInterval.FROM_UTC_MIDNIGHT -> priceChange1d
    }
    TimeDuration.SevenDay -> priceChange7d
    TimeDuration.ThirtyDay -> priceChange30d
}

enum class TimeDuration { OneDay, SevenDay, ThirtyDay }
