package cash.p.terminal.modules.balance

import cash.p.terminal.core.BalanceSettingsStorage
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.managers.BalanceHiddenManager
import cash.p.terminal.core.storage.AccountDaos
import cash.p.terminal.core.storage.ExcludedFromTotalWalletDao
import cash.p.terminal.core.storage.ExcludedFromTotalWalletStorage
import cash.p.terminal.core.storage.StorageRouter
import cash.p.terminal.modules.market.data.MarketHoldings
import cash.p.terminal.modules.market.data.total
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.ActiveAccountState
import cash.p.terminal.wallet.AdapterState
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.WalletFactory
import cash.p.terminal.wallet.balance.BalanceItem
import cash.p.terminal.wallet.balance.BalanceService
import cash.p.terminal.wallet.customCoinUid
import cash.p.terminal.wallet.entities.BalanceData
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.hardware.HardwareCardLockState
import cash.p.terminal.wallet.hardware.HardwareCardVerificationManager
import cash.p.terminal.wallet.models.CoinPrice
import cash.p.terminal.wallet.tokenQueryId
import cash.p.terminal.wallet.zcashMnemonicAccount
import io.horizontalsystems.core.BackgroundManagerState
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.IBackgroundManager
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.entities.Currency
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.koin.core.qualifier.named
import org.koin.dsl.module
import org.koin.test.KoinTestRule
import java.math.BigDecimal

@OptIn(ExperimentalCoroutinesApi::class)
class DefaultMarketWalletHoldingsTest {

    private val accountA = zcashMnemonicAccount("acc-a")
    private val accountB = zcashMnemonicAccount("acc-b")

    private val usdtEth = wallet(USDT, BlockchainType.Ethereum, TokenType.Eip20("0xeth"))
    private val usdtBsc = wallet(USDT, BlockchainType.BinanceSmartChain, TokenType.Eip20("0xbsc"))
    private val eth = wallet(ETH, BlockchainType.Ethereum, TokenType.Native)
    private val bnb = wallet(BNB, BlockchainType.BinanceSmartChain, TokenType.Native)

    private val balanceItems = MutableStateFlow<List<BalanceItem>?>(null)
    private val accountState = MutableStateFlow<ActiveAccountState>(ActiveAccountState.ActiveAccount(accountA))
    private val excludedIds = mapOf(
        accountA.id to MutableStateFlow<List<String>>(emptyList()),
        accountB.id to MutableStateFlow<List<String>>(emptyList()),
    )
    private val currencyUpdates = MutableSharedFlow<Unit>()
    private val lockedAccountIds = mutableSetOf<String>()
    private val lockState = MutableStateFlow(HardwareCardLockState.UNLOCKED)
    private var currency = USD
    private var isBalanceHidden = false
    private val services = mutableListOf<BalanceService>()

    private val currencyManager = mockk<CurrencyManager> {
        every { baseCurrency } answers { currency }
        every { baseCurrencyUpdatedFlow } returns currencyUpdates
    }

    @get:Rule
    val koinRule = KoinTestRule.create {
        modules(module { factory<BalanceService>(named("wallet")) { createService() } })
    }

    @Test
    fun observe_coinInTwoNetworks_sumsThemIntoOneHolding() = runTest {
        balanceItems.value = listOf(item(usdtEth, "10", "2"), item(eth, "1", "3000"), item(usdtBsc, "5", "2"))

        val holdings = collectHoldings(hiddenManager()).last()

        assertEquals(listOf("tether", "ethereum"), holdings.items.map { it.coinUid })
        val usdt = holdings.items.first()
        assertAmount("15", usdt.amount)
        assertAmount("2", usdt.price)
        assertAmount("30", usdt.value)
        assertAmount("30", usdt.countedValue)
        assertFalse(usdt.isPartlyExcluded)
        assertEquals(listOf("10", "5"), usdt.wallets.map { it.amount.stripTrailingZeros().toPlainString() })
    }

    @Test
    fun observe_walletsOfACoin_tellSyncedAndEmptyOnesApart() = runTest {
        val locked = item(usdtEth, "0", "2")
            .copy(balanceData = BalanceData(BigDecimal.ZERO, minimumBalance = BigDecimal.ONE))
        val syncing = item(usdtBsc, "0.0", "2").copy(state = AdapterState.Syncing())
        balanceItems.value = listOf(locked, syncing)

        val wallets = collectHoldings(hiddenManager()).last().items.single().wallets

        assertEquals(listOf(usdtEth, usdtBsc), wallets.map { it.wallet })
        assertEquals(listOf(true, false), wallets.map { it.isSynced })
        assertEquals(listOf(false, true), wallets.map { it.isEmpty })
    }

