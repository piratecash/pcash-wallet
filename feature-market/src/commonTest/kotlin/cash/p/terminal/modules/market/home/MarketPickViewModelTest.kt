package cash.p.terminal.modules.market.home

import cash.p.terminal.modules.market.favorites.MarketFavoritesMenuService
import cash.p.terminal.modules.market.settings.MarketHomeSettings
import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.network.pirate.domain.market.CoinsPage
import cash.p.terminal.network.pirate.domain.market.CoinsSortColumn
import cash.p.terminal.network.pirate.domain.market.MarketCoin
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.entities.Currency
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MarketPickViewModelTest {

    private val scheduler = TestCoroutineScheduler()
    private val places = FakePlaces()
    private val store = FakeMarketSettingsStore()
    private val settings = MarketHomeSettings(store, MarketFavoritesMenuService(store, mockk(relaxed = true)))
    private val currencyManager = mockk<CurrencyManager> {
        every { baseCurrency } returns Currency("USD", "$", 2)
        every { baseCurrencyUpdatedFlow } returns MutableSharedFlow()
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher(scheduler))
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createViewModel(pick: PickKind, limit: RankLimit = RankLimit.Top1000) = MarketPickViewModel(
        pick, limit, MarketPicksSource(places), settings, currencyManager, FakeFormatter(),
    ).also { scheduler.advanceUntilIdle() }

    @Test
    fun start_pCash_showsTheWholePickWithRankAndName() {
        places.byIdsHandler = { ids -> ids.map { marketCoin(it, rank = 7) } }

        val state = createViewModel(PickKind.PCash).uiState.value

        assertEquals(P_CASH_PICKS, state.items.map { it.id })
        assertEquals(7, state.items.first().rank)
        assertEquals(LoadStatus.Content, state.status)
    }

    @Test
    fun onSelectPeriod_lateAnswerOfThePreviousPeriod_isNeverShown() {
        val gates = mutableMapOf<CoinsSortColumn, CompletableDeferred<CoinsPage>>()
        places.coinsHandler = { q -> gates.getOrPut(checkNotNull(q.sort).column) { CompletableDeferred() }.await() }
        val viewModel = createViewModel(PickKind.Gainers)

        viewModel.onSelectPeriod(ChartPeriod.WEEK)
        scheduler.advanceUntilIdle()
        gates.getValue(CoinsSortColumn.PriceChange24h)
            .complete(CoinsPage(listOf(marketCoin("old", changes = mapOf(ChartPeriod.DAY to "5"))), 1))
        scheduler.advanceUntilIdle()
        assertTrue(viewModel.uiState.value.items.isEmpty())

        gates.getValue(CoinsSortColumn.PriceChange7d)
            .complete(CoinsPage(listOf(marketCoin("new", changes = mapOf(ChartPeriod.WEEK to "7"))), 1))
        scheduler.advanceUntilIdle()
        assertEquals(listOf("new"), viewModel.uiState.value.items.map { it.id })
    }

    @Test
    fun onSelectPeriod_maxForGainers_isIgnored() {
        val viewModel = createViewModel(PickKind.Gainers)

        viewModel.onSelectPeriod(ChartPeriod.MAX)
        scheduler.advanceUntilIdle()

        assertEquals(ChartPeriod.DAY, viewModel.uiState.value.period)
    }

    private fun serve(coins: List<MarketCoin>) {
        places.coinsHandler = { q -> CoinsPage(coins.drop((q.page - 1) * q.perPage).take(q.perPage), coins.size) }
    }

    private fun MarketPickViewModel.showMore() {
        onShowMore()
        scheduler.advanceUntilIdle()
    }

    @Test
    fun onShowMore_volume_goesToTheEndOfTheListByPortions() {
        serve((1..250).map { marketCoin("c$it", volume = "1") })
        val viewModel = createViewModel(PickKind.Volume)
        assertEquals(100, viewModel.uiState.value.items.size)
        assertEquals(100, viewModel.uiState.value.nextPortion)

        viewModel.showMore()
        assertEquals(200, viewModel.uiState.value.items.size)
        assertEquals(50, viewModel.uiState.value.nextPortion)

        viewModel.showMore()
        assertEquals(250, viewModel.uiState.value.items.size)
        assertEquals(0, viewModel.uiState.value.nextPortion)
    }

    @Test
    fun onShowMore_coinMovedToTheNextPage_isShownOnce() {
        val coins = (1..150).map { marketCoin("c$it", volume = "1") }
        places.coinsHandler = { q -> CoinsPage(if (q.page == 1) coins.take(100) else coins.drop(99), 150) }
        val viewModel = createViewModel(PickKind.Volume)

        viewModel.showMore()

        assertEquals(coins.map { it.id }, viewModel.uiState.value.items.map { it.id })
    }

    @Test
    fun onShowMore_gainers_readsTheNextPageOnlyWhenAsked() {
        serve((1..150).map { marketCoin("c$it", changes = mapOf(ChartPeriod.DAY to "${200 - it}")) })
        val viewModel = createViewModel(PickKind.Gainers)
        assertEquals(listOf(1), places.coinsQueries.map { it.page })

        viewModel.showMore()

        assertEquals(listOf(1, 2), places.coinsQueries.map { it.page })
        assertEquals(150, viewModel.uiState.value.items.size)
    }

    @Test
    fun onRetry_failedPortion_keepsTheShownCoinsAndLoadsIt() {
        serve((1..150).map { marketCoin("c$it", volume = "1") })
        val viewModel = createViewModel(PickKind.Volume)
        val handler = places.coinsHandler
        places.coinsHandler = { error("offline") }

        viewModel.showMore()
        assertEquals(LoadStatus.Error, viewModel.uiState.value.status)
        assertEquals(100, viewModel.uiState.value.items.size)

        places.coinsHandler = handler
        viewModel.onRetry()
        scheduler.advanceUntilIdle()
        assertEquals(LoadStatus.Content, viewModel.uiState.value.status)
        assertEquals(150, viewModel.uiState.value.items.size)
    }

    @Test
    fun onShowMore_periodChangedAndRestoredWhileThePortionLoads_lateAnswerIsNeverShown() {
        val coins = (1..200).map { marketCoin("c$it", volume = "1") }
        val secondPage = CompletableDeferred<CoinsPage>()
        places.coinsHandler = { q -> if (q.page == 1) CoinsPage(coins.take(100), 200) else secondPage.await() }
        val viewModel = createViewModel(PickKind.Volume)

        viewModel.showMore()
        viewModel.onSelectPeriod(ChartPeriod.WEEK)
        scheduler.advanceUntilIdle()
        viewModel.onSelectPeriod(ChartPeriod.DAY)
        scheduler.advanceUntilIdle()
        secondPage.complete(CoinsPage(listOf(marketCoin("stale", volume = "1")), 200))
        scheduler.advanceUntilIdle()

        assertEquals(coins.take(100).map { it.id }, viewModel.uiState.value.items.map { it.id })
        assertEquals(LoadStatus.Content, viewModel.uiState.value.status)
    }

    @Test
    fun onSelectPeriod_returnedBeforeItsFirstPage_showsNothingOfTheFormerVisitAndPagesFromItsOwn() {
        val coins = (1..300).map { i ->
            marketCoin("c$i", changes = listOf(ChartPeriod.DAY, ChartPeriod.WEEK).associateWith { "${400 - i}" })
        }
        var slowFirstPage: CompletableDeferred<Unit>? = null
        places.coinsHandler = { q ->
            if (q.page == 1) slowFirstPage?.await()
            CoinsPage(coins.drop((q.page - 1) * q.perPage).take(q.perPage), coins.size)
        }
        val viewModel = createViewModel(PickKind.Gainers)
        assertEquals(100, viewModel.uiState.value.items.size)
        val gate = CompletableDeferred<Unit>().also { slowFirstPage = it }

        viewModel.onSelectPeriod(ChartPeriod.WEEK)
        scheduler.advanceUntilIdle()
        viewModel.onSelectPeriod(ChartPeriod.DAY)
        scheduler.advanceUntilIdle()
        assertTrue(viewModel.uiState.value.items.isEmpty())
        assertEquals(LoadStatus.Loading, viewModel.uiState.value.status)
        viewModel.showMore()

        gate.complete(Unit)
        scheduler.advanceUntilIdle()
        assertEquals(100, viewModel.uiState.value.items.size)
        viewModel.showMore()
        assertEquals(200, viewModel.uiState.value.items.size)
    }

    @Test
    fun onSelectRankLimit_reloadsWithTheNewCutOff() {
        val viewModel = createViewModel(PickKind.Losers, RankLimit.Top100)

        viewModel.onSelectRankLimit(RankLimit.All)
        scheduler.advanceUntilIdle()

        assertEquals(listOf(100, -1), places.coinsQueries.map { it.fromTop }.distinct())
    }
}
