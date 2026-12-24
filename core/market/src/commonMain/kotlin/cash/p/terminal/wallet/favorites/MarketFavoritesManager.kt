package cash.p.terminal.wallet.favorites

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import cash.p.terminal.wallet.favorites.MarketFavoritesManager.Companion.FAVORITE_COIN_UIDS
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

class MarketFavoritesManager(
    private val dataStore: DataStore<Preferences>,
    private val listener: MarketFavoritesChangeListener,
) {
    val favoriteCoinUids: Flow<Set<String>> =
        dataStore.data.map { it.favoriteCoinUids }.distinctUntilChanged()

    suspend fun add(coinUid: String) = mutate {
        it[FAVORITE_COIN_UIDS] = it.favoriteCoinUids + coinUid
    }

    suspend fun addAll(coinUids: List<String>) = mutate {
        it[FAVORITE_COIN_UIDS] = it.favoriteCoinUids + coinUids
    }

    suspend fun remove(coinUid: String) = mutate {
        it[FAVORITE_COIN_UIDS] = it.favoriteCoinUids - coinUid
    }

    suspend fun getAll(): List<String> = dataStore.data.first().favoriteCoinUids.toList()

    /**
     * Secure reset: drops favorites and the manual order older versions kept, but keeps the platform migration flag —
     * without it the next process start re-seeds the store from the purged legacy sources, wiping
     * what was added after the reset. Deliberately silent — the caller wipes the widgets itself.
     */
    suspend fun clear() {
        dataStore.edit {
            it.remove(FAVORITE_COIN_UIDS)
            it.remove(LEGACY_MANUAL_SORTING_ORDER)
        }
    }

    private suspend fun mutate(block: (MutablePreferences) -> Unit) {
        dataStore.edit(block)
        listener.onFavoritesChanged()
    }

    companion object {
        val FAVORITE_COIN_UIDS: Preferences.Key<Set<String>> =
            stringSetPreferencesKey("favorite_coin_uids")
    }
}

private val LEGACY_MANUAL_SORTING_ORDER = stringPreferencesKey("manual_sorting_order")

private val Preferences.favoriteCoinUids: Set<String>
    get() = this[FAVORITE_COIN_UIDS].orEmpty()