    @Test
    fun observe_oneNetworkExcluded_countsOnlyTheOther() = runTest {
        balanceItems.value = listOf(item(usdtEth, "10", "2"), item(usdtBsc, "5", "2"))
        val emitted = collectHoldings(hiddenManager())

        exclude(accountA, usdtBsc)
        runCurrent()

        val usdt = emitted.last().items.single()
        assertAmount("30", usdt.value)
        assertAmount("20", usdt.countedValue)
        assertTrue(usdt.isPartlyExcluded)
        assertAmount("20", emitted.last().total())
    }

    @Test
    fun observe_oneWalletOfTwoHidden_hidesTheCoinButNotTheTotal() = runTest {
        balanceItems.value = listOf(item(usdtEth, "10", "2"), item(usdtBsc, "5", "2"), item(eth, "1", "3000"))
        val hiddenManager = hiddenManager()
        val emitted = collectHoldings(hiddenManager)
        assertEquals(listOf(false, false), emitted.last().items.map { it.isHidden })

        hiddenManager.toggleWalletBalanceHidden(usdtBsc.tokenQueryId)
        runCurrent()

        assertEquals(listOf(true, false), emitted.last().items.map { it.isHidden })
        assertEquals(listOf(false, true), emitted.last().items.first().wallets.map { it.isHidden })
        assertFalse(emitted.last().isTotalHidden)
    }

    @Test
    fun observe_balanceHidden_hidesTotalAndRowsExceptTheRevealedOne() = runTest {
        balanceItems.value = listOf(item(usdtEth, "10", "2"), item(eth, "1", "3000"))
        val hiddenManager = hiddenManager()
        val emitted = collectHoldings(hiddenManager)

        hiddenManager.setBalanceHidden(true)
        hiddenManager.toggleWalletBalanceHidden(eth.tokenQueryId)
        runCurrent()

        assertTrue(emitted.last().isTotalHidden)
        assertEquals(listOf(true, false), emitted.last().items.map { it.isHidden })
    }

    @Test
    fun observe_priceZeroOrMissing_leavesValuesUnknown() = runTest {
        balanceItems.value = listOf(item(usdtEth, "10", "0"), item(eth, "1", null))

        val items = collectHoldings(hiddenManager()).last().items

        assertEquals(2, items.size)
        items.forEach {
            assertNull(it.price)
            assertNull(it.value)
            assertNull(it.countedValue)
        }
    }

    @Test
    fun observe_accountLockedUntilItsCardIsScanned_showsNoAccountUntilUnlocked() = runTest {
        balanceItems.value = listOf(item(eth, "1", "3000"))
        lockedAccountIds += accountA.id
        lockState.value = HardwareCardLockState.LOCKED
        val emitted = collectHoldings(hiddenManager())

        assertNull(emitted.last().accountId)
        assertTrue(emitted.last().items.isEmpty())

        lockedAccountIds.clear()
        lockState.value = HardwareCardLockState.UNLOCKED
        runCurrent()

        assertEquals(accountA.id, emitted.last().accountId)
        assertEquals(listOf("ethereum"), emitted.last().items.map { it.coinUid })
    }

    @Test
    fun observe_balanceChanges_emitsNewAmount() = runTest {
        balanceItems.value = listOf(item(eth, "1", "3000"))
        val emitted = collectHoldings(hiddenManager())

        balanceItems.value = listOf(item(eth, "2", "3000"))
        runCurrent()

        assertAmount("6000", emitted.last().total())
    }

    @Test
    fun observe_currencyChanges_keepsCodeAndPricesTogether() = runTest {
        balanceItems.value = listOf(item(eth, "1", "3000"))
        val emitted = collectHoldings(hiddenManager())

        currency = EUR
        currencyUpdates.emit(Unit)
        runCurrent()
        balanceItems.value = listOf(item(eth, "1", "2500", EUR))
        runCurrent()

        assertEquals("EUR", emitted.last().currencyCode)
        assertEquals(
            setOf("USD" to 3000, "EUR" to 2500),
            emitted.map { it.currencyCode to it.items.single().price?.toInt() }.toSet(),
        )
    }

    @Test
    fun observe_currencyChangesWithoutAnyPrice_emitsNewCode() = runTest {
        balanceItems.value = listOf(item(eth, "1", null))
        val emitted = collectHoldings(hiddenManager())

        currency = EUR
        currencyUpdates.emit(Unit)
        runCurrent()

        assertEquals("EUR", emitted.last().currencyCode)
    }

