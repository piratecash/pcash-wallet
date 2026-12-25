package cash.p.terminal.modules.coin.page

import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.modules.coin.TokenWalletActions
import cash.p.terminal.modules.market.data.HoldingWallet
import cash.p.terminal.modules.market.data.MarketExtrasRepository
import cash.p.terminal.modules.market.data.MarketHolding
import cash.p.terminal.modules.market.data.MarketHoldings
import cash.p.terminal.modules.market.data.MarketWalletHoldings
import cash.p.terminal.modules.market.data.UsdRate
import cash.p.terminal.modules.market.home.FakeFormatter
import cash.p.terminal.modules.market.home.FakePlaces
import cash.p.terminal.modules.market.home.marketCoin
import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.network.pirate.domain.market.CoinCard
import cash.p.terminal.network.pirate.domain.market.CoinLinks
import cash.p.terminal.network.pirate.domain.market.CoinNetwork
import cash.p.terminal.network.pirate.domain.market.CoinTicker
import cash.p.terminal.network.pirate.domain.market.PricePoint
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.FullCoin
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.favorites.MarketFavoritesManager
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.ILanguageManager
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.entities.Currency
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import java.math.BigDecimal

internal val noLinks = CoinLinks(
    homepage = emptyList(), blockchainSite = emptyList(), officialForum = emptyList(), chat = emptyList(),
    announcement = emptyList(), github = emptyList(), bitbucket = emptyList(), twitterScreenName = null,
    facebookUsername = null, bitcointalkIdentifier = null, telegramChannelIdentifier = null, subredditUrl = null,
)

internal fun coinCard(
    id: String,
    price: String? = "1",
    changes: Map<ChartPeriod, String> = emptyMap(),
    rank: Int? = 5,
    description: Map<String, String> = emptyMap(),
    links: CoinLinks = noLinks,
    networks: List<CoinNetwork> = emptyList(),
) = CoinCard(
    id = id, name = id, symbol = id, image = null, rank = rank,
    circulatingSupply = null, totalSupply = null, maxSupply = null,
    prices = price?.let { mapOf("usd" to BigDecimal(it)) }.orEmpty(),
    marketCaps = emptyMap(), fullyDilutedValuations = emptyMap(),
    priceChanges = changes.mapValues { mapOf("usd" to BigDecimal(it.value)) },
    marketCapChange24h = emptyMap(),
    ath = emptyMap(), athPercentages = emptyMap(), athDates = emptyMap(),
    atl = emptyMap(), atlPercentages = emptyMap(), atlDates = emptyMap(),
    high24h = emptyMap(), low24h = emptyMap(),
    categories = emptyList(), description = description, links = links, networks = networks,
    prevNeighborId = "before-$id", nextNeighborId = "after-$id",
    isActive = true, isCurrency = false, isRealCurrency = false,
)

/** A page of the coin "a" over fake sources. */
@OptIn(ExperimentalCoroutinesApi::class)
abstract class CoinPageTest {

