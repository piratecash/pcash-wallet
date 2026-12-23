package cash.p.terminal.wallet.favorites

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.test.assertEquals

class MarketFavoritesManagerTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val listener = mockk<MarketFavoritesChangeListener>(relaxed = true)
    private val scopes = mutableListOf<CoroutineScope>()

    @After
    fun tearDown() = scopes.forEach { it.cancel() }

    @Test
    fun add_newCoin_appendsToFavorites() = runBlocking {
        val manager = manager()

        manager.add("bitcoin")
        manager.add("dash")

        assertEquals(setOf("bitcoin", "dash"), manager.favoriteCoinUids.first())
    }

    @Test
    fun remove_favoriteCoin_dropsFromFavorites() = runBlocking {
        val manager = manager()
        manager.add("bitcoin")
        manager.add("dash")

        manager.remove("bitcoin")

        assertEquals(listOf("dash"), manager.getAll())
    }

    @Test
    fun addAll_someAlreadyFavorite_unionsFavorites() = runBlocking {
        val manager = manager()
        manager.add("bitcoin")

        manager.addAll(listOf("bitcoin", "dash", "litecoin"))

        assertEquals(setOf("bitcoin", "dash", "litecoin"), manager.favoriteCoinUids.first())
    }

    @Test
    fun add_singleMutation_notifiesListenerOncePerMutation() = runBlocking {
        val manager = manager()

        manager.add("bitcoin")
        verify(exactly = 1) { listener.onFavoritesChanged() }

        manager.remove("bitcoin")
        verify(exactly = 2) { listener.onFavoritesChanged() }
    }

    @Test
    fun getAll_newInstanceOnSameFile_returnsPersistedFavorites() = runBlocking {
        val file = favoritesFile()
        val first = manager(file)
        first.add("bitcoin")
        first.add("dash")
        closeScopes()

        val second = manager(file)

        assertEquals(listOf("bitcoin", "dash"), second.getAll())
    }

    @Test
    fun clear_favoritesAndTheOrderAnOlderVersionKept_leavesNothingInTheFile() = runBlocking {
        val file = favoritesFile()
        val dataStore = dataStore(file)
        dataStore.edit { it[stringPreferencesKey("manual_sorting_order")] = "bitcoin" }
        val manager = MarketFavoritesManager(dataStore, listener)
        manager.add("bitcoin")

        manager.clear()

        closeScopes()
        assertEquals(emptyMap(), dataStore(file).data.first().asMap())
    }

    private fun favoritesFile() = File(temporaryFolder.root, "market_favorites.preferences_pb")

    // DataStore frees its file only once the owning scope completes; reopening before that throws.
    private suspend fun closeScopes() {
        scopes.forEach { it.coroutineContext.job.cancelAndJoin() }
        scopes.clear()
    }

    private fun dataStore(file: File) = PreferenceDataStoreFactory.create(
        scope = CoroutineScope(Dispatchers.IO + Job()).also(scopes::add),
        produceFile = { file },
    )

    private fun manager(file: File = favoritesFile()) = MarketFavoritesManager(dataStore(file), listener)
}
