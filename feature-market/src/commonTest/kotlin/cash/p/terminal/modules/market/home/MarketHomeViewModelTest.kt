package cash.p.terminal.modules.market.home

import cash.p.terminal.modules.market.MarketModule.Tab
import cash.p.terminal.modules.market.SortingField
import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.network.pirate.domain.market.CoinsPage
import cash.p.terminal.network.pirate.domain.market.CoinsSortColumn
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.FullCoin
import io.horizontalsystems.core.entities.Currency
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MarketHomeViewModelTest : MarketHomeViewModelFixture() {

    @Test
    fun start_loadsPCashPickInTheFixedOrderAndTheFirstPage() {
        places.byIdsHandler = { ids -> ids.reversed().map { marketCoin(it) } }

        val viewModel = createViewModel()

        assertEquals(P_CASH_PICKS, viewModel.state.picks.items.map { it.id })
        assertEquals(14, viewModel.state.picks.totalCount)
        assertEquals(10, viewModel.state.list.rows.size)
        assertEquals(LoadStatus.Content, viewModel.state.list.status)
        assertTrue(viewModel.state.list.hasMore)
        assertEquals(10, viewModel.state.list.nextPortion)
        assertEquals(CoinsSortColumn.Rank, places.coinsQueries.first().sort?.column)
    }

    @Test
    fun start_savedWatchlistLaunchPage_opensWatchlist() {
        store.launchPage = "Watchlist"

        assertEquals(Tab.Watchlist, createViewModel().state.tab)
    }

    @Test
    fun start_savedNameOfARemovedTab_opensAllCoins() {
        store.currentMarketTab = "Posts"

        assertEquals(Tab.Coins, createViewModel().state.tab)
    }

    @Test
    fun onShowMore_nextPages_appendAndKeepEachCoinOnce() {
        places.coinsHandler = { q ->
            val regular = catalog.drop((q.page - 1) * q.perPage).take(q.perPage)
            val page = if (q.page == 2) listOf(catalog[9]) + catalog.subList(10, 20) else regular
            CoinsPage(page, 25)
        }
        val viewModel = createViewModel()

        viewModel.onShowMore()
        settle()

        assertEquals(viewModel.rowIds().distinct(), viewModel.rowIds())
        assertEquals(20, viewModel.rowIds().size)
        assertTrue(viewModel.state.list.hasMore)
        assertEquals(5, viewModel.state.list.nextPortion)
    }

    @Test
    fun onShowMore_lastPortion_hidesTheButton() {
        val viewModel = createViewModel()

        repeat(2) {
            viewModel.onShowMore()
            settle()
        }

        assertEquals(25, viewModel.rowIds().size)
        assertFalse(viewModel.state.list.hasMore)
    }

    @Test
    fun onSelectSorting_afterLoadingMore_startsFromTheFirstPage() {
        val viewModel = createViewModel()
        viewModel.onShowMore()
        settle()

        viewModel.onSelectSorting(SortingField.HighestPrice.toChoice())
        settle()

        assertEquals(10, viewModel.rowIds().size)
        assertEquals(1, places.coinsQueries.last().page)
        assertEquals(CoinsSortColumn.Price, places.coinsQueries.last().sort?.column)
    }

    @Test
    fun onShowMore_failedPage_keepsLoadedRowsAndRetryLoadsIt() {
        val viewModel = createViewModel()
        val handler = places.coinsHandler
        places.coinsHandler = { error("offline") }

        viewModel.onShowMore()
        settle()

        assertEquals(LoadStatus.Error, viewModel.state.list.status)
        assertEquals(10, viewModel.rowIds().size)
        assertFalse(viewModel.state.list.isLoadingMore)

        places.coinsHandler = handler
        viewModel.onRetry()
        settle()

        assertEquals(20, viewModel.rowIds().size)
        assertEquals(LoadStatus.Content, viewModel.state.list.status)
    }

    @Test
    fun onRetry_afterAFailedRefresh_reloadsTheFirstPage() {
        val viewModel = createViewModel()
        val handler = places.coinsHandler
        places.coinsHandler = { error("offline") }
        viewModel.onRefresh()
        settle()
        assertEquals(LoadStatus.Error, viewModel.state.list.status)
        assertEquals(10, viewModel.rowIds().size)

        places.coinsHandler = handler
        viewModel.onRetry()
        settle()

        assertEquals(1, places.coinsQueries.last().page)
        assertEquals(10, viewModel.rowIds().size)
        assertEquals(LoadStatus.Content, viewModel.state.list.status)
    }

    @Test
    fun onSearchClose_searchBeganWhileThePageWasLoading_showMoreWorksAgain() {
        val viewModel = createViewModel()
        val handler = places.coinsHandler
        places.coinsHandler = { awaitCancellation() }
        viewModel.onShowMore()
        settle()
        assertTrue(viewModel.state.list.isLoadingMore)

        places.coinsHandler = handler
        viewModel.onSearchQueryChange("")
        viewModel.onSearchQueryChange("c1")
        settle()
        viewModel.onSearchQueryChange(null)
        settle()
        assertFalse(viewModel.state.list.isLoadingMore)

        viewModel.onShowMore()
        settle()
        assertEquals(20, viewModel.rowIds().size)
    }

    @Test
    fun onSearchClose_afterAFailedPage_keepsTheLoadedPagesAndRetryLoadsTheNextOne() {
        val viewModel = createViewModel()
        viewModel.onShowMore()
        settle()
        val handler = places.coinsHandler
        places.coinsHandler = { error("offline") }
        viewModel.onShowMore()
        settle()
        viewModel.onSearchQueryChange("")
        viewModel.onSearchQueryChange("c1")
        settle()
        places.coinsHandler = handler
        val requests = places.coinsQueries.size

        viewModel.onSearchQueryChange(null)
        settle()
        assertEquals(20, viewModel.rowIds().size)
        assertEquals(requests, places.coinsQueries.size)

        viewModel.onRetry()
        settle()
        assertEquals(3, places.coinsQueries.last().page)
        assertEquals(25, viewModel.rowIds().size)
    }

    @Test
    fun onSearchClose_afterRetryingAFailedSearch_keepsTheLoadedPagesAndTheFailedPortion() {
        val viewModel = createViewModel()
        viewModel.onShowMore()
        settle()
        val handler = places.coinsHandler
        places.coinsHandler = { error("offline") }
        viewModel.onShowMore()
        settle()
        viewModel.onSearchQueryChange("")
        viewModel.onSearchQueryChange("c1")
        settle()
        assertEquals(LoadStatus.Error, viewModel.state.list.status)
        places.coinsHandler = handler
        viewModel.onRetry()
        settle()
        assertEquals(LoadStatus.Content, viewModel.state.list.status)

        viewModel.onSearchQueryChange(null)
        settle()
        assertEquals(20, viewModel.rowIds().size)
        assertEquals(LoadStatus.Error, viewModel.state.list.status)

        viewModel.onRetry()
        settle()
        assertEquals(3, places.coinsQueries.last().page)
        assertEquals(25, viewModel.rowIds().size)
    }

    @Test
    fun onSelectTab_backToAFormerTab_showsItsRowsAtOnceAndReloadsThemQuietly() {
        val viewModel = createViewModel()
        viewModel.onSelectTab(Tab.Watchlist)
        settle()
        places.coinsHandler = {
            delay(1_000)
            CoinsPage(listOf(marketCoin("fresh")), 1)
        }

        viewModel.onSelectTab(Tab.Coins)
        scheduler.runCurrent()
        assertEquals(10, viewModel.rowIds().size)
        assertEquals(LoadStatus.Content, viewModel.state.list.status)

        settle()
        assertEquals(listOf("fresh"), viewModel.rowIds())
    }

    @Test
    fun onResume_withinAMinuteOfTheAnswer_asksNothing() {
        var picksAsked = 0
        places.byIdsHandler = { ids ->
            picksAsked++
            ids.map { marketCoin(it) }
        }
        val viewModel = createViewModel()
        settle()
        val requests = places.coinsQueries.size
        scheduler.advanceTimeBy(59_000)

        viewModel.onResume()
        settle()

        assertEquals(listOf(requests, 1), listOf(places.coinsQueries.size, picksAsked))
    }

    @Test
    fun onResume_answerOlderThanAMinute_asksAgainAndKeepsTheRowsMeanwhile() {
        val viewModel = createViewModel()
        settle()
        val requests = places.coinsQueries.size
        scheduler.advanceTimeBy(61_000)
        places.coinsHandler = {
            delay(1_000)
            CoinsPage(listOf(marketCoin("fresh")), 1)
        }

        viewModel.onResume()
        scheduler.runCurrent()
        val meanwhile = listOf(viewModel.rowIds().size, viewModel.state.list.status)
        settle()

        assertEquals(listOf(10, LoadStatus.Content), meanwhile)
        assertEquals(listOf(requests + 1, listOf("fresh")), listOf(places.coinsQueries.size, viewModel.rowIds()))
    }

    @Test
    fun onResume_picksOlderThanAMinute_asksForThemAgainAndKeepsTheCardsMeanwhile() {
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
        scheduler.runCurrent()
        val meanwhile = viewModel.state.picks
        settle()

        assertEquals(listOf(P_CASH_PICKS, LoadStatus.Content), listOf(meanwhile.items.map { it.id }, meanwhile.status))
        assertEquals(2, picksAsked)
    }

    @Test
    fun onResume_picksAskedAgainFail_keepsTheCardsWithoutAnError() {
        places.byIdsHandler = { ids -> ids.map { marketCoin(it) } }
        val viewModel = createViewModel()
        settle()
        scheduler.advanceTimeBy(61_000)
        places.byIdsHandler = { error("offline") }

        viewModel.onResume()
        settle()

        assertEquals(P_CASH_PICKS, viewModel.state.picks.items.map { it.id })
        assertEquals(LoadStatus.Content, viewModel.state.picks.status)
    }

    @Test
    fun onSelectTab_quietReloadFails_keepsTheRowsWithoutAnError() {
        favoriteIds.value = setOf("btc", "eth")
        val viewModel = createViewModel()
        viewModel.onSelectTab(Tab.Watchlist)
        settle()
        viewModel.onSelectTab(Tab.Coins)
        settle()
        places.byIdsHandler = { error("offline") }

        viewModel.onSelectTab(Tab.Watchlist)
        settle()

        assertEquals(listOf("btc", "eth"), viewModel.rowIds())
        assertEquals(LoadStatus.Content, viewModel.state.list.status)
    }

    @Test
    fun onSelectTab_backToCoinsWithMorePages_keepsThemWithoutARequest() {
        val viewModel = createViewModel()
        viewModel.onShowMore()
        settle()
        viewModel.onSelectTab(Tab.Watchlist)
        settle()
        val requests = places.coinsQueries.size

        viewModel.onSelectTab(Tab.Coins)
        settle()

        assertEquals(20, viewModel.rowIds().size)
        assertEquals(requests, places.coinsQueries.size)
    }

    @Test
    fun onSearchChange_beforeTheDelayEnds_doesNotAskTheServer() {
        val viewModel = createViewModel()
        val before = places.coinsQueries.size
        viewModel.onSearchQueryChange("")

        viewModel.onSearchQueryChange("bt")
        scheduler.advanceTimeBy(299)
        scheduler.runCurrent()
        assertEquals(before, places.coinsQueries.size)

        scheduler.advanceTimeBy(1)
        settle()
        assertEquals("bt", places.coinsQueries.last().name)
    }

    @Test
    fun onSearchChange_fastTyping_asksOnlyForTheLastQuery() {
        val viewModel = createViewModel()
        val before = places.coinsQueries.size
        viewModel.onSearchQueryChange("")

        viewModel.onSearchQueryChange("b")
        scheduler.advanceTimeBy(200)
        viewModel.onSearchQueryChange("bt")
        settle()

        assertEquals(listOf("bt"), places.coinsQueries.drop(before).map { it.name })
    }

    @Test
    fun onSearchClose_restoresThePreviousListWithoutAnotherRequest() {
        val viewModel = createViewModel()
        viewModel.onShowMore()
        settle()
        val rows = viewModel.rowIds()
        viewModel.onSearchQueryChange("")
        viewModel.onSearchQueryChange("c1")
        settle()
        val requests = places.coinsQueries.size

        viewModel.onSearchQueryChange(null)
        settle()

        assertEquals(rows, viewModel.rowIds())
        assertEquals(requests, places.coinsQueries.size)
        assertNull(viewModel.state.search)
    }

    @Test
    fun onSearchChange_sameQueryAfterTheSearchWasClosed_isAskedForAgain() {
        val viewModel = createViewModel()
        viewModel.onSearchQueryChange("")
        viewModel.onSearchQueryChange("c1")
        settle()
        viewModel.onSearchQueryChange(null)
        settle()
        val requests = places.coinsQueries.size

        viewModel.onSearchQueryChange("")
        viewModel.onSearchQueryChange("c1")
        settle()

        assertEquals(requests + 1, places.coinsQueries.size)
        assertEquals(LoadStatus.Content, viewModel.state.list.status)
    }

    @Test
    fun onFavoritesChange_newIdsFailToLoad_isAnErrorAndNotAnEmptyWatchlist() {
        store.launchPage = "Watchlist"
        val viewModel = createViewModel()
        assertEquals(LoadStatus.Content, viewModel.state.list.status)
        places.byIdsHandler = { error("offline") }

        favoriteIds.value = setOf("btc")
        settle()

        assertEquals(LoadStatus.Error, viewModel.state.list.status)
        assertNull(viewModel.state.list.emptyReason)
    }

    @Test
    fun onFavoritesChange_idRemoved_keepsTheRestWithoutLoading() {
        favoriteIds.value = setOf("btc", "eth")
        store.launchPage = "Watchlist"
        val viewModel = createViewModel()
        places.byIdsHandler = { error("offline") }

        favoriteIds.value = setOf("btc")
        assertEquals(LoadStatus.Content, viewModel.state.list.status)
        settle()

        assertEquals(LoadStatus.Content, viewModel.state.list.status)
        assertEquals(listOf("btc"), viewModel.state.list.rows.map { it.id })
    }

    @Test
    fun onSearchChange_emptyResult_isReportedWithTheReason() {
        places.coinsHandler = { q ->
            if (q.name != null) CoinsPage(emptyList(), 0) else CoinsPage(catalog.take(10), 25)
        }
        val viewModel = createViewModel()

        viewModel.onSearchQueryChange("")
        viewModel.onSearchQueryChange("zzxxqq")
        settle()

        assertEquals(EmptyReason.NothingFound, viewModel.state.list.emptyReason)
        assertEquals(0, viewModel.state.search?.foundCount)
    }

    @Test
    fun onSearchChange_watchlist_filtersLocallyWithoutDelayOrRequest() {
        favoriteIds.value = setOf("btc", "eth")
        val viewModel = createViewModel()
        viewModel.onSelectTab(Tab.Watchlist)
        settle()
        val requests = places.coinsQueries.size

        viewModel.onSearchQueryChange("")
        viewModel.onSearchQueryChange("ET")
        scheduler.runCurrent()

        assertEquals(listOf("eth"), viewModel.rowIds())
        assertEquals(1, viewModel.state.search?.foundCount)
        assertEquals(requests, places.coinsQueries.size)
    }

    @Test
    fun onSelectPeriod_lateAnswerOfThePreviousPeriod_isNeverShown() {
        val gates = mutableMapOf<CoinsSortColumn, CompletableDeferred<CoinsPage>>()
        val handler = places.coinsHandler
        places.coinsHandler = { q ->
            val column = checkNotNull(q.sort).column
            if (q.fromTop == null) handler(q) else gates.getOrPut(column) { CompletableDeferred() }.await()
        }
        val viewModel = createViewModel()
        viewModel.onSelectPick(PickKind.Gainers)
        settle()

        viewModel.onSelectPeriod(ChartPeriod.WEEK)
        settle()
        gates.getValue(CoinsSortColumn.PriceChange24h)
            .complete(CoinsPage(listOf(marketCoin("old", changes = mapOf(ChartPeriod.DAY to "5"))), 1))
        settle()
        assertTrue(viewModel.state.picks.items.isEmpty())
        assertEquals(LoadStatus.Loading, viewModel.state.picks.status)

        gates.getValue(CoinsSortColumn.PriceChange7d)
            .complete(CoinsPage(listOf(marketCoin("new", changes = mapOf(ChartPeriod.WEEK to "7"))), 1))
        settle()
        assertEquals(listOf("new"), viewModel.state.picks.items.map { it.id })
        assertEquals("+7%", viewModel.state.picks.items.single().change)
    }

    @Test
    fun onSelectPick_gainersWhilePeriodIsMax_switchesToDay() {
        val viewModel = createViewModel()
        viewModel.onSelectPeriod(ChartPeriod.MAX)
        settle()
        assertEquals(ChartPeriod.MAX, viewModel.state.period)

        viewModel.onSelectPick(PickKind.Gainers)
        settle()

        assertEquals(ChartPeriod.DAY, viewModel.state.period)
        assertFalse(viewModel.state.maxPeriodAvailable)
    }

    @Test
    fun onSelectSorting_changeSortingWhilePeriodIsMax_switchesToDay() {
        val viewModel = createViewModel()
        viewModel.onSelectPeriod(ChartPeriod.MAX)

        viewModel.onSelectSorting(SortingField.TopGainers.toChoice())
        settle()

        assertEquals(ChartPeriod.DAY, viewModel.state.period)
        assertEquals(CoinsSortColumn.PriceChange24h, places.coinsQueries.last().sort?.column)
    }

    @Test
    fun onSelectPeriod_maxWhileMoversPickIsSelected_isIgnored() {
        val viewModel = createViewModel()
        viewModel.onSelectPick(PickKind.Losers)

        viewModel.onSelectPeriod(ChartPeriod.MAX)

        // Before anything can react to the settings and put the period back.
        assertEquals(ChartPeriod.DAY, settings.values.value.period)
        settle()
        assertEquals(ChartPeriod.DAY, viewModel.state.period)
    }

    @Test
    fun collectionsSwitchedOn_moversPickWhilePeriodIsMax_switchesToDay() {
        val viewModel = createViewModel()
        viewModel.onSelectPick(PickKind.Gainers)
        settings.setCollectionsEnabled(false)
        settle()
        viewModel.onSelectPeriod(ChartPeriod.MAX)
        settle()
        assertEquals(ChartPeriod.MAX, viewModel.state.period)

        settings.setCollectionsEnabled(true)
        settle()

        assertEquals(ChartPeriod.DAY, viewModel.state.period)
        assertTrue(viewModel.state.showCollections)
    }

    @Test
    fun applyMetrics_unchangedSet_returnsToItsFirstMetric() {
        val viewModel = createViewModel()
        viewModel.onSelectMetric(viewModel.state.metrics[2])
        settings.setSparklinesEnabled(false)
        settle()
        assertEquals(viewModel.state.metrics[2], viewModel.state.activeMetric)

        settings.apply(settings.values.value.draft)
        settle()

        assertEquals(viewModel.state.metrics.first(), viewModel.state.activeMetric)
    }

    @Test
    fun onSelectPeriod_maxWhileCapSorting_isAvailable() {
        val viewModel = createViewModel()

        viewModel.onSelectPeriod(ChartPeriod.MAX)
        settle()

        assertTrue(viewModel.state.maxPeriodAvailable)
        assertEquals(ChartPeriod.MAX, viewModel.state.period)
    }

    @Test
    fun neighbourMetric_cyclesThroughTheSetWithoutChangingTheSorting() {
        val viewModel = createViewModel()
        val metrics = viewModel.state.metrics

        assertEquals(metrics.last(), viewModel.state.neighbourMetric(next = false))
        viewModel.onSelectMetric(viewModel.state.neighbourMetric(next = true))
        settle()
        assertEquals(metrics[1], viewModel.state.activeMetric)
        viewModel.onSelectMetric(metrics.last())
        settle()
        assertEquals(metrics.first(), viewModel.state.neighbourMetric(next = true))
        assertEquals(SortingField.HighestCap, viewModel.state.sorting)
    }

    @Test
    fun onCurrencyChange_reloadsTheListInTheNewCurrency() {
        val viewModel = createViewModel()

        baseCurrency = Currency("EUR", "€", 2)
        currencyUpdates.tryEmit(Unit)
        settle()

        assertEquals("EUR", viewModel.state.currencyCode)
        assertEquals("eur", places.coinsQueries.last().currency)
    }

    @Test
    fun watchlist_favouriteUnknownToPlace_staysAsARowFromTheCatalogueWithGaps() {
        favoriteIds.value = setOf("btc", "mine")
        places.byIdsHandler = { listOf(marketCoin("btc", price = "5")) }
        every { marketKit.fullCoins(listOf("mine")) } returns listOf(FullCoin(Coin("mine", "Mine", "MN"), emptyList()))
        val viewModel = createViewModel()

        viewModel.onSelectTab(Tab.Watchlist)
        settle()

        val mine = viewModel.state.list.rows.single { it.id == "mine" }
        assertEquals("Mine", mine.name)
        assertTrue(mine.cells.values.all { it.primary == GAP })
        assertTrue(mine.isFavorite)
        assertEquals(2, viewModel.rowIds().size)
    }

    @Test
    fun watchlist_favouriteKnownOnlyToTheWallet_hasARowBeforeTheWalletTabIsOpened() {
        store.launchPage = "Watchlist"
        favoriteIds.value = setOf("mine")
        places.byIdsHandler = { emptyList() }
        every { marketKit.fullCoins(listOf("mine")) } returns emptyList()
        val wallet = mockk<Wallet> { every { coin } returns Coin("mine", "Mine", "MN") }
        every { walletManager.activeWallets } returns listOf(wallet)

        val row = createViewModel().state.list.rows.single()

        assertEquals("Mine", row.name)
        assertFalse(row.canOpen)
    }

    @Test
    fun watchlist_favouriteWithNameNowhere_hasNoRow() {
        favoriteIds.value = setOf("btc", "ghost")
        places.byIdsHandler = { listOf(marketCoin("btc")) }
        every { marketKit.fullCoins(listOf("ghost")) } returns emptyList()
        val viewModel = createViewModel()

        viewModel.onSelectTab(Tab.Watchlist)
        settle()

        assertEquals(listOf("btc"), viewModel.rowIds())
    }

    @Test
    fun watchlist_priceSorting_putsMissingPricesLastInBothDirections() {
        favoriteIds.value = setOf("a", "b", "c")
        places.byIdsHandler = {
            listOf(marketCoin("a", price = "5"), marketCoin("b", price = null), marketCoin("c", price = "9"))
        }
        every { marketKit.fullCoins(any<List<String>>()) } returns emptyList()
        val viewModel = createViewModel()
        viewModel.onSelectTab(Tab.Watchlist)

        viewModel.onSelectSorting(SortChoice(SortKind.Price, descending = true))
        settle()
        assertEquals(listOf("c", "a", "b"), viewModel.rowIds())

        viewModel.onSelectSorting(SortChoice(SortKind.Price, descending = false))
        settle()
        assertEquals(listOf("a", "c", "b"), viewModel.rowIds())
    }

    @Test
    fun watchlist_sortingChosenOnAllCoins_sortsTheWatchlistToo() {
        favoriteIds.value = setOf("a", "b", "c")
        places.byIdsHandler = {
            listOf(marketCoin("a", price = "5"), marketCoin("b", price = "1"), marketCoin("c", price = "9"))
        }
        every { marketKit.fullCoins(any<List<String>>()) } returns emptyList()
        val viewModel = createViewModel()

        viewModel.onSelectSorting(SortChoice(SortKind.Price, descending = true))
        viewModel.onSelectTab(Tab.Watchlist)
        settle()

        assertEquals(listOf("c", "a", "b"), viewModel.rowIds())
    }

    @Test
    fun onToggleFavorite_addsAndRemoves() {
        favoriteIds.value = setOf("c2")
        val viewModel = createViewModel()

        viewModel.onToggleFavorite("c1")
        viewModel.onToggleFavorite("c2")
        settle()

        coVerify { favorites.add("c1") }
        coVerify { favorites.remove("c2") }
    }

    @Test
    fun onRefresh_keepsOldRowsUntilNewOnesArrive() {
        val viewModel = createViewModel()
        val picks = viewModel.state.picks.items.map { it.id }
        places.coinsHandler = {
            delay(1_000)
            CoinsPage(listOf(marketCoin("fresh")), 1)
        }

        viewModel.onRefresh()
        scheduler.runCurrent()
        val whileLoading = viewModel.state
        settle()

        assertEquals(10, whileLoading.list.rows.size)
        assertEquals(picks, whileLoading.picks.items.map { it.id })
        assertEquals(listOf("fresh"), viewModel.rowIds())
        assertEquals(LoadStatus.Content, viewModel.state.list.status)
        assertEquals(LoadStatus.Content, viewModel.state.picks.status)
    }
}
