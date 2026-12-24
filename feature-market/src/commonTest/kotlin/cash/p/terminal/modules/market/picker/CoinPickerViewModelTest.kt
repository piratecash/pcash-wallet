package cash.p.terminal.modules.market.picker

import cash.p.terminal.modules.market.converter.ConverterUnit
import cash.p.terminal.modules.market.data.MarketExtrasRepository
import cash.p.terminal.modules.market.home.FakeFormatter
import cash.p.terminal.modules.market.home.FakePlaces
import cash.p.terminal.modules.market.home.LoadStatus
import cash.p.terminal.modules.market.home.marketCoin
import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.network.pirate.domain.market.CoinsPage
import cash.p.terminal.network.pirate.domain.market.CurrencyInfo
import cash.p.terminal.network.pirate.domain.market.MarketCoin
import cash.p.terminal.network.pirate.domain.market.PlaceRequestException
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.entities.Currency
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CoinPickerViewModelTest {

    private val scheduler = TestCoroutineScheduler()
    private val places = FakePlaces()
    private val extras = mockk<MarketExtrasRepository> {
        coEvery { currencies() } returns listOf(currency("usd", "US Dollar"), currency("eur", "Euro"))
    }
    private val currencyManager = mockk<CurrencyManager> {
        every { baseCurrency } returns Currency("USD", "$", 2)
        every { baseCurrencyUpdatedFlow } returns MutableSharedFlow()
    }
    private val searches = mutableListOf<String>()

    private val compare = PickerPurpose.CompareWith(opposite = "a", current = "b", period = ChartPeriod.WEEK)
    private val convert =
        PickerPurpose.ConvertTo(opposite = ConverterUnit.Coin("a", "A"), current = ConverterUnit.Fiat("USD"))

    @Before
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher(scheduler))
        places.coinsHandler = { page("a", "b", "c") }
        onSearch { listOf(marketCoin(it)) }
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun page(vararg ids: String) = CoinsPage(ids.map { marketCoin(it) }, ids.size)

    private fun currency(id: String, name: String) =
        CurrencyInfo(id, name, id, null, isRealCurrency = true, isPopular = false, image = null, country = null)

    private fun onSearch(answer: suspend (String) -> List<MarketCoin>) {
        places.searchHandler = { query ->
            searches += query
            answer(query)
        }
    }

    private fun settle() = scheduler.advanceUntilIdle()

    private fun createViewModel(purpose: PickerPurpose = compare) =
        CoinPickerViewModel(purpose, places, extras, currencyManager, FakeFormatter()).also { settle() }

    private val CoinPickerViewModel.coinIds get() = uiState.value.coins.map { it.item.id }

    @Test
    fun compare_oppositeCoin_isOfferedNeitherInTheListNorInSearchNorAsPopular() {
        onSearch { listOf(marketCoin("bitcoin"), marketCoin("x")) }
        places.coinsHandler = { page("bitcoin", "b", "c") }
        val viewModel = createViewModel(compare.copy(opposite = "bitcoin"))

        assertEquals(listOf("b", "c"), viewModel.coinIds)
        assertEquals(listOf("b"), viewModel.uiState.value.coins.filter { it.isSelected }.map { it.item.id })
        assertTrue(viewModel.uiState.value.popular.none { it.unit.key == "coin:bitcoin" })

        viewModel.onQueryChange("b")
        settle()
        assertEquals(listOf("x"), viewModel.coinIds)
        assertTrue(viewModel.uiState.value.popular.isEmpty())
    }

    @Test
    fun compare_change_isForThePeriodOfThePair() {
        val changes = mapOf(ChartPeriod.DAY to "1", ChartPeriod.WEEK to "7")
        places.coinsHandler = { CoinsPage(listOf(marketCoin("c", changes = changes)), 1) }

        assertEquals("+7%", createViewModel().uiState.value.coins.single().item.change)
    }

    @Test
    fun byRank_lowPlace_opensThePageOfTheCoin() {
        val pages = listOf(1, 100, 101, 2640, null).map { rank ->
            createViewModel(PickerPurpose.ByRank("a", rank))
            places.coinsQueries.last().page
        }

        assertEquals(listOf(1, 1, 2, 27, 1), pages)
    }

    @Test
    fun onQueryChange_fastTyping_asksOnceForTheLastText() {
        val viewModel = createViewModel()

        listOf("d", "da", "das ").forEach {
            viewModel.onQueryChange(it)
            scheduler.advanceTimeBy(299)
        }
        assertEquals(LoadStatus.Loading, viewModel.uiState.value.status)
        assertEquals("das ", viewModel.uiState.value.query)
        settle()

        assertEquals(listOf("das"), searches)
    }

    @Test
    fun onQueryChange_formerAnswerIsLate_isDropped() {
        val gate = CompletableDeferred<Unit>()
        onSearch { query ->
            if (query == "old") withContext(NonCancellable) { gate.await() }
            listOf(marketCoin(query))
        }
        val viewModel = createViewModel()
        viewModel.onQueryChange("old")
        settle()

        viewModel.onQueryChange("new")
        gate.complete(Unit)
        settle()

        assertEquals(listOf("new"), viewModel.coinIds)
    }

    @Test
    fun onRetry_afterAnError_loadsTheSameSearch() {
        onSearch { throw PlaceRequestException(500) }
        val viewModel = createViewModel()
        viewModel.onQueryChange("x")
        settle()
        assertEquals(LoadStatus.Error, viewModel.uiState.value.status)

        onSearch { listOf(marketCoin(it)) }
        viewModel.onRetry()
        settle()

        assertEquals(LoadStatus.Content, viewModel.uiState.value.status)
        assertEquals(listOf("x"), viewModel.coinIds)
    }

    @Test
    fun convert_coinWithoutAPrice_isNotOffered() {
        val coins = listOf(marketCoin("b", price = null), marketCoin("c", price = "0"), marketCoin("d"))
        places.coinsHandler = { CoinsPage(coins, coins.size) }

        assertEquals(listOf("d"), createViewModel(convert).coinIds)
    }

    @Test
    fun convert_popular_onlyUnitsWithARate() {
        val coins = listOf(marketCoin("bitcoin"), marketCoin("ethereum", price = "0"))
        val gate = CompletableDeferred<Unit>()
        places.coinsHandler = {
            gate.await()
            CoinsPage(coins, coins.size)
        }
        val viewModel = createViewModel(convert)
        assertTrue(viewModel.uiState.value.popular.isEmpty())

        gate.complete(Unit)
        settle()

        assertEquals(
            listOf("fiat:usd" to true, "fiat:eur" to false, "coin:bitcoin" to false),
            viewModel.uiState.value.popular.map { it.unit.key to it.isSelected },
        )
    }

    @Test
    fun convert_search_findsCurrenciesByCodeAndName() {
        onSearch { emptyList() }
        val viewModel = createViewModel(convert)
        assertEquals(listOf("USD" to true, "EUR" to false), viewModel.currencies())

        viewModel.onQueryChange("euro")
        settle()
        assertEquals(listOf("EUR" to false), viewModel.currencies())

        viewModel.onQueryChange("nothing")
        settle()
        assertEquals(LoadStatus.Content, viewModel.uiState.value.status)
        assertTrue(viewModel.currencies().isEmpty() && viewModel.coinIds.isEmpty())
    }

    @Test
    fun convert_currencyOnTheOtherSide_isExcluded() {
        val viewModel = createViewModel(
            PickerPurpose.ConvertTo(opposite = ConverterUnit.Fiat("USD"), current = ConverterUnit.Coin("a", "A"))
        )

        assertEquals(listOf("EUR" to false), viewModel.currencies())
        assertTrue(viewModel.uiState.value.popular.none { it.unit.key == "fiat:usd" })
        assertEquals(listOf("a"), viewModel.uiState.value.coins.filter { it.isSelected }.map { it.item.id })
    }

    private fun CoinPickerViewModel.currencies() = uiState.value.currencies.map { it.code to it.isSelected }
}
