package cash.p.terminal.modules.market.home

import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.network.pirate.domain.market.CoinsPage
import cash.p.terminal.network.pirate.domain.market.CoinsSortColumn
import cash.p.terminal.network.pirate.domain.market.SortDirection
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class MarketPicksTest {

    private fun coin(id: String, change: String?) =
        marketCoin(id, changes = change?.let { mapOf(ChartPeriod.DAY to it) }.orEmpty())

    private fun pages(vararg pages: List<String?>, total: Int = pages.sumOf { it.size }): suspend (Int) -> CoinsPage =
        { page -> CoinsPage(pages[page - 1].mapIndexed { i, c -> coin("p$page-$i", c) }, total) }

    private suspend fun gainers(perPage: Int, atLeast: Int = Int.MAX_VALUE, load: suspend (Int) -> CoinsPage) =
        selectMovers(true, ChartPeriod.DAY, "usd", perPage, atLeast, firstPage = 1, load).coins.map { it.id }

    @Test
    fun pCashPicks_isFixedListOfFourteenInOrderOfDisplay() {
        assertEquals(14, P_CASH_PICKS.size)
        assertEquals(listOf("piratecash", "cosanta", "dash"), P_CASH_PICKS.take(3))
        assertEquals(listOf("ethereum", "solana", "polygon-ecosystem-token"), P_CASH_PICKS.takeLast(3))
    }

    @Test
    fun selectMovers_zeroAndMissingChange_areDroppedWithoutEndingTheList() = runTest {
        val result = gainers(perPage = 10, load = pages(listOf("5", null, "0", "2", "-1", "3")))

        assertEquals(listOf("p1-0", "p1-3"), result)
    }

    @Test
    fun selectMovers_firstValueOfOtherSign_endsTheListAndStopsLoading() = runTest {
        var loaded = 0
        val result = gainers(perPage = 2) { page ->
            loaded++
            pages(listOf("5", "-1"), listOf("4", "3"), total = 4)(page)
        }

        assertEquals(listOf("p1-0"), result)
        assertEquals(1, loaded)
    }

    @Test
    fun selectMovers_signFitsToTheEndOfThePage_readsNextPage() = runTest {
        val result = gainers(perPage = 2, load = pages(listOf("5", "4"), listOf("3", "-2"), total = 4))

        assertEquals(listOf("p1-0", "p1-1", "p2-0"), result)
    }

    @Test
    fun selectMovers_lastPageReached_stopsWithoutAnotherRequest() = runTest {
        var loaded = 0
        gainers(perPage = 2) { page ->
            loaded++
            pages(listOf("5", "4"), listOf("3", "2"), total = 4)(page)
        }

        assertEquals(2, loaded)
    }

    @Test
    fun selectMovers_coinRepeatedOnTheNextPage_isTakenOnce() = runTest {
        val load: suspend (Int) -> CoinsPage = { page ->
            val coins = if (page == 1) listOf("a" to "5", "b" to "4") else listOf("b" to "4", "c" to "3")
            CoinsPage(coins.map { (id, change) -> coin(id, change) }, 4)
        }

        assertEquals(listOf("a", "b", "c"), gainers(perPage = 2, load = load))
    }

    @Test
    fun selectMovers_losers_takesNegativeChangesOnly() = runTest {
        val result = selectMovers(
            false, ChartPeriod.DAY, "usd", 10, Int.MAX_VALUE, firstPage = 1, pages(listOf("-5", "-1", "0", "2")),
        )

        assertEquals(listOf("p1-0", "p1-1"), result.coins.map { it.id })
    }

    @Test
    fun selectMovers_enoughFoundOnThePage_leavesTheNextOneForLater() = runTest {
        val load = pages(listOf("5", "4"), listOf("3", "2"), listOf("1"))

        val first = selectMovers(true, ChartPeriod.DAY, "usd", 2, atLeast = 1, firstPage = 1, load)
        val last = selectMovers(true, ChartPeriod.DAY, "usd", 2, atLeast = 1, firstPage = 3, load)

        assertEquals(listOf("p1-0", "p1-1"), first.coins.map { it.id })
        assertEquals(1, first.page)
        assertEquals(2, first.nextSize)
        assertEquals(listOf("p3-0"), last.coins.map { it.id })
        assertEquals(0, last.nextSize)
    }

    @Test
    fun selectMovers_pageWithoutAnyChange_isNotAnEmptyPortion() = runTest {
        val portion = selectMovers(
            true, ChartPeriod.DAY, "usd", 2, atLeast = 1, firstPage = 1, pages(listOf(null, "0"), listOf("3", "-2")),
        )

        assertEquals(listOf("p2-0"), portion.coins.map { it.id })
        assertEquals(2, portion.page)
        assertEquals(0, portion.nextSize)
    }

    @Test
    fun load_gainersPreview_takesTheFirstThree() = runTest {
        val places = FakePlaces().apply {
            coinsHandler = { CoinsPage(listOf("5", "4", "3", "2").mapIndexed { i, c -> coin("c$i", c) }, 4) }
        }

        val portion = MarketPicksSource(places).load(PickKind.Gainers, "usd", ChartPeriod.DAY, RankLimit.All, true)

        assertEquals(listOf("c0", "c1", "c2"), portion.coins.map { it.id })
    }

    @Test
    fun load_pCash_restoresTheOrderOfTheListWhateverTheServerReturned() = runTest {
        val places = FakePlaces().apply {
            byIdsHandler = { ids -> ids.reversed().map { marketCoin(it) } }
        }

        val portion = MarketPicksSource(places).load(PickKind.PCash, "usd", ChartPeriod.DAY, RankLimit.All, true)

        assertEquals(P_CASH_PICKS, portion.coins.map { it.id })
        assertEquals(0, portion.nextSize)
    }

    @Test
    fun load_volumePreview_asksThreeCoinsSortedByVolumeDescending() = runTest {
        val places = FakePlaces()

        MarketPicksSource(places).load(PickKind.Volume, "usd", ChartPeriod.DAY, RankLimit.All, true)

        val query = places.coinsQueries.single()
        assertEquals(3, query.perPage)
        assertEquals(CoinsSortColumn.Volume24h, query.sort?.column)
        assertEquals(SortDirection.Desc, query.sort?.direction)
    }

    @Test
    fun load_gainers_sendsPeriodSortAndRankLimit() = runTest {
        val places = FakePlaces()

        MarketPicksSource(places).load(PickKind.Gainers, "usd", ChartPeriod.WEEK, RankLimit.Top500, false)

        val query = places.coinsQueries.first()
        assertEquals(CoinsSortColumn.PriceChange7d, query.sort?.column)
        assertEquals(500, query.fromTop)
    }

    @Test
    fun load_gainersWithAllCoins_sendsMinusOneAsFromTop() = runTest {
        val places = FakePlaces()

        MarketPicksSource(places).load(PickKind.Losers, "usd", ChartPeriod.DAY, RankLimit.All, false)

        assertEquals(-1, places.coinsQueries.first().fromTop)
        assertEquals(SortDirection.Asc, places.coinsQueries.first().sort?.direction)
    }
}
