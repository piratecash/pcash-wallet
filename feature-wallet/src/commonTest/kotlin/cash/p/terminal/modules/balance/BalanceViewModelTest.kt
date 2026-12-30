package cash.p.terminal.modules.balance

import cash.p.terminal.core.AppearanceSettingsStore
import cash.p.terminal.core.BalanceSettingsStorage
import cash.p.terminal.core.ICoinManager
import cash.p.terminal.core.managers.OfflineModeManager
import cash.p.terminal.core.managers.PriceManager
import cash.p.terminal.core.managers.SaplingPauseWarning
import cash.p.terminal.core.managers.SaplingPauseWarningProvider
import cash.p.terminal.core.managers.SeedPhraseQrCrypto
import cash.p.terminal.core.storage.ExcludedFromTotalWalletStorage
import cash.p.terminal.core.storage.PendingMultiSwapStorage
import cash.p.terminal.wallet.StackingType
import cash.p.terminal.modules.address.AddressHandlerFactory
import cash.p.terminal.modules.address.AddressParserChain
import cash.p.terminal.modules.address.IAddressHandler
import cash.p.terminal.modules.displayoptions.DisplayDiffOptionType
import cash.p.terminal.modules.displayoptions.DisplayPricePeriod
import cash.p.terminal.modules.emergencytransfer.EmergencyTransferBanner
import cash.p.terminal.modules.emergencytransfer.EmergencyTransferBannerProvider
import cash.p.terminal.modules.offline.OperationAvailability
import cash.p.terminal.modules.settings.appearance.PriceChangeInterval
import cash.p.terminal.modules.walletconnect.ConnectionLinkResult
import cash.p.terminal.modules.walletconnect.SupportState
import cash.p.terminal.premium.domain.usecase.PremiumType
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.ActiveAccountState
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.AdapterState
import cash.p.terminal.wallet.BalanceSortType
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.amount.BitcoinUnit
import cash.p.terminal.wallet.balance.BalanceViewType
import cash.p.terminal.wallet.balance.DeemedValue
import cash.p.terminal.wallet.entities.BalanceData
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.hardware.HardwareCardLockState
import cash.p.terminal.wallet.hardware.HardwareCardVerificationManager
import cash.p.terminal.wallet.managers.IBalanceHiddenManager
import cash.p.terminal.wallet.models.CoinPrice
import cash.p.terminal.wallet.tokenQueryId
import cash.p.terminal.wallet.useCases.WalletUseCase
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.clearMocks
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import cash.p.terminal.ui_compose.entities.ViewState
import cash.p.terminal.wallet.balance.BalanceItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.koin.dsl.module
import org.koin.test.KoinTest
import org.koin.test.get
import org.koin.test.KoinTestRule
import java.math.BigDecimal
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class BalanceViewModelTest : KoinTest {

    private val scheduler = TestCoroutineScheduler()
    private val transferBanner = MutableStateFlow<EmergencyTransferBanner?>(null)
    private val saplingWarning = MutableStateFlow<SaplingPauseWarning?>(null)
    private val ioExecutor = Executors.newSingleThreadExecutor { Thread(it, IO_THREAD) }
    private var ioDispatcher: CoroutineDispatcher = ioExecutor.asCoroutineDispatcher()
    private var defaultDispatcher: CoroutineDispatcher = Dispatchers.Unconfined
    private var walletVisibilityFlow: MutableSharedFlow<Unit>? = null
    private var walletBalanceHiddenProvider: ((String) -> Boolean)? = null
    private val excludedByAccount = mutableMapOf<String, MutableStateFlow<Set<String>>>()
    private var observeForActiveAccountOverride:
        ((Flow<ActiveAccountState>) -> Flow<Pair<String?, Set<String>>>)? = null
    private val totalBalance = mockk<TotalBalance>(relaxed = true)
    private val lockStateFlow = MutableStateFlow(HardwareCardLockState.UNLOCKED)
    private val bitcoinUnitFlow = MutableStateFlow(BitcoinUnit.Btc)
    private val roundingFlow = MutableStateFlow(false)
    private val hardwareCardVerificationManager = mockk<HardwareCardVerificationManager>(relaxed = true) {
        every { activeAccountLockStateFlow } returns lockStateFlow
        every { isActiveAccountLocked } answers { lockStateFlow.value != HardwareCardLockState.UNLOCKED }
    }

    @get:Rule
    val koinRule = KoinTestRule.create {
        modules(
            module {
                single<IAccountManager> {
                    mockk(relaxed = true) {
                        every { activeAccountStateFlow } returns
                            MutableStateFlow<ActiveAccountState>(ActiveAccountState.NotLoaded)
                    }
                }
                single<IAdapterManager> { mockk(relaxed = true) }
                single<AppearanceSettingsStore> {
                    mockk(relaxed = true) { every { balanceTabButtonsEnabledFlow } returns MutableStateFlow(true) }
                }
                single<ICoinManager> { mockk(relaxed = true) }
                single<WalletUseCase> { mockk(relaxed = true) }
                single<SeedPhraseQrCrypto> { mockk(relaxed = true) }
                single<PendingMultiSwapStorage> {
                    mockk(relaxed = true) { every { observeForActiveAccount(any()) } returns flowOf(emptyList()) }
                }
                single<EmergencyTransferBannerProvider> {
                    mockk { every { observe() } returns transferBanner }
                }
                single<SaplingPauseWarningProvider> {
                    mockk { every { warningFlow(any()) } returns saplingWarning }
                }
                single<ExcludedFromTotalWalletStorage> {
                    mockk(relaxed = true) {
                        every { observeForActiveAccount(any()) } answers {
                            val activeFlow = firstArg<Flow<ActiveAccountState>>()
                            observeForActiveAccountOverride?.invoke(activeFlow) ?: activeFlow.flatMapLatest { state ->
                                val accountId = (state as? ActiveAccountState.ActiveAccount)?.account?.id
                                if (accountId != null) {
                                    excludedFlow(accountId).map { accountId to it }
                                } else {
                                    flowOf(null to emptySet())
                                }
                            }
                        }
                    }
                }
                single<OfflineModeManager> {
                    mockk(relaxed = true) { every { effectiveFlow } returns MutableStateFlow(emptySet()) }
                }
                single<HardwareCardVerificationManager> { hardwareCardVerificationManager }
                single<DispatcherProvider> {
                    object : DispatcherProvider {
                        override val io: CoroutineDispatcher get() = ioDispatcher
                        override val default: CoroutineDispatcher get() = defaultDispatcher
                        override val main: CoroutineDispatcher = Dispatchers.Unconfined
                        override val applicationScope: CoroutineScope = CoroutineScope(Dispatchers.Unconfined)
                    }
                }
            }
        )
    }

    private val balanceItems = MutableStateFlow<List<BalanceItem>?>(emptyList())
    private var effectiveSort: BalanceSortType = BalanceSortType.Manual
    private val cachedPremium = MutableSharedFlow<PremiumType>(extraBufferCapacity = 1)
    private val service = mockk<DefaultBalanceService>(relaxed = true) {
        every { balanceItemsFlow } returns balanceItems
        every { effectiveSortType } answers { effectiveSort }
        every { isPremium } answers { effectiveSort == BalanceSortType.Manual }
        every { sortType = any() } answers { effectiveSort = firstArg() }
        every { cachedPremiumTypeFlow } returns cachedPremium
        every { applyCachedPremium(any()) } answers {
            if (firstArg<PremiumType>().isPremium()) effectiveSort = BalanceSortType.Manual
        }
    }
    private val balanceViewItemFactory = mockk<BalanceViewItemFactory> {
        every { viewItem2(any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } answers {
            realBalanceViewItem2(firstArg<BalanceItem>().wallet)
        }
    }

    private val detectorThreads = Collections.synchronizedList(mutableListOf<String>())
    private val detected = CountDownLatch(1)
    private val parserChain = mockk<AddressParserChain> {
        every { supportedAddressHandlers(any()) } answers {
            // Coroutine debug mode appends " @coroutine#N" to the thread name.
            detectorThreads += Thread.currentThread().name.substringBefore(" @")
            detected.countDown()
            emptyList()
        }
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher(scheduler))
    }

    @After
    fun tearDown() {
        // The scan resumes on the IO thread after detection; let it finish before Main is reset.
        ioExecutor.shutdown()
        ioExecutor.awaitTermination(5, TimeUnit.SECONDS)
        Dispatchers.resetMain()
        unmockkAll()
    }

    @Test
    fun handleScannedData_plainAddress_detectsChainsOffCallerThread() {
        val viewModel = createViewModel()
        val callerThread = Thread.currentThread().name

        viewModel.handleScannedData(TRON_ADDRESS)

        assertTrue(
            "Chain detection ran on the caller (main) thread: $detectorThreads",
            callerThread !in detectorThreads,
        )
        assertTrue("Chain detection never ran", detected.await(5, TimeUnit.SECONDS))
        assertEquals(listOf(IO_THREAD), detectorThreads.toList())
    }

    @Test
    fun handleScannedData_newScanBeforePreviousResolved_previousResultDiscarded() {
        ioDispatcher = StandardTestDispatcher(scheduler)
        every { parserChain.supportedAddressHandlers(TRON_ADDRESS) } returns listOf(
            mockk<IAddressHandler> { every { blockchainType } returns BlockchainType.Tron }
        )
        val viewModel = createViewModel()

        viewModel.handleScannedData(TRON_ADDRESS)
        viewModel.handleScannedData(INVALID_QR)
        scheduler.advanceUntilIdle()

        assertNull(viewModel.uiState.openSend)
        assertNotNull(viewModel.uiState.errorMessage)
    }

    @Test
    fun uiState_transferBannerChanges_showsTheLatest() {
        val viewModel = createViewModel()
        val banner = EmergencyTransferBanner("dest", "transfer", EmergencyTransferBanner.Status.Confirming, 2)

        transferBanner.value = banner
        assertEquals(banner, viewModel.uiState.emergencyTransferBanner)

        transferBanner.value = null
        assertNull(viewModel.uiState.emergencyTransferBanner)
    }

    @Test
    fun uiState_saplingPauseWarning_shownForItsAccountOnly() {
        setActiveAccount(ACCOUNT_ID)
        val viewModel = createViewModel()
        val warning = SaplingPauseWarning(ACCOUNT_ID, Instant.parse("2027-01-12T00:00:00Z"), keyOnly = false)

        saplingWarning.value = warning
        assertEquals(warning, viewModel.uiState.saplingPauseWarning)

        setActiveAccount("other")
        assertNull(viewModel.uiState.saplingPauseWarning)

        setActiveAccount(ACCOUNT_ID)
        saplingWarning.value = null
        assertNull(viewModel.uiState.saplingPauseWarning)
    }

    @Test
    fun uiState_balanceItemsNotLoaded_drawsNothing() {
        balanceItems.value = null

        assertNull(createViewModel().uiState.viewState)
    }

    @Test
    fun balanceViewItems_unitOrRoundingChangesWithSameBalance_rowsAreRebuilt() {
        balanceItems.value = listOf(balanceItem(accountId = setActiveAccount("acc-1").id))
        createViewModel()
        fun conversions(count: Int) = verify(exactly = count) {
            balanceViewItemFactory.viewItem2(any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        }
        clearMocks(balanceViewItemFactory, answers = false)

        bitcoinUnitFlow.value = BitcoinUnit.Sats
        conversions(1)

        roundingFlow.value = true
        conversions(2)
    }

    @Test
    fun uiState_accountWithoutCoins_showsEmptyList() {
        val viewModel = createViewModel()

        assertEquals(ViewState.Success, viewModel.uiState.viewState)
        assertTrue(viewModel.uiState.balanceViewItems.isEmpty())
    }

    @Test
    fun uiState_severalUpdatesInARow_showsTheLatest() {
        val accountManager: IAccountManager = get()
        (accountManager.activeAccountStateFlow as MutableStateFlow).value =
            ActiveAccountState.ActiveAccount(mockk(relaxed = true) { every { id } returns "" })
        balanceItems.value = null
        val viewModel = createViewModel()
        val first = balanceItem()
        val latest = listOf(balanceItem(), balanceItem())

        balanceItems.value = listOf(first)
        balanceItems.value = latest

        assertEquals(latest.map { it.wallet }, viewModel.uiState.balanceViewItems.map { it.wallet })
    }

    @Test
    fun uiState_listBuiltForThePreviousAccount_isNotShown() {
        val accountManager: IAccountManager = get()
        every { accountManager.activeAccount } returns mockk(relaxed = true) { every { id } returns "current" }
        balanceItems.value = null
        val viewModel = createViewModel()

        balanceItems.value = listOf(balanceItem(accountId = "previous"))

        assertNull(viewModel.uiState.viewState)
    }

    @Test
    fun uiState_activeAccountSwitchedAwayFromShownRows_hidesThem() {
        val accountManager: IAccountManager = get()
        val shown = mockk<Account>(relaxed = true) { every { id } returns "shown" }
        val next = mockk<Account>(relaxed = true) { every { id } returns "next" }
        every { accountManager.activeAccount } returns shown
        (accountManager.activeAccountStateFlow as MutableStateFlow).value = ActiveAccountState.ActiveAccount(shown)
        val viewModel = createViewModel()
        balanceItems.value = listOf(balanceItem(accountId = "shown"))
        assertEquals(ViewState.Success, viewModel.uiState.viewState)

        every { accountManager.activeAccount } returns next
        (accountManager.activeAccountStateFlow as MutableStateFlow).value = ActiveAccountState.ActiveAccount(next)

        assertNull(viewModel.uiState.viewState)
        assertTrue(viewModel.uiState.balanceViewItems.isEmpty())
    }

    @Test
    fun totalBalance_excludedWallet_omitsFromTotalAndPreservesRowOrder() {
        val account = setActiveAccount("acc-1")
        val btc = balanceItem(accountId = account.id, tokenQueryId = "btc", total = BigDecimal("100"), pending = true)
        val eth = balanceItem(accountId = account.id, tokenQueryId = "eth", total = BigDecimal("50"), pending = false)
        excludedFlow(account.id).value = setOf("btc")
        balanceItems.value = listOf(btc, eth)

        val viewModel = createViewModel()

        verify { totalBalance.setTotalServiceItems(listOf(eth.toTotalServiceItem())) }
        assertEquals(listOf("btc", "eth"), viewModel.uiState.balanceViewItems.map { it.wallet.tokenQueryId })
        assertEquals(listOf(true, false), viewModel.uiState.balanceViewItems.map { it.excludedFromTotal })
    }

    @Test
    fun totalBalance_allWalletsExcluded_passesEmptyList() {
        val account = setActiveAccount("acc-1")
        val btc = balanceItem(accountId = account.id, tokenQueryId = "btc", total = BigDecimal("100"))
        val eth = balanceItem(accountId = account.id, tokenQueryId = "eth", total = BigDecimal("50"))
        excludedFlow(account.id).value = setOf("btc", "eth")
        balanceItems.value = listOf(btc, eth)

        createViewModel()

        verify { totalBalance.setTotalServiceItems(emptyList()) }
    }

    @Test
    fun uiState_excludedFlowEmits_updatesExcludedFlagAndTotalReactively() {
        val account = setActiveAccount("acc-1")
        val btc = balanceItem(accountId = account.id, tokenQueryId = "btc", total = BigDecimal("100"))
        val eth = balanceItem(accountId = account.id, tokenQueryId = "eth", total = BigDecimal("50"))
        balanceItems.value = listOf(btc, eth)
        val viewModel = createViewModel()
        assertEquals(listOf(false, false), viewModel.uiState.balanceViewItems.map { it.excludedFromTotal })

        excludedFlow(account.id).value = setOf("btc")

        assertEquals(listOf(true, false), viewModel.uiState.balanceViewItems.map { it.excludedFromTotal })
        verify { totalBalance.setTotalServiceItems(listOf(eth.toTotalServiceItem())) }

        excludedFlow(account.id).value = emptySet()

        assertEquals(listOf(false, false), viewModel.uiState.balanceViewItems.map { it.excludedFromTotal })
        verify { totalBalance.setTotalServiceItems(listOf(btc.toTotalServiceItem(), eth.toTotalServiceItem())) }
    }

    @Test
    fun accountSwitch_delayedExclusionEmission_waitsBeforePublishingNewAccountTotal() {
        val publishedTotals = mutableListOf<List<TotalService.BalanceItem>?>()
        every { totalBalance.setTotalServiceItems(any()) } answers {
            publishedTotals += firstArg<List<TotalService.BalanceItem>?>()
        }
        val exclusionState = MutableStateFlow<Pair<String?, Set<String>>>("acc-a" to setOf("btc-a"))
        observeForActiveAccountOverride = { exclusionState }
        setActiveAccount("acc-a")
        val btcA = balanceItem(accountId = "acc-a", tokenQueryId = "btc-a", total = BigDecimal("10"))
        balanceItems.value = listOf(btcA)
        val viewModel = createViewModel()
        publishedTotals.clear()

        setActiveAccount("acc-b")
        val btcB = balanceItem(accountId = "acc-b", tokenQueryId = "btc-b", total = BigDecimal("20"))
        val ethB = balanceItem(accountId = "acc-b", tokenQueryId = "eth-b", total = BigDecimal("30"))
        // Account B items arrive before Account B exclusions emit (exclusionState still holds "acc-a").
        balanceItems.value = listOf(btcB, ethB)

        assertTrue(publishedTotals.isEmpty())
        assertTrue(viewModel.uiState.balanceViewItems.isEmpty())

        exclusionState.value = "acc-b" to setOf("eth-b")

        assertEquals(listOf(listOf(btcB.toTotalServiceItem())), publishedTotals)
        assertEquals(listOf(false, true), viewModel.uiState.balanceViewItems.map { it.excludedFromTotal })
    }

    @Test
    fun onExcludedBadgeClick_andDismiss_togglesShowExcludedInfoSheet() {
        val viewModel = createViewModel()
        assertFalse(viewModel.uiState.showExcludedInfoSheet)

        viewModel.onExcludedBadgeClick()
        assertTrue(viewModel.uiState.showExcludedInfoSheet)

        viewModel.onExcludedInfoDismissed()
        assertFalse(viewModel.uiState.showExcludedInfoSheet)
    }

    @Test
    fun refreshBalanceVisibility_interruptingRebuild_retainsLatestExclusions() {
        val pendingDefaultTasks = ArrayDeque<Runnable>()
        var queueDefaultTasks = false
        var interceptNextRebuild = false
        var totalServiceUpdates = 0
        defaultDispatcher = object : CoroutineDispatcher() {
            override fun isDispatchNeeded(context: CoroutineContext): Boolean = queueDefaultTasks

            override fun dispatch(context: CoroutineContext, block: Runnable) {
                pendingDefaultTasks.addLast(block)
            }
        }
        every { totalBalance.setTotalServiceItems(any()) } answers {
            totalServiceUpdates++
            if (interceptNextRebuild) {
                queueDefaultTasks = true
            }
        }
        val visibilityChanges = MutableSharedFlow<Unit>(extraBufferCapacity = 2)
        walletVisibilityFlow = visibilityChanges
        var hideBtc = false
        walletBalanceHiddenProvider = { tokenQueryId -> hideBtc && tokenQueryId == "btc" }

        val account = setActiveAccount("acc-1")
        val btc = balanceItem(accountId = account.id, tokenQueryId = "btc", total = BigDecimal("100"))
        val eth = balanceItem(accountId = account.id, tokenQueryId = "eth", total = BigDecimal("50"))
        balanceItems.value = listOf(btc, eth)
        val viewModel = createViewModel()
        assertTrue(visibilityChanges.tryEmit(Unit))
        assertEquals(listOf(false, false), viewModel.uiState.balanceViewItems.map { it.excludedFromTotal })

        val updatesBeforeExclusion = totalServiceUpdates
        interceptNextRebuild = true
        excludedFlow(account.id).value = setOf("btc")
        while (totalServiceUpdates == updatesBeforeExclusion && pendingDefaultTasks.isNotEmpty()) {
            pendingDefaultTasks.removeFirst().run()
        }
        assertEquals(updatesBeforeExclusion + 1, totalServiceUpdates)
        assertTrue(pendingDefaultTasks.isNotEmpty())
        assertEquals(listOf(false, false), viewModel.uiState.balanceViewItems.map { it.excludedFromTotal })

        hideBtc = true
        assertTrue(visibilityChanges.tryEmit(Unit))
        while (pendingDefaultTasks.isNotEmpty()) {
            pendingDefaultTasks.removeFirst().run()
        }

        assertEquals(listOf(false, true), viewModel.uiState.balanceViewItems.map { it.primaryValue.visible })
        assertEquals(listOf(true, false), viewModel.uiState.balanceViewItems.map { it.excludedFromTotal })
    }

    @Test
    fun setSortType_manual_stateShowsItOnceTheServiceHoldsIt() {
        effectiveSort = BalanceSortType.Value
        val viewModel = createViewModel()

        viewModel.setSortType(BalanceSortType.Manual)

        assertEquals(BalanceSortType.Manual, viewModel.uiState.sortType)
    }

    @Test
    fun startReorder_otherSort_staysOutOfTheMode() {
        effectiveSort = BalanceSortType.Value
        val viewModel = viewModelWithRows("a", "b")

        viewModel.startReorder()

        assertFalse(viewModel.uiState.reordering)
    }

    @Test
    fun startReorder_premiumLostWithUnchangedOrder_chipFallsBackToBalance() {
        val viewModel = viewModelWithRows("a", "b")
        assertEquals(BalanceSortType.Manual, viewModel.uiState.sortType)

        effectiveSort = BalanceSortType.Value
        viewModel.startReorder()

        assertEquals(BalanceSortType.Value, viewModel.uiState.sortType)
        assertFalse(viewModel.uiState.reordering)
    }

    @Test
    fun finishReorder_afterMove_savesTheShownOrderForTheActiveAccount() {
        val viewModel = viewModelWithRows("a", "b", "c")

        viewModel.startReorder()
        viewModel.moveReorderItem("c", "a")
        assertEquals(listOf("c", "a", "b"), viewModel.shownIds())
        viewModel.finishReorder()

        verify { service.saveManualOrder(ACCOUNT_ID, listOf("c", "a", "b")) }
        assertFalse(viewModel.uiState.reordering)
        assertEquals(listOf("c", "a", "b"), viewModel.shownIds())
    }

    @Test
    fun finishReorder_walletsChangedDuringTheEdit_savesExactlyTheShownIds() {
        val viewModel = viewModelWithRows("a", "b", "c")
        viewModel.startReorder()
        viewModel.moveReorderItem("c", "a")

        balanceItems.value = listOf("b", "c", "d").map { balanceItem(accountId = ACCOUNT_ID, tokenQueryId = it) }
        assertEquals(listOf("c", "b", "d"), viewModel.shownIds())
        viewModel.moveReorderItem("d", "c")
        viewModel.finishReorder()

        verify { service.saveManualOrder(ACCOUNT_ID, listOf("d", "c", "b")) }
    }

    @Test
    fun finishReorder_premiumLostDuringTheEdit_savesNothing() {
        val viewModel = viewModelWithRows("a", "b")
        viewModel.startReorder()
        viewModel.moveReorderItem("b", "a")

        effectiveSort = BalanceSortType.Value
        viewModel.finishReorder()

        verify(exactly = 0) { service.saveManualOrder(any(), any()) }
        assertFalse(viewModel.uiState.reordering)
        assertEquals(BalanceSortType.Value, viewModel.uiState.sortType)
    }

    @Test
    fun balanceItems_premiumLostOnAWalletUpdateDuringTheEdit_dropsTheDraft() {
        val viewModel = viewModelWithRows("a", "b")
        viewModel.startReorder()
        viewModel.moveReorderItem("b", "a")

        effectiveSort = BalanceSortType.Value
        balanceItems.value = listOf("a", "b", "c").map { balanceItem(accountId = ACCOUNT_ID, tokenQueryId = it) }

        assertFalse(viewModel.uiState.reordering)
        assertEquals(BalanceSortType.Value, viewModel.uiState.sortType)
        assertEquals(listOf("a", "b", "c"), viewModel.shownIds())
    }

    @Test
    fun onPageResume_premiumRegained_chipReturnsToManual() {
        effectiveSort = BalanceSortType.Value
        val viewModel = createViewModel()
        assertEquals(BalanceSortType.Value, viewModel.uiState.sortType)
        every { service.refreshPremium() } answers { effectiveSort = BalanceSortType.Manual }

        viewModel.onPageResume()

        assertEquals(BalanceSortType.Manual, viewModel.uiState.sortType)
        assertTrue(viewModel.uiState.manualSortAvailable)
    }

    @Test
    fun cachedPremiumTypeFlow_premiumArrivesAfterTheList_chipSwitchesToManual() {
        effectiveSort = BalanceSortType.Value
        val viewModel = createViewModel()

        cachedPremium.tryEmit(PremiumType.PIRATE)

        assertEquals(BalanceSortType.Manual, viewModel.uiState.sortType)
    }

    @Test
    fun cachedPremiumTypeFlow_noneDuringTheEdit_keepsTheDraft() {
        val viewModel = viewModelWithRows("a", "b")
        viewModel.startReorder()
        viewModel.moveReorderItem("b", "a")

        cachedPremium.tryEmit(PremiumType.NONE)

        assertTrue(viewModel.uiState.reordering)
        assertEquals(listOf("b", "a"), viewModel.shownIds())
    }

    @Test
    fun cancelReorder_afterMove_restoresTheOrderAndSavesNothing() {
        val viewModel = viewModelWithRows("a", "b")
        viewModel.startReorder()
        viewModel.moveReorderItem("b", "a")

        viewModel.cancelReorder()

        verify(exactly = 0) { service.saveManualOrder(any(), any()) }
        assertEquals(listOf("a", "b"), viewModel.shownIds())
        assertFalse(viewModel.uiState.reordering)
    }

    @Test
    fun activeAccountLockState_lockedDuringReorder_cancelsReorder() {
        val viewModel = viewModelWithRows("a", "b")
        viewModel.startReorder()
        viewModel.moveReorderItem("b", "a")

        lockStateFlow.value = HardwareCardLockState.LOCKED
        scheduler.advanceUntilIdle()

        assertFalse(viewModel.uiState.reordering)
        assertEquals(listOf("a", "b"), viewModel.shownIds())
        verify(exactly = 0) { service.saveManualOrder(any(), any()) }
    }

    @Test
    fun activeAccountState_switchedDuringTheEdit_dropsTheDraft() {
        val viewModel = viewModelWithRows("a", "b")
        viewModel.startReorder()

        setActiveAccount("another")

        assertFalse(viewModel.uiState.reordering)
        verify(exactly = 0) { service.saveManualOrder(any(), any()) }
    }

    @Test
    fun activeAccountState_sameAccountReEmitted_keepsTheDraft() {
        val viewModel = viewModelWithRows("a", "b")
        viewModel.startReorder()
        viewModel.moveReorderItem("b", "a")

        setActiveAccount(ACCOUNT_ID)

        assertTrue(viewModel.uiState.reordering)
        assertEquals(listOf("b", "a"), viewModel.shownIds())
    }

    private fun viewModelWithRows(vararg ids: String): BalanceViewModel {
        setActiveAccount(ACCOUNT_ID)
        balanceItems.value = ids.map { balanceItem(accountId = ACCOUNT_ID, tokenQueryId = it) }
        return createViewModel()
    }

    private fun BalanceViewModel.shownIds() = uiState.balanceViewItems.map { it.wallet.tokenQueryId }

    private fun excludedFlow(accountId: String): MutableStateFlow<Set<String>> =
        excludedByAccount.getOrPut(accountId) { MutableStateFlow(emptySet()) }

    private fun setActiveAccount(accountId: String, accountType: AccountType? = null): Account {
        val accountManager: IAccountManager = get()
        val account = mockk<Account>(relaxed = true) {
            every { id } returns accountId
            accountType?.let { every { type } returns it }
        }
        every { accountManager.activeAccount } returns account
        (accountManager.activeAccountStateFlow as MutableStateFlow).value = ActiveAccountState.ActiveAccount(account)
        return account
    }

    @Test
    fun isStackingEnabled_stellarKeyAccount_isFalse() {
        setActiveAccount("stellar", AccountType.StellarSecretKey("key"))

        assertFalse(createViewModel().isStackingEnabled)
    }

    @Test
    fun isStackingEnabled_evmAddressAccount_isTrue() {
        setActiveAccount("evm", AccountType.EvmAddress("0x0000000000000000000000000000000000000001"))

        assertTrue(createViewModel().isStackingEnabled)
    }

    @Test
    fun uiState_watchAccountHoldingOnlyWdash_opensWdashStaking() {
        val account = setActiveAccount("watch")
        balanceItems.value = listOf(
            balanceItem(accountId = account.id, tokenQueryId = "btc"),
            balanceItem(accountId = account.id, tokenQueryId = "wdash", eip20Contract = StackingType.WDASH.contract),
        )

        assertEquals(StackingType.WDASH, createViewModel().uiState.watchStakingType)
    }

    @Test
    fun uiState_noStakingCoin_watchStakingTypeIsNull() {
        val account = setActiveAccount("watch")
        balanceItems.value = listOf(balanceItem(accountId = account.id, tokenQueryId = "btc"))

        assertNull(createViewModel().uiState.watchStakingType)
    }

    @Test
    fun handleScannedData_offlineTransactionPayload_opensOfflineBroadcast() {
        val viewModel = createViewModel()

        viewModel.handleScannedData("  $OFFLINE_PAYLOAD\n")

        assertEquals(OFFLINE_PAYLOAD, viewModel.uiState.openOfflineBroadcast)
        assertTrue("Address detection ran for an offline transaction", detectorThreads.isEmpty())
    }

    @Test
    fun handleScannedData_rawTransactionHex_opensOfflineBroadcast() {
        val viewModel = createViewModel()

        viewModel.handleScannedData(RAW_TX_HEX)

        assertEquals(RAW_TX_HEX, viewModel.uiState.openOfflineBroadcast)
        assertTrue("Address detection ran for an offline transaction", detectorThreads.isEmpty())
    }

    @Test
    fun handleScannedData_activeAccountLocked_ignoresScanWithoutOpeningConnectionLink() {
        lockStateFlow.value = HardwareCardLockState.LOCKED
        val platformActions = mockk<BalancePlatformActions>(relaxed = true)
        val viewModel = createViewModel(platformActions)

        viewModel.handleScannedData("wc:test@2")

        coVerify(exactly = 0) { platformActions.openConnectionLink(any(), any()) }
        assertTrue(detectorThreads.isEmpty())
        assertNull(viewModel.uiState.openOfflineBroadcast)
        assertNull(viewModel.uiState.openSend)
    }

    @Test
    fun handleScannedData_connectionLinkFails_reportsWhyUntilHandled() {
        val notSupported = ConnectionLinkResult.WalletConnectNotSupported(SupportState.NotSupported)
        val viewModel = createViewModel(platformActions(ConnectionLinkResult.InvalidLink, notSupported))

        viewModel.handleScannedData("wc:test@2")
        assertTrue(viewModel.walletConnectPairingFailed)
        viewModel.onHandleRoute()
        assertFalse(viewModel.walletConnectPairingFailed)

        viewModel.handleScannedData("wc:test@2")
        assertEquals(SupportState.NotSupported, viewModel.walletConnectNotSupported)
        viewModel.onHandleRoute()
        assertNull(viewModel.walletConnectNotSupported)
    }

    private fun createViewModel(
        platformActions: BalancePlatformActions = platformActions(null),
    ): BalanceViewModel {
        val addressHandlerFactory = mockk<AddressHandlerFactory> {
            every { parserChain(null) } returns parserChain
        }
        return BalanceViewModel(
            service = service,
            balanceViewItemFactory = balanceViewItemFactory,
            balanceViewTypeManager = mockk {
                every { balanceViewTypeFlow } returns MutableStateFlow(BalanceViewType.entries.first())
            },
            totalBalance = totalBalance,
            localStorage = mockk<BalanceSettingsStorage>(relaxed = true) {
                every { displayDiffOptionType } returns DisplayDiffOptionType.BOTH
                every { displayDiffPricePeriod } returns DisplayPricePeriod.ONE_DAY
                every { bitcoinUnitFlow } returns this@BalanceViewModelTest.bitcoinUnitFlow
                every { isRoundingAmountMainPageFlow } returns roundingFlow
            },
            platformActions = platformActions,
            addressHandlerFactory = addressHandlerFactory,
            priceManager = mockk<PriceManager>(relaxed = true) {
                every { priceChangeIntervalFlow } returns MutableStateFlow(PriceChangeInterval.entries.first())
                every { displayPricePeriodFlow } returns MutableStateFlow(DisplayPricePeriod.ONE_DAY)
                every { displayDiffOptionTypeFlow } returns MutableStateFlow(DisplayDiffOptionType.BOTH)
            },
            balanceHiddenManager = mockk<IBalanceHiddenManager>(relaxed = true) {
                every { anyWalletVisibilityChangedFlow } returns (walletVisibilityFlow ?: MutableSharedFlow())
                every { isWalletBalanceHidden(any()) } answers {
                    walletBalanceHiddenProvider?.invoke(firstArg()) ?: false
                }
            },
        )
    }

    private companion object {
        const val IO_THREAD = "scan-io"
        const val ACCOUNT_ID = "acc-1"
        const val TRON_ADDRESS = "TJRabPrwbZy45sbavfcjinPJC18kjpRTv8"
        const val INVALID_QR = "not an address"
        const val OFFLINE_PAYLOAD = "pcash:tx:v1:payload"
        const val RAW_TX_HEX = "0200000001abcdef0123456789abcdef"
    }
}

private fun platformActions(vararg results: ConnectionLinkResult?) = mockk<BalancePlatformActions>(relaxed = true) {
    coEvery { openConnectionLink(any(), any()) } returnsMany results.toList()
}

private fun balanceItem(
    accountId: String = "",
    tokenQueryId: String = "token-$accountId",
    total: BigDecimal = BigDecimal.ONE,
    pending: Boolean = false,
    eip20Contract: String? = null,
): BalanceItem {
    val wallet = mockk<Wallet>(relaxed = true) {
        every { account.id } returns accountId
        every { this@mockk.tokenQueryId } returns tokenQueryId
        eip20Contract?.let {
            every { token.type } returns TokenType.Eip20(it)
            every { token.blockchainType } returns BlockchainType.BinanceSmartChain
        }
    }
    val state = if (pending) AdapterState.Syncing() else AdapterState.Synced
    val coinPrice = CoinPrice(
        coinUid = "coin",
        currencyCode = "USD",
        value = total,
        diff1h = null,
        diff24h = null,
        diff7d = null,
        diff30d = null,
        diff1y = null,
        diffAll = null,
        timestamp = 0L,
    )
    return BalanceItem(
        wallet = wallet,
        balanceData = BalanceData(available = total),
        state = state,
        sendAllowed = true,
        coinPrice = coinPrice,
    )
}

private fun realBalanceViewItem2(wallet: Wallet) = BalanceViewItem2(
    wallet = wallet,
    primaryValue = DeemedValue("1", dimmed = false, visible = true),
    exchangeValue = DeemedValue("$1", dimmed = false, visible = true),
    diff = null,
    fullDiff = "",
    secondaryValue = DeemedValue("$1", dimmed = false, visible = true),
    sendAvailability = OperationAvailability.Available,
    syncingProgress = SyncingProgress(null, null),
    syncingTextValue = null,
    syncedUntilTextValue = null,
    failedIconVisible = false,
    badge = null,
    swapAvailability = OperationAvailability.Available,
    errorMessage = null,
    isWatchAccount = false,
    isSwipeToDeleteEnabled = true,
    displayDiffOptionType = DisplayDiffOptionType.BOTH,
    stackingUnpaid = null,
)
