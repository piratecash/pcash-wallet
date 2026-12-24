package cash.p.terminal.core.managers

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.core.content.edit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class AndroidMarketSettingsStoreTest {

    private fun createPrefs(name: String) =
        ApplicationProvider.getApplicationContext<Application>()
            .getSharedPreferences(name, Context.MODE_PRIVATE)

    private fun store(name: String): Pair<AndroidMarketSettingsStore, LocalStorageManager> {
        val storage = LocalStorageManager(createPrefs(name))
        return AndroidMarketSettingsStore(storage, storage) to storage
    }

    @Test
    fun newSettings_neverSaved_haveDefaults() {
        val (store, _) = store("market_settings_defaults")

        assertTrue(store.marketCollectionsEnabled)
        assertTrue(store.marketSparklinesEnabled)
        assertEquals(10, store.marketPageSize)
        assertNull(store.marketMetricsPreset)
        assertEquals(emptyList<String>(), store.marketCustomMetrics)
        assertNull(store.marketPeriod)
        assertNull(store.marketCoinsSorting)
    }

    @Test
    fun newSettings_saved_surviveANewInstance() {
        val (first, _) = store("market_settings_persist")
        first.marketCollectionsEnabled = false
        first.marketSparklinesEnabled = false
        first.marketPageSize = 100
        first.marketMetricsPreset = "Trader"
        first.marketCustomMetrics = listOf("price", "volume24h")
        first.marketPeriod = "SevenDays"
        first.marketCoinsSorting = "HighestPrice"

        val (second, _) = store("market_settings_persist")

        assertFalse(second.marketCollectionsEnabled)
        assertFalse(second.marketSparklinesEnabled)
        assertEquals(100, second.marketPageSize)
        assertEquals("Trader", second.marketMetricsPreset)
        assertEquals(listOf("price", "volume24h"), second.marketCustomMetrics)
        assertEquals("SevenDays", second.marketPeriod)
        assertEquals("HighestPrice", second.marketCoinsSorting)
    }

    @Test
    fun marketPeriod_setToNull_clearsTheSavedValue() {
        val (store, _) = store("market_settings_null")
        store.marketPeriod = "OneDay"

        store.marketPeriod = null

        assertNull(store.marketPeriod)
    }

    @Test
    fun currentMarketTab_savedByThePreviousVersionAsRemovedTab_readsAsNothing() {
        val prefs = createPrefs("market_settings_removed_tab")
        prefs.edit { putString("market_current_tab", "Platform") }
        val storage = LocalStorageManager(prefs)

        assertNull(AndroidMarketSettingsStore(storage, storage).currentMarketTab)
    }

    @Test
    fun existingSettings_savedByThePreviousVersion_areReadUnchanged() {
        val prefs = createPrefs("market_settings_previous_version")
        prefs.edit {
            putString("market_favorites_time_duration", "SevenDay")
            putString("market_current_tab", "Watchlist")
        }
        val storage = LocalStorageManager(prefs)
        val store = AndroidMarketSettingsStore(storage, storage)

        assertEquals("SevenDay", store.marketFavoritesPeriod)
        assertEquals("Watchlist", store.currentMarketTab)
    }
}
