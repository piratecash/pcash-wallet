package cash.p.terminal.modules.transactions

import cash.p.terminal.core.ITransactionsAdapter
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.TransactionSettingsStorage
import cash.p.terminal.core.managers.AmlStatusManager
import cash.p.terminal.core.managers.AddressLabelManager
import cash.p.terminal.core.managers.AddressMetadataManager
import cash.p.terminal.core.managers.BalanceHiddenManager
import cash.p.terminal.core.managers.PoisonAddressManager
import cash.p.terminal.core.managers.TransactionAdapterManager
import cash.p.terminal.core.managers.TransactionHiddenManager
import cash.p.terminal.core.usecase.SyncPendingMultiSwapUseCase
import cash.p.terminal.core.usecase.UpdateSwapProviderTransactionsStatusUseCase
import cash.p.terminal.core.storage.SwapProviderTransactionsStorage
import cash.p.terminal.core.utils.SwapTransactionMatcher
import cash.p.terminal.entities.transactionrecords.PendingTransactionRecord
import cash.p.terminal.entities.transactionrecords.TransactionRecord
import cash.p.terminal.modules.balance.token.addresspoisoning.AddressPoisoningViewMode
import cash.p.terminal.modules.contacts.ContactsRepository
import cash.p.terminal.modules.multiswap.providers.AndroidUnstoppableProviderTitles
import cash.p.terminal.modules.transactionInfo.noSpeedUp
import cash.p.terminal.modules.transactions.poison_status.PoisonStatus
import cash.p.terminal.premium.domain.PremiumSettings
import cash.p.terminal.ui_compose.entities.ViewState
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.ActiveAccountState
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.IWalletManager
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.amount.BitcoinUnit
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.managers.TransactionDisplayLevel
import cash.p.terminal.wallet.managers.TransactionHiddenState
import cash.p.terminal.wallet.testCoinAmountFormatter
import cash.p.terminal.wallet.transaction.TransactionSource
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.Translator
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.helpers.DateHelper
import io.mockk.clearMocks
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import io.mockk.verify
import java.math.BigDecimal
import junit.framework.TestCase.assertEquals
import junit.framework.TestCase.assertNull
import junit.framework.TestCase.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.koin.test.KoinTest
import org.koin.test.KoinTestRule
import java.time.LocalDate

