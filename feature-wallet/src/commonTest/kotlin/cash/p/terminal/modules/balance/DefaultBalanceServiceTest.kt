package cash.p.terminal.modules.balance

import cash.p.terminal.core.BalanceSettingsStorage
import cash.p.terminal.manager.IConnectivityManager
import cash.p.terminal.premium.domain.usecase.CheckPremiumUseCase
import cash.p.terminal.premium.domain.usecase.PremiumType
import cash.p.terminal.wallet.Account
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
import io.mockk.verify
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
    @Volatile
    private var premiumType = PremiumType.NONE
    private val checkPremiumUseCase = mockk<CheckPremiumUseCase> {
        every { getPremiumType() } answers { premiumType }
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

    @Test
    fun sortType_manualSelectedAfterPremiumGained_appliesTheSavedOrderAtOnce() = runBlocking {
        every { localStorage.sortType } returns BalanceSortType.Name
        every { localStorage.manualAssetOrder(ACCOUNT_ID) } returns ids("tron", "bitcoin", "ethereum")
        val service = startedServiceWith(
            nativeWallet("bitcoin", BigDecimal.ONE),
            nativeWallet("ethereum", BigDecimal.TEN),
            nativeWallet("tron", BigDecimal.ZERO),
        )

        premiumType = PremiumType.PIRATE
        service.sortType = BalanceSortType.Manual

        assertEquals(BalanceSortType.Manual, service.effectiveSortType)
        assertEquals(listOf("tron", "bitcoin", "ethereum"), service.coinUids())
        service.close()
    }

    @Test
    fun refreshPremium_premiumLostThenRegained_sortsByBalanceThenReturnsToTheStoredOrder() = runBlocking {
        premiumType = PremiumType.PIRATE
        val service = startedManualBitcoinBeforeEthereum()
        assertEquals(listOf("bitcoin", "ethereum"), service.coinUids())

        premiumType = PremiumType.NONE
        service.refreshPremium()

        assertEquals(BalanceSortType.Value, service.effectiveSortType)
        assertEquals(BalanceSortType.Manual, service.sortType)
        assertEquals(listOf("ethereum", "bitcoin"), service.coinUids())
        verify(exactly = 0) { localStorage.sortType = any() }
        verify(exactly = 0) { localStorage.setManualAssetOrder(any(), any()) }

        premiumType = PremiumType.TRIAL
        service.refreshPremium()

        assertEquals(BalanceSortType.Manual, service.effectiveSortType)
        assertEquals(listOf("bitcoin", "ethereum"), service.coinUids())
        service.close()
    }

    @Test
    fun applyCachedPremium_premiumAfterTheList_resortsToTheStoredOrder() = runBlocking {
        val service = startedManualBitcoinBeforeEthereum()
        assertEquals(listOf("ethereum", "bitcoin"), service.coinUids())

        service.applyCachedPremium(PremiumType.PIRATE)

        assertEquals(BalanceSortType.Manual, service.effectiveSortType)
        assertEquals(listOf("bitcoin", "ethereum"), service.coinUids())
        service.close()
    }

    @Test
    fun applyCachedPremium_none_keepsPremium() = runBlocking {
        premiumType = PremiumType.PIRATE
        val service = startedManualBitcoinBeforeEthereum()

        service.applyCachedPremium(PremiumType.NONE)

        assertEquals(BalanceSortType.Manual, service.effectiveSortType)
        assertEquals(listOf("bitcoin", "ethereum"), service.coinUids())
        service.close()
    }

    @Test
    fun saveManualOrder_activeAccount_storesAndShowsTheNewOrder() = runBlocking {
        premiumType = PremiumType.PIRATE
        every { localStorage.sortType } returns BalanceSortType.Manual
        val service = startedServiceWith(
            nativeWallet("bitcoin", BigDecimal.ONE),
            nativeWallet("ethereum", BigDecimal.TEN),
        )
        assertEquals(listOf("ethereum", "bitcoin"), service.coinUids())

        service.saveManualOrder(ACCOUNT_ID, ids("bitcoin", "ethereum"))

        assertEquals(listOf("bitcoin", "ethereum"), service.coinUids())
        verify { localStorage.setManualAssetOrder(ACCOUNT_ID, ids("bitcoin", "ethereum")) }
        service.close()
    }

    @Test
    fun handleWalletsUpdate_assetsAddedToASavedManualOrder_appendsThemByBalance() = runBlocking {
        premiumType = PremiumType.PIRATE
        every { localStorage.sortType } returns BalanceSortType.Manual
        every { localStorage.manualAssetOrder(ACCOUNT_ID) } returns ids("bitcoin", "ethereum")
        val ethereum = nativeWallet("ethereum", BigDecimal.TEN)
        val bitcoin = nativeWallet("bitcoin", BigDecimal.ONE)
        val wallets = BehaviorSubject.createDefault(listOf(ethereum, bitcoin))
        val service = startedService(wallets)
        assertEquals(listOf("bitcoin", "ethereum"), service.coinUids())

        val tron = nativeWallet("tron", BigDecimal.ONE)
        wallets.onNext(listOf(ethereum, bitcoin, tron))
        service.awaitCoinUids("bitcoin", "ethereum", "tron")
        val solana = nativeWallet("solana", BigDecimal.TEN)
        wallets.onNext(listOf(ethereum, bitcoin, tron, solana))
        service.awaitCoinUids("bitcoin", "ethereum", "solana", "tron")
        service.close()
    }

    /** Manual sort saved as bitcoin, ethereum; ethereum holds the larger balance. */
    private suspend fun startedManualBitcoinBeforeEthereum(): DefaultBalanceService {
        every { localStorage.sortType } returns BalanceSortType.Manual
        every { localStorage.manualAssetOrder(ACCOUNT_ID) } returns ids("bitcoin", "ethereum")
        return startedServiceWith(
            nativeWallet("bitcoin", BigDecimal.ONE),
            nativeWallet("ethereum", BigDecimal.TEN),
        )
    }

    private suspend fun startedServiceWith(vararg wallets: Wallet) = startedService(Observable.just(wallets.toList()))

    private suspend fun startedService(wallets: Observable<List<Wallet>>): DefaultBalanceService {
        walletUpdates = wallets
        every { adapterRepository.balanceData(any()) } answers {
            BalanceData(balances.getValue(firstArg<Wallet>().coin.uid))
        }
        return createService().apply {
            start()
            withTimeoutOrNull(TIMEOUT_MS) { awaitWalletsLoaded() }
        }
    }

    private val balances = mutableMapOf<String, BigDecimal>()

    private fun nativeWallet(uid: String, balance: BigDecimal): Wallet {
        balances[uid] = balance
        val coin = Coin(uid = uid, name = uid, code = uid)
        val token = mockk<Token>(relaxed = true) {
            every { tokenQuery } returns tokenQuery(uid)
            every { blockchainType } returns BlockchainType.Ethereum
            every { type } returns TokenType.Native
        }
        val account = mockk<Account> { every { id } returns ACCOUNT_ID }
        return mockk(relaxed = true) {
            every { this@mockk.token } returns token
            every { this@mockk.coin } returns coin
            every { this@mockk.account } returns account
        }
    }

    private fun tokenQuery(uid: String) = TokenQuery(BlockchainType.Ethereum, TokenType.Eip20(uid))

    private fun ids(vararg uids: String) = uids.map { tokenQuery(it).id }

    private fun DefaultBalanceService.coinUids() = balanceItemsFlow.value.orEmpty().map { it.wallet.coin.uid }

    private suspend fun DefaultBalanceService.awaitCoinUids(vararg uids: String) {
        val reached = withTimeoutOrNull(TIMEOUT_MS) { balanceItemsFlow.first { coinUids() == uids.toList() } }
        assertNotNull(reached, "expected ${uids.toList()}, got ${coinUids()}")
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
            checkPremiumUseCase,
        ) as DefaultBalanceService

    private companion object {
        const val CONSTRUCTOR_PARAMS = 8
        const val ACCOUNT_ID = "account-1"
        const val TIMEOUT_MS = 5_000L
        const val PENDING_CHECK_MS = 200L
        const val TON_USDT_MASTER = "EQCxE6mUtQJKFnGfaROTKOt1lZbDiiX1kCixRv7Nw2Id_sDs"
    }
}