    internal val scheduler = TestCoroutineScheduler()
    internal val dispatcher = StandardTestDispatcher(scheduler)
    internal val places = FakePlaces()
    internal val extras = mockk<MarketExtrasRepository>()
    internal val ethereum = Blockchain(BlockchainType.Ethereum, "Ethereum", null)
    internal val native = Token(Coin("a", "a", "A"), ethereum, TokenType.Native, 18)
    internal val marketKit = mockk<MarketKitWrapper> {
        every { fullCoins(any<List<String>>()) } returns listOf(FullCoin(native.coin, listOf(native)))
    }
    internal val walletActions = mockk<TokenWalletActions>(relaxed = true) {
        every { addable(any()) } returns native
        every { canChangeWallets() } returns true
        every { needsScan(any()) } returns false
    }
    internal val favorites = mockk<MarketFavoritesManager>(relaxed = true) {
        every { favoriteCoinUids } returns MutableStateFlow(emptySet())
    }
    internal var holdingsSubscriptions = 0
    internal val holdings = MutableStateFlow(MarketHoldings("account", "USD", false, emptyList()))
    internal val walletHoldings = object : MarketWalletHoldings {
        override fun observe(): Flow<MarketHoldings> = holdings.also { holdingsSubscriptions++ }
    }
    internal val currencyUpdates = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    internal var baseCurrency = Currency("USD", "$", 2)
    internal val currencyManager = mockk<CurrencyManager> {
        every { this@mockk.baseCurrency } answers { this@CoinPageTest.baseCurrency }
        every { baseCurrencyUpdatedFlow } returns currencyUpdates
        every { currencies } returns listOf(Currency("USD", "$", 2))
    }
    internal val languageManager = mockk<ILanguageManager> { every { currentLanguage } returns "en" }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        coEvery { extras.usdRate(any()) } returns UsdRate.One
        places.cardHandler = { coinCard(it) }
        places.byIdsHandler = { ids -> ids.map { marketCoin(it, volume = "70") } }
        places.seriesHandler = { id, _ -> prices.getValue(id) }
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    /** The whole series of "a" costs 10, of "b" 5 and of "c" 2. */
    internal val prices = mapOf("a" to 10.0, "b" to 5.0, "c" to 2.0)
        .mapValues { (_, price) -> listOf(PricePoint(0, price), PricePoint(4_000, price)) }.toMutableMap()

    internal fun settle() = scheduler.advanceUntilIdle()

    internal fun createViewModel(
        key: CoinPageKey = CoinPageKey("a"),
        walletActions: TokenWalletActions = this.walletActions,
    ): CoinPageViewModel = newViewModel(key, walletActions).also { settle() }

    /** Without [settle]: inside a composition the scheduler also runs the endless frame loop. */
    internal fun newViewModel(key: CoinPageKey, walletActions: TokenWalletActions): CoinPageViewModel {
        val loader =
            CoinPageLoader(places, extras, marketKit, TestDispatcherProvider(dispatcher, TestScope(dispatcher)))
        return CoinPageViewModel(
            key, loader, places, walletActions, favorites, walletHoldings, currencyManager, languageManager,
            FakeFormatter(),
        )
    }

    internal val CoinPageViewModel.state get() = uiState.value

    internal fun CoinPageViewModel.lineValues() =
        state.chart.lines.associate { it.kind to it.series.points.last().value }

    internal val nativeWallet = mockk<Wallet> { every { token } returns native }

    internal fun holding(isHidden: Boolean = false, wallets: List<HoldingWallet> = emptyList()) = MarketHolding(
        coinUid = "a", symbol = "A", name = "a", imageUrl = null, isCustom = false, amount = BigDecimal("3"),
        price = BigDecimal.ONE, value = BigDecimal("3"), countedValue = BigDecimal("3"), isPartlyExcluded = false,
        isHidden = isHidden, wallets = wallets,
    )

    internal fun setHoldings(vararg items: MarketHolding) {
        holdings.value = MarketHoldings("account", "USD", false, items.toList())
        settle()
    }
}

internal fun ticker(
    market: String? = "Binance",
    quote: String? = "usdt",
    targetId: String? = "tether",
    volumeUsd: String? = "100",
    percent: String? = "10",
    price: String? = "2",
    priceUsd: String? = "2",
    from: String? = "a",
    tradeUrl: String? = null,
) = CoinTicker(
    fromSymbol = from, targetSymbol = quote, targetId = targetId, market = market, marketUrl = null,
    tradeUrl = tradeUrl, price = price?.let(::BigDecimal), priceUsd = priceUsd?.let(::BigDecimal),
    volume = BigDecimal("777"), volumeUsd = volumeUsd?.let(::BigDecimal),
    volumePercent = percent?.let(::BigDecimal), trustScore = "",
)
