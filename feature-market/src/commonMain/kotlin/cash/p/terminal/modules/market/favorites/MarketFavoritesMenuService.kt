package cash.p.terminal.modules.market.favorites

import cash.p.terminal.modules.market.SortingField
import cash.p.terminal.modules.market.TimeDuration
import cash.p.terminal.wallet.favorites.MarketFavoritesChangeListener
import io.horizontalsystems.core.MarketSettingsStore

class MarketFavoritesMenuService(
    private val settings: MarketSettingsStore,
    private val changeListener: MarketFavoritesChangeListener
) {

    /** One sorting for all coins and the watchlist; the watchlist widget follows it. */
    var sorting: SortingField
        get() = SortingField.fromString(settings.marketCoinsSorting) ?: SortingField.HighestCap
        set(value) {
            settings.marketCoinsSorting = value.name
            changeListener.onFavoritesChanged()
        }

    var timeDuration: TimeDuration
        get() = settings.marketFavoritesPeriod.toEnumOr(TimeDuration.OneDay)
        set(value) {
            settings.marketFavoritesPeriod = value.name
            changeListener.onFavoritesChanged()
        }

    private inline fun <reified E : Enum<E>> String?.toEnumOr(default: E): E =
        enumValues<E>().firstOrNull { it.name == this } ?: default
}
