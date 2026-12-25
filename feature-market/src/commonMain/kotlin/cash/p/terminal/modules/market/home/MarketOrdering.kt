package cash.p.terminal.modules.market.home

import cash.p.terminal.modules.market.SortingField
import cash.p.terminal.modules.market.sortedByDescendingNullLast
import cash.p.terminal.modules.market.sortedByNullLast
import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.network.pirate.domain.market.CoinsSort
import cash.p.terminal.network.pirate.domain.market.CoinsSortColumn
import cash.p.terminal.network.pirate.domain.market.MarketCoin
import cash.p.terminal.network.pirate.domain.market.SortDirection
import java.math.BigDecimal

/** A row of a list before formatting; [coin] is `null` for a favourite p.cash does not know. */
internal data class MarketEntry(
    val id: String,
    val symbol: String,
    val name: String,
    val imageUrl: String?,
    val rank: Int?,
    val coin: MarketCoin?,
    val canOpen: Boolean,
) {
    fun price(currency: String): BigDecimal? = coin?.prices?.get(currency)
    fun marketCap(currency: String): BigDecimal? = coin?.marketCaps?.get(currency)
    fun volume(currency: String): BigDecimal? = coin?.volumes24h?.get(currency)
    fun change(period: ChartPeriod, currency: String): BigDecimal? = coin?.priceChanges?.get(period)?.get(currency)

    companion object {
        fun of(coin: MarketCoin) = MarketEntry(coin.id, coin.symbol, coin.name, coin.image, coin.rank, coin, true)
    }
}

internal fun ChartPeriod.changeSortColumn(): CoinsSortColumn = when (this) {
    ChartPeriod.HOUR -> CoinsSortColumn.PriceChange1h
    ChartPeriod.DAY, ChartPeriod.MAX -> CoinsSortColumn.PriceChange24h
    ChartPeriod.WEEK -> CoinsSortColumn.PriceChange7d
    ChartPeriod.MONTH -> CoinsSortColumn.PriceChange30d
    ChartPeriod.YEAR -> CoinsSortColumn.PriceChange1y
}

internal fun SortingField.toCoinsSort(period: ChartPeriod): CoinsSort = when (this) {
    SortingField.HighestCap -> CoinsSort(CoinsSortColumn.Rank, SortDirection.Asc)
    SortingField.LowestCap -> CoinsSort(CoinsSortColumn.Rank, SortDirection.Desc)
    SortingField.HighestPrice -> CoinsSort(CoinsSortColumn.Price, SortDirection.Desc)
    SortingField.LowestPrice -> CoinsSort(CoinsSortColumn.Price, SortDirection.Asc)
    SortingField.HighestVolume -> CoinsSort(CoinsSortColumn.Volume24h, SortDirection.Desc)
    SortingField.LowestVolume -> CoinsSort(CoinsSortColumn.Volume24h, SortDirection.Asc)
    SortingField.TopGainers -> CoinsSort(period.changeSortColumn(), SortDirection.Desc)
    SortingField.TopLosers -> CoinsSort(period.changeSortColumn(), SortDirection.Asc)
}

/** Local sort of the favourites; a gap goes last in both directions, a zero volume is a value and not a gap. */
internal fun List<MarketEntry>.sortedBy(sorting: SortingField, period: ChartPeriod, currency: String) =
    when (sorting) {
        SortingField.HighestCap -> sortedByDescendingNullLast { it.marketCap(currency) }
        SortingField.LowestCap -> sortedByNullLast { it.marketCap(currency) }
        SortingField.HighestPrice -> sortedByDescendingNullLast { it.price(currency) }
        SortingField.LowestPrice -> sortedByNullLast { it.price(currency) }
        SortingField.HighestVolume -> sortedByDescendingNullLast { it.volume(currency) }
        SortingField.LowestVolume -> sortedByNullLast { it.volume(currency) }
        SortingField.TopGainers -> sortedByDescendingNullLast { it.change(period, currency) }
        SortingField.TopLosers -> sortedByNullLast { it.change(period, currency) }
    }

internal fun List<MarketEntry>.matching(query: String): List<MarketEntry> =
    if (query.isBlank()) this else filter {
        it.symbol.contains(query.trim(), ignoreCase = true) || it.name.contains(query.trim(), ignoreCase = true)
    }

internal fun <T> List<T>.inOrderOf(ids: List<String>, id: (T) -> String): List<T> =
    sortedBy { ids.indexOf(id(it)) }
