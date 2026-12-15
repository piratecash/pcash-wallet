package cash.p.terminal.modules.balance

import cash.p.terminal.core.BalanceSettingsStorage
import cash.p.terminal.manager.IConnectivityManager
import cash.p.terminal.wallet.BalanceSortType
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.balance.BalanceXRateRepository
import cash.p.terminal.wallet.customCoinUid
import cash.p.terminal.wallet.entities.BalanceData
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.models.CoinPrice
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.tonkit.Address
import io.mockk.every
import io.mockk.mockk
import io.reactivex.Observable
import io.reactivex.subjects.BehaviorSubject
import io.reactivex.subjects.PublishSubject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Test
import java.math.BigDecimal
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class DefaultBalanceServiceTest {

    private var walletUpdates: Observable<List<Wallet>> = Observable.just(emptyList())
    private var rateUpdates: Observable<Map<String, CoinPrice?>> = Observable.never()
    private var adapterReadiness: Observable<Unit> = Observable.never()

    private val activeWalletRepository = mockk<BalanceActiveWalletRepository> {
        every { itemsObservable } answers { walletUpdates }
    }
    private val xRateRepository = mockk<BalanceXRateRepository>(relaxed = true) {
        every { itemObservable } answers { rateUpdates }
        every { getLatestRates() } returns emptyMap()
    }
    private val adapterRepository = mockk<BalanceAdapterRepository>(relaxed = true) {
        every { readyObservable } answers { adapterReadiness }
        every { updatesObservable } returns Observable.never()
    }
    private val localStorage = mockk<BalanceSettingsStorage>(relaxed = true) {
        every { sortType } returns BalanceSortType.Value
    }
    private val accountManager = mockk<IAccountManager>(relaxed = true) {
        every { activeAccount } returns null
    }
    private val service = createService()

    @After
    fun tearDown() {
        service.close()
    }

    @Test
    fun awaitWalletsLoaded_firstUpdateWithNoWallets_completes() = runBlocking {
        service.start()

        val result = withTimeoutOrNull(TIMEOUT_MS) { service.awaitWalletsLoaded() }

        assertNotNull(result)
        assertEquals(emptyList(), service.balanceItemsFlow.value)
    }

    @Test
    fun balanceItemsFlow_ratesAndAdaptersBeforeWallets_staysNotLoaded() = runBlocking {
        walletUpdates = Observable.never()
        rateUpdates = Observable.just(emptyMap())
        adapterReadiness = Observable.just(Unit)

        service.start()
        val loaded = withTimeoutOrNull(PENDING_CHECK_MS) { service.balanceItemsFlow.first { it != null } }

        assertNull(loaded)
    }

    @Test
    fun balanceItemsFlow_adapterUpdateDuringWalletsUpdate_keepsTheNewerBalance() = runBlocking {
        val wallet = mockk<Wallet>(relaxed = true)
        val wallets = BehaviorSubject.createDefault(listOf(wallet))
        val adapterUpdates = PublishSubject.create<Wallet>()
        walletUpdates = wallets
        every { adapterRepository.updatesObservable } returns adapterUpdates
        val balance = AtomicReference(BigDecimal.ONE)
        val raceOnNextRead = AtomicBoolean(false)
        every { adapterRepository.balanceData(wallet) } answers {
            val read = balance.get()
            // The adapter update lands while this wallets update is still building its list.
            if (raceOnNextRead.compareAndSet(true, false)) {
                balance.set(BigDecimal.TEN)
                adapterUpdates.onNext(wallet)
                waitUntil { service.balanceOf(wallet) == BigDecimal.TEN }
            }
            BalanceData(read)
        }
        service.start()
        withTimeoutOrNull(TIMEOUT_MS) { service.balanceItemsFlow.first { service.balanceOf(wallet) == BigDecimal.ONE } }
        waitUntil { adapterUpdates.hasObservers() }

        raceOnNextRead.set(true)
        wallets.onNext(listOf(wallet))
        withTimeoutOrNull(TIMEOUT_MS) { service.balanceItemsFlow.first { service.balanceOf(wallet) == BigDecimal.TEN } }
        val overwritten = withTimeoutOrNull(PENDING_CHECK_MS) {
            service.balanceItemsFlow.first { service.balanceOf(wallet) == BigDecimal.ONE }
        }

        assertNull(overwritten)
        assertEquals(BigDecimal.TEN, service.balanceOf(wallet))
    }

    @Test
    fun awaitWalletsLoaded_beforeStart_staysPending() = runBlocking {
        val result = withTimeoutOrNull(PENDING_CHECK_MS) { service.awaitWalletsLoaded() }

        assertNull(result)
    }

    @Test
    fun balanceItemsFlow_tonJettonAliasesCustomFirstThenCatalog_keepsCatalogWithPriceAndSeparatesW5() = runBlocking {
        val nonBounceable = Address.parse(TON_USDT_MASTER).toUserFriendly(bounceable = false)
        val customUqWallet = tonJettonWallet(TokenType.Jetton(nonBounceable), custom = true, decimals = 6)
        val catalogEqWallet = tonJettonWallet(TokenType.Jetton(TON_USDT_MASTER), custom = false, decimals = 6)
        val w5CatalogWallet = tonJettonWallet(TokenType.TonW5Jetton(TON_USDT_MASTER), custom = false, decimals = 6)
        val usdtPrice = testCoinPrice("tether")

        walletUpdates = Observable.just(listOf(customUqWallet, catalogEqWallet, w5CatalogWallet))
        every { xRateRepository.getLatestRates() } returns mapOf("tether" to usdtPrice)
        every { adapterRepository.balanceData(any()) } returns BalanceData(BigDecimal.TEN)

        service.start()
        val items = withTimeoutOrNull(TIMEOUT_MS) { service.balanceItemsFlow.first { it != null } }

        assertNotNull(items)
        assertEquals(2, items.size)
        val v4Item = items.single { it.wallet.token.type is TokenType.Jetton }
        assertEquals(catalogEqWallet, v4Item.wallet)
        assertEquals(usdtPrice, v4Item.coinPrice)
        assertEquals(w5CatalogWallet, items.single { it.wallet.token.type is TokenType.TonW5Jetton }.wallet)
    }

    @Test
    fun balanceItemsFlow_customTonAliasesZeroDecimalsFirst_retainsPositiveDecimalsAlias() = runBlocking {
        val nonBounceable = Address.parse(TON_USDT_MASTER).toUserFriendly(bounceable = false)
        val zeroDecimalAutoEnabled = tonJettonWallet(TokenType.Jetton(TON_USDT_MASTER), custom = true, decimals = 0)
        val manualNineDecimals = tonJettonWallet(TokenType.Jetton(nonBounceable), custom = true, decimals = 9)

        walletUpdates = Observable.just(listOf(zeroDecimalAutoEnabled, manualNineDecimals))
        every { adapterRepository.balanceData(any()) } returns BalanceData(BigDecimal.ONE)

        service.start()
        val items = withTimeoutOrNull(TIMEOUT_MS) { service.balanceItemsFlow.first { it != null } }

        assertNotNull(items)
        assertEquals(listOf(manualNineDecimals), items.map { it.wallet })
    }

    @Test
    fun balanceItemsFlow_customTonAliasesBothPositiveDecimals_prefersCanonicalBounceable() = runBlocking {
        val nonBounceable = Address.parse(TON_USDT_MASTER).toUserFriendly(bounceable = false)
        val staleUqAlias = tonJettonWallet(TokenType.Jetton(nonBounceable), custom = true, decimals = 9)
        val correctedEqWallet = tonJettonWallet(TokenType.Jetton(TON_USDT_MASTER), custom = true, decimals = 6)

        walletUpdates = Observable.just(listOf(staleUqAlias, correctedEqWallet))
        every { adapterRepository.balanceData(any()) } returns BalanceData(BigDecimal.ONE)

        service.start()
        val items = withTimeoutOrNull(TIMEOUT_MS) { service.balanceItemsFlow.first { it != null } }

        assertNotNull(items)
        assertEquals(listOf(correctedEqWallet), items.map { it.wallet })
    }

    private fun tonJettonWallet(type: TokenType, custom: Boolean, decimals: Int): Wallet {
        val tonBlockchain = Blockchain(BlockchainType.Ton, "TON", null)
        val query = TokenQuery(BlockchainType.Ton, type)
        val coin = Coin(
            uid = if (custom) query.customCoinUid else "tether",
            name = "Tether USD",
            code = if (custom) "USD₮" else "USDT",
        )
        val token = Token(coin = coin, blockchain = tonBlockchain, type = type, decimals = decimals)
        return mockk(relaxed = true) {
            every { this@mockk.token } returns token
            every { this@mockk.coin } returns coin
            every { decimal } returns decimals
        }
    }

    private fun testCoinPrice(coinUid: String) = CoinPrice(
        coinUid = coinUid,
        currencyCode = "USD",
        value = BigDecimal.ONE,
        diff1h = null,
        diff24h = null,
        diff7d = null,
        diff30d = null,
        diff1y = null,
        diffAll = null,
        timestamp = 1L,
    )

    private fun DefaultBalanceService.balanceOf(wallet: Wallet): BigDecimal? =
        balanceItemsFlow.value?.find { it.wallet == wallet }?.balanceData?.available

    private fun waitUntil(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + TIMEOUT_MS
        while (!condition() && System.currentTimeMillis() < deadline) Thread.sleep(1)
    }

    // The constructor is private and the factory resolves its dependencies from the global Koin graph.
    private fun createService() = DefaultBalanceService::class.java.declaredConstructors.single { it.parameterCount == CONSTRUCTOR_PARAMS }
        .apply { isAccessible = true }
        .newInstance(
            activeWalletRepository,
            xRateRepository,
            adapterRepository,
            localStorage,
            mockk<IConnectivityManager>(relaxed = true),
            BalanceSorter(),
            accountManager,
        ) as DefaultBalanceService

    private companion object {
        const val CONSTRUCTOR_PARAMS = 7
        const val TIMEOUT_MS = 5_000L
        const val PENDING_CHECK_MS = 200L
        const val TON_USDT_MASTER = "EQCxE6mUtQJKFnGfaROTKOt1lZbDiiX1kCixRv7Nw2Id_sDs"
    }
}
