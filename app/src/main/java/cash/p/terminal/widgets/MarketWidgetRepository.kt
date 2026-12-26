package cash.p.terminal.widgets

import cash.p.terminal.modules.market.favorites.MarketFavoritesMenuService
import cash.p.terminal.modules.market.home.GAP
import cash.p.terminal.modules.market.home.MarketEntry
import cash.p.terminal.modules.market.home.RankLimit
import cash.p.terminal.modules.market.home.sortedBy
import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.network.pirate.domain.market.CoinsQuery
import cash.p.terminal.network.pirate.domain.market.CoinsSort
import cash.p.terminal.network.pirate.domain.market.CoinsSortColumn
import cash.p.terminal.network.pirate.domain.market.SortDirection
import cash.p.terminal.network.pirate.domain.repository.PlaceMarketsRepository
import cash.p.terminal.wallet.coinImageUrl
import cash.p.terminal.wallet.customCoinPrefix
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.favorites.MarketFavoritesManager
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.entities.Currency

class MarketWidgetRepository(
    private val places: PlaceMarketsRepository,
    private val favoritesManager: MarketFavoritesManager,
    private val favoritesMenuService: MarketFavoritesMenuService,
    private val currencyManager: CurrencyManager,
    private val numberFormatter: IAppNumberFormatter
) {
    suspend fun getMarketItems(marketWidgetType: MarketWidgetType): List<MarketWidgetItem> {
        val currency = currencyManager.baseCurrency
        val code = currency.code.lowercase()
        val period = when (marketWidgetType) {
            MarketWidgetType.TopGainers -> ChartPeriod.DAY
            MarketWidgetType.Watchlist -> favoritesMenuService.timeDuration.period
        }
        val entries = when (marketWidgetType) {
            MarketWidgetType.TopGainers -> {
                val query = CoinsQuery(
                    currency = code,
                    perPage = 5,
                    sort = CoinsSort(CoinsSortColumn.PriceChange24h, SortDirection.Desc),
                    fromTop = RankLimit.Top100.fromTop,
                )
                places.coins(query).coins.map(MarketEntry::of)
            }
            MarketWidgetType.Watchlist -> {
                val ids = favoritesManager.getAll().filterNot { it.startsWith(TokenQuery.customCoinPrefix) }
                if (ids.isEmpty()) return emptyList()
                places.coinsByIds(ids, code).map(MarketEntry::of)
                    .sortedBy(favoritesMenuService.sorting, period, code)
            }
        }
        return entries.map { it.toWidgetItem(currency, period) }
    }

    private fun MarketEntry.toWidgetItem(currency: Currency, period: ChartPeriod): MarketWidgetItem {
        val code = currency.code.lowercase()
        val iconUrl = coinImageUrl(id)
        return MarketWidgetItem(
            uid = id,
            title = symbol,
            subtitle = marketCap(code)?.let { numberFormatter.formatFiatShort(it, currency.symbol, 2) } ?: GAP,
            label = rank?.toString().orEmpty(),
            value = price(code)?.let { numberFormatter.formatFiatFull(it, currency.symbol) } ?: GAP,
            diff = change(period, code),
            blockchainTypeUid = null,
            imageRemoteUrl = iconUrl,
            alternativeRemoteUrl = imageUrl?.takeIf { it.isNotBlank() && it != iconUrl },
        )
    }
}
