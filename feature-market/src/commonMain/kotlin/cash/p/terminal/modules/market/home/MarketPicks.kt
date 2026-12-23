package cash.p.terminal.modules.market.home

import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.network.pirate.domain.market.CoinsPage
import cash.p.terminal.network.pirate.domain.market.CoinsQuery
import cash.p.terminal.network.pirate.domain.market.CoinsSort
import cash.p.terminal.network.pirate.domain.market.CoinsSortColumn
import cash.p.terminal.network.pirate.domain.market.MarketCoin
import cash.p.terminal.network.pirate.domain.market.SortDirection
import cash.p.terminal.network.pirate.domain.repository.PlaceMarketsRepository

/** Ids of the "P.CASH pick" in the order of display. */
val P_CASH_PICKS = listOf(
    "piratecash", "cosanta", "dash", "zcash", "bitcoin", "dogecoin", "litecoin",
    "monero", "binancecoin", "wdash", "the-open-network", "ethereum", "solana", "polygon-ecosystem-token",
)

private const val PREVIEW_SIZE = 3
private const val PREVIEW_PAGE = 10
private const val PORTION_SIZE = 100

/** Coins of a pick up to the server page [page]; [nextSize] is how many the next page has, 0 when the pick ends. */
class PickPortion(val coins: List<MarketCoin>, val page: Int, val nextSize: Int)

private fun CoinsPage.nextSize(page: Int, perPage: Int) =
    if (coins.size < perPage) 0 else (totalCount - page * perPage).coerceIn(0, perPage)

/**
 * Coins whose change over [period] has the wanted sign, best first. The server sorts by the change, so pages from
 * [firstPage] on are read until [atLeast] coins are found: a missing or zero change is skipped, the first value of
 * the other sign ends the pick. A coin repeated by a later page (the order moved between requests) is skipped.
 */
internal suspend fun selectMovers(
    gainers: Boolean,
    period: ChartPeriod,
    currency: String,
    perPage: Int,
    atLeast: Int,
    firstPage: Int,
    loadPage: suspend (page: Int) -> CoinsPage,
): PickPortion {
    val selected = mutableListOf<MarketCoin>()
    var page = firstPage
    while (true) {
        val response = loadPage(page)
        for (coin in response.coins) {
            val sign = coin.priceChanges[period]?.get(currency)?.signum() ?: 0
            if (sign == 0 || selected.any { it.id == coin.id }) continue
            if ((sign > 0) != gainers) return PickPortion(selected, page, nextSize = 0)
            selected += coin
        }
        val nextSize = response.nextSize(page, perPage)
        if (nextSize == 0 || selected.size >= atLeast) return PickPortion(selected, page, nextSize)
        page++
    }
}

class MarketPicksSource(private val places: PlaceMarketsRepository) {

    /**
     * [preview] loads what the strip shows; otherwise a portion of the whole pick that starts at [page]. P.CASH comes
     * whole. [currency] is a lower-case code.
     */
    suspend fun load(
        kind: PickKind,
        currency: String,
        period: ChartPeriod,
        rankLimit: RankLimit,
        preview: Boolean,
        page: Int = 1,
    ): PickPortion = when (kind) {
        PickKind.PCash -> {
            val coins = places.coinsByIds(P_CASH_PICKS, currency).inOrderOf(P_CASH_PICKS) { it.id }
            PickPortion(coins, page, nextSize = 0)
        }
        PickKind.Volume -> {
            val perPage = if (preview) PREVIEW_SIZE else PORTION_SIZE
            val sort = CoinsSort(CoinsSortColumn.Volume24h, SortDirection.Desc)
            val response = places.coins(CoinsQuery(currency, page, perPage, sort))
            PickPortion(response.coins, page, response.nextSize(page, perPage))
        }
        PickKind.Gainers, PickKind.Losers -> {
            val gainers = kind == PickKind.Gainers
            val perPage = if (preview) PREVIEW_PAGE else PORTION_SIZE
            val sort = CoinsSort(period.changeSortColumn(), if (gainers) SortDirection.Desc else SortDirection.Asc)
            val found = selectMovers(gainers, period, currency, perPage, if (preview) PREVIEW_SIZE else 1, page) {
                places.coins(CoinsQuery(currency, it, perPage, sort, fromTop = rankLimit.fromTop))
            }
            if (preview) PickPortion(found.coins.take(PREVIEW_SIZE), found.page, found.nextSize) else found
        }
    }
}