/**
 * Tests that wallet switch does not show stale transactions.
 *
 * Verifies that when user switches between wallets (accounts), the ViewModel:
 * 1. Immediately shows Loading state (not old transactions)
 * 2. Shows new transactions arriving after switch (defense is at service/repo layer)
 * 3. Shows correct transactions once new data arrives after adapters ready
 * 4. Handles edge case of switching between empty-transaction accounts
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TransactionsViewModelWalletSwitchTest : KoinTest {

    private val dispatcher = UnconfinedTestDispatcher()

    // Mocks
    private val service = mockk<TransactionsService>(relaxed = true)
    private val transactionViewItemFactory = mockk<TransactionViewItemFactory>(relaxed = true)
    private val balanceHiddenManager = mockk<BalanceHiddenManager>(relaxed = true)
    private val transactionAdapterManager = mockk<TransactionAdapterManager>(relaxed = true)
    private val walletManager = mockk<IWalletManager>(relaxed = true)
    private val transactionFilterService = mockk<TransactionFilterService>(relaxed = true)
    private val transactionHiddenManager = mockk<TransactionHiddenManager>(relaxed = true)
    private val premiumSettings = mockk<PremiumSettings>(relaxed = true)
    private val amlStatusManager = mockk<AmlStatusManager>(relaxed = true)
    private val adapterManager = mockk<IAdapterManager>(relaxed = true)
    private val swapProviderTransactionsStorage = mockk<SwapProviderTransactionsStorage>(relaxed = true)
    private val contactsRepository = mockk<ContactsRepository>(relaxed = true)
    private val accountManager = mockk<IAccountManager>(relaxed = true)
    private val numberFormatter = mockk<IAppNumberFormatter> {
        every { format(any(), 0, 0, any(), any()) } answers { "#${firstArg<Number>()}" }
    }
    private val searchScanStateFlow = MutableStateFlow<SearchScanState>(SearchScanState.Idle)

    // Controllable flows
    private val bitcoinUnitFlow = MutableStateFlow(BitcoinUnit.Btc)
    private lateinit var activeAccountStateFlow: MutableStateFlow<ActiveAccountState>
    private lateinit var activeWalletsFlow: MutableStateFlow<List<Wallet>>
    private lateinit var adaptersReadyFlow: MutableStateFlow<Map<TransactionSource, ITransactionsAdapter>>
    private lateinit var initializationFlow: MutableStateFlow<Boolean>
    private lateinit var transactionItemsFlow: MutableStateFlow<List<TransactionItem>>
    private lateinit var filterStateFlow: MutableStateFlow<TransactionFilterService.State>
    private lateinit var syncingFlow: MutableStateFlow<Boolean>
    private lateinit var transactionHiddenFlow: MutableStateFlow<TransactionHiddenState>

    private var adapterVersion = 0

    @get:Rule
    val koinRule = KoinTestRule.create {
        modules(
            module {
                single { mockk<UpdateSwapProviderTransactionsStatusUseCase>(relaxed = true) }
                single { mockk<SyncPendingMultiSwapUseCase>(relaxed = true) }
                single {
                    mockk<PoisonAddressManager>(relaxed = true) {
                        every { poisonDbChangedFlow } returns MutableSharedFlow()
                    }
                }
                single {
                    mockk<AddressLabelManager>(relaxed = true) {
                        every { labelsChangedFlow } returns MutableSharedFlow()
                    }
                }
                single<IAccountManager> { accountManager }
            }
        )
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)

        activeAccountStateFlow = MutableStateFlow(ActiveAccountState.NotLoaded)
        activeWalletsFlow = MutableStateFlow(emptyList())
        adaptersReadyFlow = MutableStateFlow(emptyMap())
        initializationFlow = MutableStateFlow(false)
        transactionItemsFlow = MutableStateFlow(emptyList())
        syncingFlow = MutableStateFlow(false)
        transactionHiddenFlow = MutableStateFlow(
            TransactionHiddenState(
                transactionHidden = false,
                transactionHideEnabled = false,
                transactionDisplayLevel = TransactionDisplayLevel.LAST_2_TRANSACTIONS,
                transactionAutoHidePinExists = false
            )
        )

        filterStateFlow = MutableStateFlow(
            TransactionFilterService.State(
                blockchains = listOf(null),
                selectedBlockchain = null,
                filterTokens = listOf(null),
                selectedToken = null,
                transactionTypes = FilterTransactionType.values().toList(),
                selectedTransactionType = FilterTransactionType.All,
                resetEnabled = false,
                uniqueId = "test",
                contact = null,
                hideSuspiciousTx = false,
            )
        )

        every { accountManager.activeAccountStateFlow } returns activeAccountStateFlow
        every { walletManager.activeWalletsFlow } returns activeWalletsFlow
        every { walletManager.activeWallets } returns emptyList()
        every { transactionAdapterManager.adaptersReadyFlow } returns adaptersReadyFlow
        every { transactionAdapterManager.initializationFlow } returns initializationFlow
        every { service.transactionItemsFlow } returns transactionItemsFlow
        every { service.searchScanStateFlow } returns searchScanStateFlow
        every { service.syncingFlow } returns syncingFlow
        every { service.historyExhaustedFlow } returns MutableStateFlow(false)
        coEvery { service.oldestTimestamp() } returns null
        every { transactionFilterService.stateFlow } returns filterStateFlow
        every { transactionHiddenManager.transactionHiddenFlow } returns transactionHiddenFlow
        every { balanceHiddenManager.balanceHiddenFlow } returns MutableStateFlow(false)
        every { balanceHiddenManager.balanceHidden } returns false
        every { balanceHiddenManager.anyTransactionVisibilityChangedFlow } returns MutableSharedFlow()
        every { contactsRepository.contactsFlow } returns MutableStateFlow(emptyList())
        every { amlStatusManager.statusUpdates } returns MutableSharedFlow()
        every { amlStatusManager.enabledStateFlow } returns MutableStateFlow(false)
        every { amlStatusManager.isEnabled } returns false
        every { amlStatusManager.applyStatus(any()) } answers { firstArg() }
        every { premiumSettings.getAmlCheckShowAlert() } returns false
        every { swapProviderTransactionsStorage.observeAll() } returns flowOf(emptyList())
        every { transactionViewItemFactory.smartMiddleEnabledFlow } returns MutableStateFlow(true)
        every { transactionViewItemFactory.bitcoinUnitFlow } returns bitcoinUnitFlow

        coEvery { transactionViewItemFactory.convertToViewItemCached(any(), any(), any()) } answers {
            createMockViewItem(firstArg<TransactionItem>().record.uid)
        }
    }

    @After
    fun tearDown() {
        stopKoin()
        Dispatchers.resetMain()
        unmockkAll()
    }

    // region Wallet Switch Tests

    @Test
    fun walletSwitch_showsLoadingAndHidesOldTransactions() = runTest(dispatcher) {
        val walletsA = listOf(createWallet("account-A"))
        every { walletManager.activeWallets } returns walletsA
        activeWalletsFlow.value = walletsA

        val viewModel = createViewModel()
        advanceUntilIdle()

        emitAdaptersReady()
        advanceUntilIdle()
        transactionItemsFlow.value = listOf(
            createTransactionItem("tx-a1"),
            createTransactionItem("tx-a2"),
            createTransactionItem("tx-a3"),
        )
        advanceUntilIdle()

        assertEquals(ViewState.Success, viewModel.uiState.viewState)
        assertEquals(3, viewModel.uiState.transactions?.values?.flatten()?.size)

        // When: switch to wallet B
        val walletsB = listOf(createWallet("account-B"))
        every { walletManager.activeWallets } returns walletsB
        activeWalletsFlow.value = walletsB
        advanceUntilIdle()

        // Then: must show Loading, not old transactions
        assertEquals(ViewState.Loading, viewModel.uiState.viewState)
        assertNull(viewModel.uiState.transactions)
    }

    @Test
    fun walletSwitch_showsItemsArrivingAfterSwitch() = runTest(dispatcher) {
        val walletsA = listOf(createWallet("account-A"))
        every { walletManager.activeWallets } returns walletsA
        activeWalletsFlow.value = walletsA

        val viewModel = createViewModel()
        advanceUntilIdle()

        emitAdaptersReady()
        advanceUntilIdle()
        transactionItemsFlow.value = listOf(
            createTransactionItem("tx-a1"),
            createTransactionItem("tx-a2"),
            createTransactionItem("tx-a3"),
        )
        advanceUntilIdle()

        // When: switch to wallet B
        val walletsB = listOf(createWallet("account-B"))
        every { walletManager.activeWallets } returns walletsB
        activeWalletsFlow.value = walletsB
        advanceUntilIdle()

        // Items arrive from new account (service/repo layer prevents stale data)
        transactionItemsFlow.value = listOf(createTransactionItem("tx-b1"))
        advanceUntilIdle()

        // Then: items are processed normally — defense is at service/repo layer
        assertEquals(ViewState.Success, viewModel.uiState.viewState)
        val shownItems = viewModel.uiState.transactions?.values?.flatten()
        assertEquals(1, shownItems?.size)
        assertEquals("tx-b1", shownItems?.first()?.uid)
    }

    @Test
    fun walletSwitch_showsNewTransactionsAfterAdaptersReady() = runTest(dispatcher) {
        val walletsA = listOf(createWallet("account-A"))
        every { walletManager.activeWallets } returns walletsA
        activeWalletsFlow.value = walletsA

        val viewModel = createViewModel()
        advanceUntilIdle()

        emitAdaptersReady()
        advanceUntilIdle()
        transactionItemsFlow.value = listOf(
            createTransactionItem("tx-a1"),
            createTransactionItem("tx-a2"),
            createTransactionItem("tx-a3"),
        )
        advanceUntilIdle()

        // When: switch to wallet B
        val walletsB = listOf(createWallet("account-B"))
        every { walletManager.activeWallets } returns walletsB
        activeWalletsFlow.value = walletsB
        advanceUntilIdle()

        // Adapters become ready, then new items arrive
        emitAdaptersReady()
        advanceUntilIdle()
        transactionItemsFlow.value = listOf(createTransactionItem("tx-b1"))
        advanceUntilIdle()

        // Then: must show wallet B transactions
        assertEquals(ViewState.Success, viewModel.uiState.viewState)
        val shownItems = viewModel.uiState.transactions?.values?.flatten()
        assertEquals(1, shownItems?.size)
        assertEquals("tx-b1", shownItems?.first()?.uid)
    }

    @Test
    fun walletSwitch_emptyToEmpty_doesNotStayOnLoadingForever() = runTest(dispatcher) {
        val walletsA = listOf(createWallet("account-A"))
        every { walletManager.activeWallets } returns walletsA
        activeWalletsFlow.value = walletsA

        val viewModel = createViewModel()
        advanceUntilIdle()

        // Adapters ready, items stay empty
        emitAdaptersReady()
        advanceUntilIdle()

        // When: switch to wallet B which also has 0 transactions
        val walletsB = listOf(createWallet("account-B"))
        every { walletManager.activeWallets } returns walletsB
        activeWalletsFlow.value = walletsB
        advanceUntilIdle()

        // Adapters become ready for wallet B
        // transactionItemsFlow is still emptyList() — StateFlow dedup prevents emission
        emitAdaptersReady()
        advanceUntilIdle()

        // All adapters initialized — clears awaitingAdaptersAfterSwitch for empty accounts
        initializationFlow.value = true
        advanceUntilIdle()

        // Then: must NOT be stuck on Loading — should show Success with empty list
        assertEquals(ViewState.Success, viewModel.uiState.viewState)
        assertTrue(viewModel.uiState.transactions?.isEmpty() == true)
    }

    @Test
    fun walletSwitch_toEmptyWalletViaActiveAccount_clearsOldTransactionsAndIgnoresStaleItems() = runTest(dispatcher) {
        val walletA = createWallet("account-A")
        val accountA = walletA.account
        val accountB = Account(
            id = "account-B",
            name = "Empty B",
            type = mockk(relaxed = true),
            origin = AccountOrigin.Created,
            level = 0,
        )
        activeAccountStateFlow.value = ActiveAccountState.ActiveAccount(accountA)
        every { walletManager.activeWallets } returns listOf(walletA)
        activeWalletsFlow.value = listOf(walletA)

        val viewModel = createViewModel()
        advanceUntilIdle()
        emitAdaptersReady()
        advanceUntilIdle()
        transactionItemsFlow.value = listOf(createTransactionItem("tx-a1", accountId = "account-A"))
        advanceUntilIdle()
        assertEquals(1, viewModel.uiState.transactions?.values?.flatten()?.size)

        activeAccountStateFlow.value = ActiveAccountState.ActiveAccount(accountB)
        advanceUntilIdle()

        assertEquals(ViewState.Loading, viewModel.uiState.viewState)
        assertNull(viewModel.uiState.transactions)

        // Stale emission from account A before wallet manager finishes clearing wallets must be ignored.
        transactionItemsFlow.value = listOf(createTransactionItem("tx-a2", accountId = "account-A"))
        advanceUntilIdle()
        assertEquals(ViewState.Loading, viewModel.uiState.viewState)
        assertNull(viewModel.uiState.transactions)

        every { walletManager.activeWallets } returns emptyList()
        activeWalletsFlow.value = emptyList()
        transactionItemsFlow.value = emptyList()
        initializationFlow.value = true
        advanceUntilIdle()

        assertEquals(ViewState.Success, viewModel.uiState.viewState)
        assertTrue(viewModel.uiState.transactions?.isEmpty() == true)
    }

    @Test
    fun walletSwitch_emptyToEmptyViaActiveAccount_doesNotStayOnLoading() = runTest(dispatcher) {
        val accountA = Account("account-A", "Empty A", mockk(relaxed = true), AccountOrigin.Created, 0)
        val accountB = Account("account-B", "Empty B", mockk(relaxed = true), AccountOrigin.Created, 0)
        initializationFlow.value = true
        activeAccountStateFlow.value = ActiveAccountState.ActiveAccount(accountA)

        val viewModel = createViewModel()
        advanceUntilIdle()

        activeAccountStateFlow.value = ActiveAccountState.ActiveAccount(accountB)
        advanceUntilIdle()

        assertEquals(ViewState.Success, viewModel.uiState.viewState)
        assertTrue(viewModel.uiState.transactions?.isEmpty() == true)
    }

    @Test
    fun walletSwitch_staleWalletsReplayAfterActiveAccountAnnouncement_doesNotReverseOwnership() = runTest(dispatcher) {
        val walletA = createWallet("account-A")
        val accountB = Account("account-B", "Empty B", mockk(relaxed = true), AccountOrigin.Created, 0)
        activeAccountStateFlow.value = ActiveAccountState.ActiveAccount(accountB)
        every { walletManager.activeWallets } returns listOf(walletA)
        activeWalletsFlow.value = listOf(walletA)

        val viewModel = createViewModel()
        advanceUntilIdle()

        transactionItemsFlow.value = listOf(createTransactionItem("tx-a1", accountId = "account-A"))
        advanceUntilIdle()

        assertTrue(viewModel.uiState.transactions.isNullOrEmpty())
    }

    // endregion

    @Test
    fun transactionItems_outgoingFilterProviderSwap_excludesSwap() = runTest(dispatcher) {
        filterStateFlow.value = filterStateFlow.value.copy(
            selectedTransactionType = FilterTransactionType.Outgoing
        )
        coEvery {
            transactionViewItemFactory.convertToViewItemCached(any(), any(), any())
        } answers {
            val uid = firstArg<TransactionItem>().record.uid
            createMockViewItem(
                uid = uid,
                swapTransactionId = "swap-id".takeIf { uid == "swap" },
            )
        }
        val viewModel = createViewModel()

        transactionItemsFlow.value = listOf(
            createTransactionItem("swap"),
            createTransactionItem("send"),
        )
        advanceUntilIdle()

        assertEquals(
            listOf("send"),
            viewModel.uiState.transactions?.values?.flatten()?.map { it.uid },
        )
    }

    @Test
    fun searchScanState_scanningThenPausedWithoutResults_neverShowsFinalNoResults() = runTest(dispatcher) {
        val viewModel = createViewModel()
        startSearch(viewModel)

        searchScanStateFlow.value = SearchScanState.Scanning
        advanceUntilIdle()
        assertEquals(true, viewModel.uiState.searchScanning)
        assertNull(viewModel.uiState.searchPausedCount)

        searchScanStateFlow.value = SearchScanState.Paused(scannedCount = 12_345)
        advanceUntilIdle()
        assertEquals(false, viewModel.uiState.searchScanning)
        assertEquals("#12300", viewModel.uiState.searchPausedCount)
        assertEquals(emptyMap<String, List<TransactionViewItem>>(), viewModel.uiState.transactions)
    }

    @Test
    fun searchScanState_pausedWithResults_keepsResultsAndReportsPausedCount() = runTest(dispatcher) {
        val viewModel = createViewModel()
        startSearch(viewModel)

        transactionItemsFlow.value = listOf(createTransactionItem("match-1"))
        searchScanStateFlow.value = SearchScanState.Paused(scannedCount = 20_000)
        advanceUntilIdle()

        assertEquals(listOf("match-1"), viewModel.uiState.transactions?.values?.flatten()?.map { it.uid })
        assertEquals("#20000", viewModel.uiState.searchPausedCount)
    }

    @Test
    fun searchFurther_pausedWithResults_keepsResultsWhileScanning() = runTest(dispatcher) {
        val viewModel = createViewModel()
        startSearch(viewModel)
        transactionItemsFlow.value = listOf(createTransactionItem("match-1"))
        searchScanStateFlow.value = SearchScanState.Paused(scannedCount = 10_000)
        advanceUntilIdle()

        viewModel.searchFurther()
        searchScanStateFlow.value = SearchScanState.Scanning
        advanceUntilIdle()

        verify(exactly = 1) { service.searchFurther() }
        assertEquals(true, viewModel.uiState.searchScanning)
        assertEquals(listOf("match-1"), viewModel.uiState.transactions?.values?.flatten()?.map { it.uid })
    }

    @Test
    fun searchScanState_finishedEmpty_clearsPausedCount() = runTest(dispatcher) {
        val viewModel = createViewModel()
        startSearch(viewModel)
        searchScanStateFlow.value = SearchScanState.Paused(scannedCount = 10_000)
        advanceUntilIdle()

        searchScanStateFlow.value = SearchScanState.Finished
        advanceUntilIdle()

        assertEquals(false, viewModel.uiState.searchScanning)
        assertNull(viewModel.uiState.searchPausedCount)
    }

    // region Calendar

    @Test
    fun onPeriodSelect_range_serviceReceivesPeriodAndListRestarts() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()
        val listIdBefore = viewModel.uiState.transactionListId

        viewModel.onCalendarClick()
        viewModel.onPeriodSelect(range)
        advanceUntilIdle()

        verify { service.set(any(), any(), any(), any(), any(), any(), range) }
        assertEquals(range, viewModel.uiState.period.period)
        assertTrue(listIdBefore != viewModel.uiState.transactionListId)
    }

    @Test
    fun onBackToLatest_appliedPeriod_serviceReceivesNoPeriod() = runTest(dispatcher) {
        val viewModel = createViewModel()
        viewModel.onCalendarClick()
        viewModel.onPeriodSelect(range)
        advanceUntilIdle()
        clearMocks(service, answers = false)

        viewModel.onBackToLatest()
        advanceUntilIdle()

        verify(exactly = 1) { service.set(any(), any(), any(), any(), any(), any(), null) }
        assertNull(viewModel.uiState.period.period)
    }

    @Test
    fun filterTypeChange_appliedPeriod_keepsPeriod() = runTest(dispatcher) {
        val viewModel = createViewModel()
        viewModel.onCalendarClick()
        viewModel.onPeriodSelect(range)
        advanceUntilIdle()
        clearMocks(service, answers = false)

        filterStateFlow.value = filterStateFlow.value.copy(selectedTransactionType = FilterTransactionType.Incoming)
        advanceUntilIdle()

        verify { service.set(any(), any(), FilterTransactionType.Incoming, any(), any(), any(), range) }
        assertEquals(range, viewModel.uiState.period.period)
    }

    @Test
    fun transactionsHiddenAgain_periodAndSearch_clearsPeriodAndClosesSearch() = runTest(dispatcher) {
        val viewModel = createViewModel()
        startSearch(viewModel)
        viewModel.onCalendarClick()
        viewModel.onPeriodSelect(range)
        advanceUntilIdle()

        transactionHiddenFlow.value = transactionHiddenFlow.value.copy(transactionHidden = true, transactionHideEnabled = true)
        advanceUntilIdle()

        assertNull(viewModel.uiState.period.period)
        assertEquals(false, viewModel.uiState.searchActive)
        assertTrue(viewModel.uiState.transactionsHidden)
    }

    @Test
    fun onLeave_appliedPeriod_clearsPeriod() = runTest(dispatcher) {
        val viewModel = createViewModel()
        viewModel.onCalendarClick()
        viewModel.onPeriodSelect(range)
        advanceUntilIdle()

        viewModel.onLeave()
        advanceUntilIdle()

        assertNull(viewModel.uiState.period.period)
        verify { service.set(any(), any(), any(), any(), any(), any(), null) }
    }

    @Test
    fun onPeriodSelect_onlyToDatePeriod_requestsOldest() = runTest(dispatcher) {
        val viewModel = createViewModel()
        viewModel.onCalendarClick()
        viewModel.onPeriodSelect(range)
        advanceUntilIdle()
        coVerify(exactly = 0) { service.oldestTimestamp() }

        viewModel.onCalendarClick()
        viewModel.onPeriodSelect(TransactionPeriod(from = null, to = range.to))
        advanceUntilIdle()

        coVerify(exactly = 1) { service.oldestTimestamp() }
    }

    @Test
    fun displaySettings_modeSwitchedAroundSmartMiddleToggle_andReconciledOnReturn() = runTest(dispatcher) {
        var currentMode = AddressPoisoningViewMode.STANDARD
        val smartMiddleFlow = MutableStateFlow(true)
        val realFactory = createRealTransactionViewItemFactory(
            modeProvider = { currentMode },
            smartMiddleFlow = smartMiddleFlow,
        )

        val viewModel = createViewModel(factory = realFactory)
        transactionItemsFlow.value = listOf(createPendingTransactionItem("tx-1"))
        advanceUntilIdle()

        currentMode = AddressPoisoningViewMode.COMPACT
        smartMiddleFlow.value = false
        advanceUntilIdle()

        currentMode = AddressPoisoningViewMode.STANDARD
        viewModel.refreshTransactionDisplaySettings()
        advanceUntilIdle()

        val afterToggleAndReturnToStandard = viewModel.uiState.transactions?.values?.flatten().orEmpty()
        assertEquals(
            listOf(AddressPoisoningViewMode.STANDARD),
            afterToggleAndReturnToStandard.map { it.addressPoisoningViewMode },
        )
        assertEquals(listOf(false), afterToggleAndReturnToStandard.map { it.smartMiddleEnabled })

        currentMode = AddressPoisoningViewMode.COMPACT
        viewModel.refreshTransactionDisplaySettings()
        advanceUntilIdle()

        transactionItemsFlow.value = listOf(
            createPendingTransactionItem("tx-1"),
            createPendingTransactionItem("tx-2"),
        )
        advanceUntilIdle()

        val afterCommitToCompact = viewModel.uiState.transactions?.values?.flatten().orEmpty()
        assertEquals(listOf("tx-1", "tx-2"), afterCommitToCompact.map { it.uid })
        assertEquals(
            listOf(AddressPoisoningViewMode.COMPACT, AddressPoisoningViewMode.COMPACT),
            afterCommitToCompact.map { it.addressPoisoningViewMode },
        )
        assertEquals(listOf(false, false), afterCommitToCompact.map { it.smartMiddleEnabled })
    }

    @Test
    fun bitcoinUnitFlow_unitChanges_listIsConvertedAgain() = runTest(dispatcher) {
        createViewModel()
        transactionItemsFlow.value = listOf(createPendingTransactionItem("tx-1"))
        advanceUntilIdle()
        clearMocks(transactionViewItemFactory, answers = false)

        bitcoinUnitFlow.value = BitcoinUnit.Sats
        advanceUntilIdle()

        coVerify(exactly = 1) { transactionViewItemFactory.convertToViewItemCached(any(), any(), any()) }
    }

    private fun createRealTransactionViewItemFactory(
        modeProvider: () -> AddressPoisoningViewMode,
        smartMiddleFlow: MutableStateFlow<Boolean>,
    ): TransactionViewItemFactory {
        mockkObject(DateHelper)
        mockkObject(Translator)
        every { DateHelper.getOnlyTime(any()) } returns "12:00"
        every { DateHelper.shortDate(any(), any(), any()) } returns "Apr 6"
        every { Translator.getString(any()) } returns "Sent"
        every { Translator.getString(any(), *anyVararg()) } answers {
            secondArg<Array<Any>>().firstOrNull()?.toString() ?: "To"
        }
        every { numberFormatter.formatCoinShort(any(), any(), any()) } returns "1 ETH"
        every { numberFormatter.formatFiatShort(any(), any(), any()) } returns "$10"
        every { contactsRepository.getContactsFiltered(any(), addressQuery = any()) } returns emptyList()
        every { balanceHiddenManager.isTransactionInfoHidden(any()) } returns false
        every { balanceHiddenManager.isTransactionInfoHiddenForWallet(any(), any()) } returns false

        val settingsStorage = mockk<TransactionSettingsStorage>(relaxed = true) {
            every { addressPoisoningViewMode } answers { modeProvider() }
            every { smartMiddleEnabled } answers { smartMiddleFlow.value }
            every { smartMiddleEnabledFlow } returns smartMiddleFlow
        }
        return TransactionViewItemFactory(
            addressMetadataManager = AddressMetadataManager(
                contactsRepository = contactsRepository,
                addressLabelManager = mockk(relaxed = true) { every { label(any(), any()) } returns null },
            ),
            balanceHiddenManager = balanceHiddenManager,
            swapProviderRecordResolver = SwapProviderRecordResolver(
                mockk(relaxed = true) {
                    every { getByOutgoingRecordUid(any()) } returns null
                    every { getByTokenIn(any(), any(), any()) } returns null
                },
                mockk<SwapTransactionMatcher>(relaxed = true) {
                    every { findMatchingSwap(any()) } returns null
                },
            ),
            coinAmountFormatter = testCoinAmountFormatter(numberFormatter),
            marketKit = mockk<MarketKitWrapper>(relaxed = true),
            localStorage = settingsStorage,
            poisonAddressManager = mockk<PoisonAddressManager>(relaxed = true) {
                coEvery { getPoisonStatus(any<TransactionRecord>()) } returns PoisonStatus.BLOCKCHAIN
            },
            unstoppableProviderTitles = AndroidUnstoppableProviderTitles(),
            speedUpAvailability = noSpeedUp(),
        )
    }

    // endregion

    // region Helpers

    private val range = TransactionPeriod(from = LocalDate.of(2026, 8, 1), to = LocalDate.of(2026, 8, 28))

    private fun TestScope.startSearch(viewModel: TransactionsViewModel) {
        advanceUntilIdle()
        viewModel.onSearchClick()
        viewModel.onSearchQueryChange("needle")
        advanceUntilIdle()
    }

    private fun CoroutineScope.createViewModel(
        factory: TransactionViewItemFactory = transactionViewItemFactory,
    ) = TransactionsViewModel(
        service = service,
        transactionViewItem2Factory = factory,
        balanceHiddenManager = balanceHiddenManager,
        transactionAdapterManager = transactionAdapterManager,
        walletManager = walletManager,
        transactionFilterService = transactionFilterService,
        transactionHiddenManager = transactionHiddenManager,
        premiumSettings = premiumSettings,
        amlStatusManager = amlStatusManager,
        adapterManager = adapterManager,
        swapProviderTransactionsStorage = swapProviderTransactionsStorage,
        contactsRepository = contactsRepository,
        numberFormatter = numberFormatter,
        dispatcherProvider = TestDispatcherProvider(dispatcher, this),
    )

    private fun emitAdaptersReady() {
        adapterVersion++
        val source = mockk<TransactionSource>(relaxed = true)
        val adapter = mockk<ITransactionsAdapter>(relaxed = true)
        adaptersReadyFlow.value = HashMap<TransactionSource, ITransactionsAdapter>().apply {
            put(source, adapter)
        }
    }

    private fun createTransactionItem(uid: String, accountId: String = ""): TransactionItem {
        val record = mockk<TransactionRecord>(relaxed = true) {
            every { this@mockk.uid } returns uid
            every { timestamp } returns System.currentTimeMillis() / 1000
            every { spam } returns false
            every { source.account.id } returns accountId
        }
        return TransactionItem(
            record = record,
            currencyValue = null,
            lastBlockInfo = null,
        )
    }

    // endregion
}

private fun createMockViewItem(
    uid: String,
    swapTransactionId: String? = null,
    isSwap: Boolean = swapTransactionId != null,
) = mockk<TransactionViewItem>(relaxed = true) {
    every { this@mockk.uid } returns uid
    every { formattedDate } returns "DATE"
    every { this@mockk.isSwap } returns isSwap
    every { changeNowTransactionId } returns swapTransactionId
}

private fun createPendingTransactionItem(uid: String): TransactionItem {
    val blockchain = Blockchain(BlockchainType.Ethereum, "Ethereum", null)
    val token = Token(
        coin = Coin("ethereum", "Ethereum", "ETH"),
        blockchain = blockchain,
        type = TokenType.Native,
        decimals = 18,
    )
    val source = TransactionSource(blockchain, mockk<Account>(relaxed = true), null)
    return TransactionItem(
        record = PendingTransactionRecord(
            uid = uid,
            transactionHash = "hash-$uid",
            timestamp = 1_700_000_000L,
            source = source,
            token = token,
            amount = BigDecimal("1"),
            toAddress = "0x7a3B9c41De0f5c0ffee29d8b3a6e17f4E7c2d9A0",
            fromAddress = "0x1111111111111111111111111111111111111111",
            expiresAt = Long.MAX_VALUE,
            memo = null,
        ),
        currencyValue = null,
        lastBlockInfo = null,
    )
}

private fun createWallet(accountId: String): Wallet {
    val account = Account(
        id = accountId,
        name = "Test $accountId",
        type = mockk(relaxed = true),
        origin = AccountOrigin.Created,
        level = 0,
    )
    val wallet = mockk<Wallet>(relaxed = true)
    every { wallet.account } returns account
    every { wallet.transactionSource } returns mockk(relaxed = true)
    return wallet
}
