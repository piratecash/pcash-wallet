package cash.p.terminal.modules.market.home

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import org.junit.Assert.assertEquals
import org.junit.Test

class MarketHomeLoadingTest : MarketHomeViewModelFixture() {

    @Test
    fun picks_pCashStillLoading_haveNoCountYet() {
        places.byIdsHandler = { awaitCancellation() }

        val picks = createViewModel().state.picks

        assertEquals(listOf(LoadStatus.Loading, null), listOf(picks.status, picks.totalCount))
    }

    @Test
    fun onResume_whileTheNextPortionLoads_doesNotCancelIt() {
        val viewModel = createViewModel()
        settle()
        scheduler.advanceTimeBy(61_000)
        val nextPortion = CompletableDeferred<Unit>()
        val handler = places.coinsHandler
        places.coinsHandler = { q ->
            if (q.page == 2) nextPortion.await()
            handler(q)
        }
        viewModel.onShowMore()
        scheduler.runCurrent()

        viewModel.onResume()
        nextPortion.complete(Unit)
        settle()

        assertEquals(20, viewModel.rowIds().size)
    }

    @Test
    fun onResume_againWhileThePicksAreAskedAgain_doesNotAskThemAnew() {
        var picksAsked = 0
        places.byIdsHandler = { ids ->
            picksAsked++
            if (picksAsked > 1) delay(1_000)
            ids.map { marketCoin(it) }
        }
        val viewModel = createViewModel()
        settle()
        scheduler.advanceTimeBy(61_000)

        viewModel.onResume()
        scheduler.advanceTimeBy(500)
        viewModel.onResume()
        settle()

        assertEquals(2, picksAsked)
    }

    @Test
    fun onResume_againWhileTheListIsAskedAgain_doesNotAskItAnew() {
        val viewModel = createViewModel()
        settle()
        scheduler.advanceTimeBy(61_000)
        val requests = places.coinsQueries.size
        val handler = places.coinsHandler
        places.coinsHandler = {
            delay(1_000)
            handler(it)
        }

        viewModel.onResume()
        scheduler.advanceTimeBy(500)
        viewModel.onResume()
        settle()

        assertEquals(requests + 1, places.coinsQueries.size)
    }
}
