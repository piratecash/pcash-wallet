package cash.p.terminal.modules.market.home

import cash.p.terminal.modules.market.MarketModule.Tab
import kotlinx.coroutines.delay
import org.junit.Assert.assertEquals
import org.junit.Test

class MarketHomeSearchTest : MarketHomeViewModelFixture() {

    @Test
    fun onSearchQueryChange_resetFromOutside_isCountedButTypingIsNot() {
        val viewModel = createViewModel()
        viewModel.onSearchQueryChange("")
        viewModel.onSearchQueryChange("bt")
        viewModel.onSearchQueryChange("")
        settle()
        val typed = checkNotNull(viewModel.state.search).resetCount

        viewModel.onSearchQueryChange("", isReset = true)
        settle()

        assertEquals(listOf(0, 1), listOf(typed, checkNotNull(viewModel.state.search).resetCount))
        assertEquals("", checkNotNull(viewModel.state.search).query)
    }

    @Test
    fun onSelectTab_whileSearching_keepsTheQueryAndAppliesItToTheNewTabAtOnce() {
        favoriteIds.value = setOf("btc", "eth")
        val viewModel = createViewModel()
        settle()
        viewModel.onSearchQueryChange("")
        viewModel.onSearchQueryChange("ET")

        viewModel.onSelectTab(Tab.Watchlist)
        settle()
        val watchlist = viewModel.rowIds()
        viewModel.onSelectTab(Tab.Coins)
        settle()

        assertEquals(listOf("eth"), watchlist)
        assertEquals("ET", viewModel.state.search?.query)
        assertEquals("ET", places.coinsQueries.last().name)
    }

    @Test
    fun onSearchQueryChange_closedWhenTheCoinsAreStale_asksForThemAgain() {
        val viewModel = createViewModel()
        settle()
        viewModel.onSelectTab(Tab.Watchlist)
        viewModel.onSearchQueryChange("")
        viewModel.onSearchQueryChange("bt")
        viewModel.onSelectTab(Tab.Coins)
        settle()
        scheduler.advanceTimeBy(61_000)
        val requests = places.coinsQueries.size

        viewModel.onSearchQueryChange(null)
        settle()

        assertEquals(requests + 1, places.coinsQueries.size)
    }

    @Test
    fun onSearchQueryChange_closedAfterTheSearchCutAQuietReloadOff_asksForTheCoinsAgain() {
        val viewModel = createViewModel()
        settle()
        scheduler.advanceTimeBy(61_000)
        val requests = places.coinsQueries.size
        val handler = places.coinsHandler
        places.coinsHandler = {
            if (it.name.isNullOrEmpty()) delay(1_000)
            handler(it)
        }
        viewModel.onResume()
        scheduler.runCurrent()

        viewModel.onSearchQueryChange("")
        viewModel.onSearchQueryChange("bt")
        settle()
        viewModel.onSearchQueryChange(null)
        settle()

        assertEquals(requests + 3, places.coinsQueries.size)
    }
}