    @Test
    fun observe_accountSwitched_dropsOldCoinsBeforeNewOnesLoad() = runTest {
        balanceItems.value = listOf(item(eth, "1", "3000"))
        val bnbOfB = wallet(BNB, BlockchainType.BinanceSmartChain, TokenType.Native, accountB)
        exclude(accountB, bnbOfB)
        val emitted = collectHoldings(hiddenManager())

        accountState.value = ActiveAccountState.ActiveAccount(accountB)
        runCurrent()
        assertTrue(emitted.last().isLoading)
        assertTrue(emitted.last().hasAccount)
        assertTrue(emitted.last().items.isEmpty())

        balanceItems.value = listOf(item(bnbOfB, "1", "600"))
        runCurrent()
        assertFalse(emitted.last().isLoading)
        assertEquals("binancecoin", emitted.last().items.single().coinUid)
        assertTrue(emitted.last().items.single().isPartlyExcluded)
    }

    @Test
    fun observe_noAccount_reportsItWithoutItems() = runTest {
        balanceItems.value = listOf(item(eth, "1", "3000"))
        val emitted = collectHoldings(hiddenManager())

        accountState.value = ActiveAccountState.ActiveAccount(null)
        runCurrent()

        assertEquals(
            MarketHoldings(accountId = null, currencyCode = "USD", isTotalHidden = false, items = emptyList()),
            emitted.last(),
        )
    }

    @Test
    fun observe_accountsOrWalletsNotLoaded_isLoading() = runTest {
        accountState.value = ActiveAccountState.NotLoaded
        val emitted = collectHoldings(hiddenManager())
        assertTrue(emitted.last().isLoading)

        accountState.value = ActiveAccountState.ActiveAccount(accountA)
        runCurrent()
        assertTrue(emitted.last().isLoading)

        balanceItems.value = emptyList()
        runCurrent()
        assertFalse(emitted.last().isLoading)
    }

    @Test
    fun observe_tokenAddedByUser_isCustomWithItsOwnImage() = runTest {
        val type = TokenType.Eip20("0xmine")
        val uid = TokenQuery(BlockchainType.Ethereum, type).customCoinUid
        val custom = wallet(Coin(uid, "Mine", "MINE", image = "https://img/mine.png"), BlockchainType.Ethereum, type)
        balanceItems.value = listOf(item(custom, "1", null), item(eth, "1", "3000"))

        val items = collectHoldings(hiddenManager()).last().items

        assertEquals(listOf(true, false), items.map { it.isCustom })
        assertEquals("https://img/mine.png", items.first().imageUrl)
        assertNotNull(items.last().imageUrl)
    }

    @Test
    fun observe_twoCollectors_shareOneServiceClosedAfterTheLast() = runTest {
        val holdings = createHoldings(hiddenManager())
        val first = backgroundScope.launch { holdings.observe().collect {} }
        val second = backgroundScope.launch { holdings.observe().collect {} }
        runCurrent()
        assertEquals(1, services.size)
        verify(exactly = 1) { services.single().start() }

        first.cancel()
        runCurrent()
        verify(exactly = 0) { services.single().close() }

        second.cancel()
        runCurrent()
        verify(exactly = 1) { services.single().close() }
    }

    @Test
    fun observe_lockedPendingExcludedAndUnpriced_totalEqualsBalanceScreen() = runTest {
        val withLocked = item(eth, "1", "3000").copy(
            balanceData = BalanceData(
                available = BigDecimal("1"),
                timeLocked = BigDecimal("0.5"),
                notRelayed = BigDecimal("0.25"),
                pending = BigDecimal("0.125"),
                stackingUnpaid = BigDecimal("7"),
                minimumBalance = BigDecimal("3"),
            )
        )
        val items = listOf(withLocked, item(usdtEth, "10", "2"), item(usdtBsc, "5", "2"), item(bnb, "9", "0"))
        balanceItems.value = items
        exclude(accountA, usdtBsc)
        val hiddenManager = hiddenManager()

        val total = collectHoldings(hiddenManager).last().total()

        val balanceScreenTotal = balanceScreenTotal(hiddenManager, items.filterNot { it.wallet == usdtBsc })
        assertAmount("5645", balanceScreenTotal)
        assertAmount("5645", total)
    }

