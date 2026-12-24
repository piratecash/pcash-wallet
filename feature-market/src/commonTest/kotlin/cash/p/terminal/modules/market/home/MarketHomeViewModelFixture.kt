package cash.p.terminal.modules.market.home

import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.modules.market.data.MarketExtrasRepository
import cash.p.terminal.modules.market.data.MarketHoldings
import cash.p.terminal.modules.market.data.MarketWalletHoldings
import cash.p.terminal.modules.market.data.UsdRate
import cash.p.terminal.modules.market.favorites.MarketFavoritesMenuService
import cash.p.terminal.modules.market.settings.MarketHomeSettings
import cash.p.terminal.network.pirate.domain.market.CoinsPage
import cash.p.terminal.wallet.IWalletManager
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.favorites.MarketFavoritesManager
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.entities.Currency
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
abstract class MarketHomeViewModelFixture {

    protected val scheduler = TestCoroutineScheduler()
    protected val dispatcher = StandardTestDispatcher(scheduler)
    protected val places = FakePlaces()
    protected val extras = mockk<MarketExtrasRepository>()
    protected val store = FakeMarketSettingsStore()
    protected val settings = MarketHomeSettings(store, MarketFavoritesMenuService(store, mockk(relaxed = true)))
    protected val favoriteIds = MutableStateFlow<Set<String>>(emptySet())
    protected val favorites = mockk<MarketFavoritesManager>(relaxed = true) {
        every { favoriteCoinUids } returns favoriteIds
    }
    protected val holdings = MutableStateFlow(MarketHoldings(null, "USD", false, emptyList(), isLoading = true))
    protected val walletHoldings = object : MarketWalletHoldings {
        override fun observe(): Flow<MarketHoldings> = holdings.onStart { delay(holdingsDelayMs) }
    }
    protected var holdingsDelayMs = 0L
    protected val wallets = MutableStateFlow<List<Wallet>>(emptyList())
    protected val walletManager = mockk<IWalletManager> {
        every { activeWallets } answers { wallets.value }
        every { activeWalletsFlow } returns wallets
    }
    protected val marketKit = mockk<MarketKitWrapper>()
    protected var baseCurrency = Currency("USD", "$", 2)
    protected val currencyUpdates = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    protected val currencyManager = mockk<CurrencyManager> {
        every { this@mockk.baseCurrency } answers { this@MarketHomeViewModelFixture.baseCurrency }
        every { baseCurrencyUpdatedFlow } returns currencyUpdates
        every { currencies } returns listOf(Currency("USD", "$", 2), Currency("EUR", "€", 2))
    }
    protected val catalog = (1..25).map { marketCoin("c$it", rank = it, price = "$it") }

    /** Follows the virtual time of the test scheduler. */
    protected val clock = object : Clock {
        override fun now() = Instant.parse("2026-12-22T12:00:00Z") + scheduler.currentTime.milliseconds
    }

    protected fun now() = clock.now().toEpochMilliseconds()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        places.byIdsHandler = { ids -> ids.map { marketCoin(it) } }
        places.coinsHandler = { q -> CoinsPage(catalog.drop((q.page - 1) * q.perPage).take(q.perPage), catalog.size) }
        coEvery { extras.usdRate(any()) } returns UsdRate.One
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    protected fun createViewModel(): MarketHomeViewModel {
        val dispatchers = TestDispatcherProvider(dispatcher, TestScope(dispatcher))
        val viewModel = MarketHomeViewModel(
            places, extras, settings, favorites, walletHoldings,
            FavoritesCatalogue(marketKit, walletManager, dispatchers),
            currencyManager, FakeFormatter(), dispatchers, clock,
        )
        settle()
        return viewModel
    }

    protected fun settle() = scheduler.advanceUntilIdle()

    protected val MarketHomeViewModel.state get() = uiState.value

    protected fun MarketHomeViewModel.rowIds() = state.list.rows.map { it.id }
}