    private fun balanceScreenTotal(hiddenManager: BalanceHiddenManager, included: List<BalanceItem>): BigDecimal? {
        val totalService = TotalService(currencyManager, mockk(), mockk(), hiddenManager)
        totalService.setItems(included.map(BalanceItem::toTotalServiceItem))
        return (totalService.stateFlow.value as TotalService.State.Visible).currencyValue?.value
    }

    private fun TestScope.collectHoldings(hiddenManager: BalanceHiddenManager): List<MarketHoldings> {
        val emitted = mutableListOf<MarketHoldings>()
        val holdings = createHoldings(hiddenManager)
        backgroundScope.launch { holdings.observe().collect { emitted += it } }
        runCurrent()
        return emitted
    }

    private fun TestScope.createHoldings(hiddenManager: BalanceHiddenManager) = DefaultMarketWalletHoldings(
        accountManager = mockk<IAccountManager> { every { activeAccountStateFlow } returns accountState },
        excludedFromTotalWalletStorage = ExcludedFromTotalWalletStorage(storageRouter(), dispatcherProvider()),
        balanceHiddenManager = hiddenManager,
        currencyManager = currencyManager,
        dispatcherProvider = dispatcherProvider(),
        hardwareCardVerificationManager = mockk<HardwareCardVerificationManager> {
            every { activeAccountLockStateFlow } returns lockState
            every { isAccountLocked(any<String>()) } answers { firstArg<String>() in lockedAccountIds }
        },
    )

    private fun TestScope.hiddenManager() = BalanceHiddenManager(
        localStorage = mockk<BalanceSettingsStorage> {
            every { balanceAutoHideEnabled } returns false
            every { balanceHidden } answers { isBalanceHidden }
            every { balanceHidden = any() } answers { isBalanceHidden = firstArg() }
        },
        backgroundManager = mockk<IBackgroundManager> {
            every { stateFlow } returns MutableStateFlow(BackgroundManagerState.Unknown)
        },
        dispatcherProvider = dispatcherProvider(),
    )

    private fun TestScope.dispatcherProvider() =
        TestDispatcherProvider(StandardTestDispatcher(testScheduler), backgroundScope)

    private fun storageRouter(): StorageRouter {
        val dao = mockk<ExcludedFromTotalWalletDao> {
            every { observeTokenQueryIds(any()) } answers { excludedIds.getValue(firstArg()) }
        }
        val daos = mockk<AccountDaos> { every { excludedFromTotalWalletDao() } returns dao }
        return mockk { every { account(any()) } returns daos }
    }

    private fun createService(): BalanceService = mockk<BalanceService>(relaxUnitFun = true) {
        every { balanceItemsFlow } returns balanceItems
    }.also { services += it }

    private fun exclude(account: Account, wallet: Wallet) {
        excludedIds.getValue(account.id).value = listOf(wallet.tokenQueryId)
    }

    private fun wallet(
        coin: Coin,
        blockchainType: BlockchainType,
        tokenType: TokenType,
        account: Account = accountA,
    ): Wallet {
        val token = Token(coin, Blockchain(blockchainType, blockchainType.uid, null), tokenType, decimals = 18)
        return checkNotNull(WalletFactory(mockk(relaxed = true)).create(token, account, null))
    }

    private fun item(wallet: Wallet, amount: String, price: String?, currency: Currency = USD) = BalanceItem(
        wallet = wallet,
        balanceData = BalanceData(available = BigDecimal(amount)),
        state = AdapterState.Synced,
        sendAllowed = true,
        coinPrice = price?.let { coinPrice(wallet.coin.uid, currency.code, BigDecimal(it)) },
    )

    private fun coinPrice(coinUid: String, currencyCode: String, value: BigDecimal) = CoinPrice(
        coinUid = coinUid,
        currencyCode = currencyCode,
        value = value,
        diff1h = null,
        diff24h = null,
        diff7d = null,
        diff30d = null,
        diff1y = null,
        diffAll = null,
        timestamp = 0,
    )

    private fun assertAmount(expected: String, actual: BigDecimal?) {
        assertEquals(BigDecimal(expected).stripTrailingZeros(), actual?.stripTrailingZeros())
    }

    private companion object {
        val USD = Currency("USD", "$", 2)
        val EUR = Currency("EUR", "€", 2)
        val USDT = Coin(uid = "tether", name = "Tether", code = "USDT")
        val ETH = Coin(uid = "ethereum", name = "Ethereum", code = "ETH")
        val BNB = Coin(uid = "binancecoin", name = "BNB", code = "BNB")
    }
}
