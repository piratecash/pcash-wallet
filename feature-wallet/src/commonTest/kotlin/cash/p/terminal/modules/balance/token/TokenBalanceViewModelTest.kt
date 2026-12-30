package cash.p.terminal.modules.balance.token

import cash.p.terminal.core.INativeBalanceProvider
import cash.p.terminal.core.BalanceSettingsStorage
import cash.p.terminal.core.ISendMoneroAdapter
import cash.p.terminal.core.NetworkSettingsStorage
import cash.p.terminal.core.TransactionSettingsStorage
import cash.p.terminal.core.MoneroSpendReadiness
import cash.p.terminal.core.MoneroUnlockProgress
import cash.p.terminal.core.adapters.zcash.ZcashAdapter
import cash.p.terminal.core.adapters.zcash.convertZatoshiToZec
import cash.p.terminal.core.adapters.zcash.session.ZcashAddressSearch
import cash.p.terminal.core.adapters.zcash.session.ZcashAddressSearchState
import cash.p.terminal.core.adapters.zcash.session.ZcashSyncScheduler
import cash.p.terminal.core.managers.AmlStatusManager
import cash.p.terminal.core.managers.AddressLabelManager
import cash.p.terminal.core.managers.AddressMetadataManager
import cash.p.terminal.core.managers.BalanceHiddenManager
import cash.p.terminal.core.managers.EvmBlockchainManager
import cash.p.terminal.core.managers.HistoryRescanManager
import cash.p.terminal.core.managers.HistoryRescanState
import cash.p.terminal.core.managers.LocallyCreatedTransactionRepository
import cash.p.terminal.core.managers.NumberFormatter
import cash.p.terminal.core.managers.OfflineKey
import cash.p.terminal.core.managers.OfflineModeManager
import cash.p.terminal.core.managers.PendingTransactionRegistrar
import cash.p.terminal.core.managers.PoisonAddressManager
import cash.p.terminal.core.usecase.UpdateSwapProviderTransactionsStatusUseCase
import cash.p.terminal.modules.contacts.ContactsRepository
import cash.p.terminal.core.managers.PriceManager
import cash.p.terminal.core.managers.SaplingPauseWarning
import cash.p.terminal.core.managers.SaplingPauseWarningProvider
import cash.p.terminal.core.managers.StackingInfo
import cash.p.terminal.core.managers.StackingManager
import cash.p.terminal.modules.balance.token.TokenBalanceModule.HistoryRescanCardState
import cash.p.terminal.modules.balance.token.TokenBalanceModule.HistoryRescanRowState
import cash.p.terminal.modules.balance.token.addresspoisoning.AddressPoisoningViewMode
import cash.p.terminal.modules.displayoptions.DisplayDiffOptionType
import cash.p.terminal.modules.displayoptions.DisplayPricePeriod
import cash.p.terminal.modules.offline.OperationAvailability
import cash.p.terminal.modules.send.SendResult
import cash.p.terminal.core.managers.TransactionHiddenManager
import cash.p.terminal.core.storage.ExcludedFromTotalWalletStorage
import cash.p.terminal.core.storage.SwapProviderTransactionsStorage
import cash.p.terminal.entities.OfflineBlockchain
import cash.p.terminal.entities.PendingTransactionDraft
import cash.p.terminal.entities.transactionrecords.PendingTransactionRecord
import cash.p.terminal.entities.transactionrecords.TransactionRecord
import cash.p.terminal.modules.multiswap.providers.AndroidUnstoppableProviderTitles
import cash.p.terminal.modules.transactionInfo.noSpeedUp
import cash.p.terminal.modules.transactions.SwapProviderRecordResolver
import cash.p.terminal.modules.transactions.poison_status.PoisonStatus
import cash.p.terminal.modules.balance.BalanceViewItem
import cash.p.terminal.modules.balance.BalanceViewItemFactory
import cash.p.terminal.modules.balance.SyncingProgress
import cash.p.terminal.modules.balance.TotalBalance
import cash.p.terminal.modules.balance.TotalService
import cash.p.terminal.modules.transactions.Filter
import cash.p.terminal.modules.transactions.FilterTransactionType
import cash.p.terminal.modules.transactions.SearchScanState
import cash.p.terminal.modules.transactions.TransactionItem
import cash.p.terminal.modules.transactions.TransactionPeriod
import cash.p.terminal.modules.transactions.TransactionViewItem
import cash.p.terminal.modules.transactions.TransactionViewItemFactory
import cash.p.terminal.premium.domain.PremiumSettings
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.trezor_connect_failed
import cash.p.terminal.resources.typical_fee
import cash.p.terminal.resources.zcash_shield_post_quantum_fee_hint
import cash.p.terminal.resources.hardware_connect_device_to_sync
import cash.p.terminal.resources.trezor_not_initialized_description
import cash.p.terminal.manager.IConnectivityManager
import cash.p.terminal.wallet.StackingType
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IBalanceAdapter
import cash.p.terminal.wallet.IWalletManager
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.AdapterState
import cash.p.terminal.wallet.entities.BalanceData
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.favorites.MarketFavoritesManager
import cash.p.terminal.wallet.balance.BalanceItem
import cash.p.terminal.wallet.balance.BalanceWarning
import cash.p.terminal.wallet.balance.DeemedValue
import cash.p.terminal.wallet.managers.IBalanceHiddenManager
import cash.p.terminal.wallet.managers.TransactionDisplayLevel
import cash.p.terminal.wallet.managers.TransactionHiddenState
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.IReceiveAdapter
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.PirateContracts
import cash.p.terminal.wallet.WalletFactory
import cash.p.terminal.wallet.testCoinAmountFormatter
import cash.p.terminal.wallet.tokenQueryId
import cash.p.terminal.wallet.zcashMnemonicAccount
import cash.p.terminal.wallet.zcashTransparentWallet
import cash.p.zcash.Pool
import cash.p.zcash.PoolSet
import cash.p.zcash.PreparedTransaction
import cash.p.zcash.ZcashSdk
import cash.p.zcash.keyPools
import io.horizontalsystems.hdwalletkit.Curve
import io.horizontalsystems.hdwalletkit.HDExtendedKey
import io.horizontalsystems.hdwalletkit.HDExtendedKeyVersion
import io.horizontalsystems.hdwalletkit.HDKeychain
import com.piratecash.monero.signer.HardwareWalletErrorCode
import com.piratecash.monero.signer.HardwareWalletOperationException
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.Translator
import io.horizontalsystems.core.helpers.DateHelper
import org.jetbrains.compose.resources.StringResource
import io.mockk.clearMocks
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import java.io.IOException
import java.math.BigDecimal
import java.time.LocalDate
import java.util.Locale
import junit.framework.TestCase.assertEquals
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.time.Instant
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.koin.test.KoinTest
import org.koin.test.KoinTestRule
import cash.p.terminal.wallet.MnemonicScheme

/**
 * Unit tests for TokenBalanceViewModel focusing on the auto-hide transactions feature.
 *
 * These tests verify that when transactionHiddenFlow emits:
 * 1. The flow is collected (transactionsService.refreshList() is called)
 * 2. Cached transactions are re-processed (refreshTransactionsFromCache effect)
 * 3. The ViewModel properly delegates to TransactionHiddenManager
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TokenBalanceViewModelTest : KoinTest {

    private val dispatcher = UnconfinedTestDispatcher()

    // Mocks
    private val totalBalance = mockk<TotalBalance>(relaxed = true)
    private val balanceService = mockk<TokenBalanceService>(relaxed = true)
    private val balanceViewItemFactory = mockk<BalanceViewItemFactory>(relaxed = true)
    private val transactionsService = mockk<TokenTransactionsService>(relaxed = true)
    private val transactionViewItemFactory = mockk<TransactionViewItemFactory>(relaxed = true)
    private val balanceHiddenManager = mockk<IBalanceHiddenManager>()
    private val connectivityManager = mockk<IConnectivityManager>(relaxed = true)
    private val accountManager = mockk<IAccountManager>(relaxed = true)
    private val transactionHiddenManager = mockk<TransactionHiddenManager>()
    private val premiumSettings = mockk<PremiumSettings>()
    private val amlStatusManager = mockk<AmlStatusManager>()
    private val marketFavoritesManager = mockk<MarketFavoritesManager>(relaxed = true)
    private val stackingManager = mockk<StackingManager>(relaxed = true)
    private val priceManager = mockk<PriceManager>(relaxed = true)
    private val localStorage = mockk<WalletSettings>(relaxed = true)
    private val numberFormatter = mockk<io.horizontalsystems.core.IAppNumberFormatter>(relaxed = true)
    private val contactsRepository = mockk<ContactsRepository>(relaxed = true)
    private val adapterManager = mockk<IAdapterManager>(relaxed = true)
    private val locallyCreatedTransactionRepository = mockk<LocallyCreatedTransactionRepository>(relaxed = true)
    private val pendingRegistrar = mockk<PendingTransactionRegistrar>(relaxed = true)
    private val evmBlockchainManager = mockk<EvmBlockchainManager>(relaxed = true)
    private val addressSearchFlow = MutableStateFlow<ZcashAddressSearchState?>(null)
    private val syncScheduler = mockk<ZcashSyncScheduler>(relaxed = true)
    private val addressSearch = mockk<ZcashAddressSearch>(relaxed = true) {
        every { state(any()) } returns addressSearchFlow
    }
    private val addressLabelsChangedFlow = MutableSharedFlow<Unit>()
    private val addressLabelManager = mockk<AddressLabelManager>(relaxed = true) {
        every { labelsChangedFlow } returns addressLabelsChangedFlow
    }
    private val offlineStateFlow = MutableStateFlow<Map<OfflineKey, OfflineBlockchain>>(emptyMap())
    private val pausedNetworksFlow = MutableStateFlow<Set<OfflineKey>>(emptySet())
    private val offlineModeManager = mockk<OfflineModeManager>(relaxed = true) {
        every { stateFlow } returns offlineStateFlow
        every { effectiveFlow } returns pausedNetworksFlow
    }
    private val rescanStatesFlow = MutableStateFlow<Map<OfflineKey, HistoryRescanState>>(emptyMap())
    private val rescanReadyFlow = MutableStateFlow(true)
    private val historyRescanManager = mockk<HistoryRescanManager>(relaxed = true) {
        every { states } returns rescanStatesFlow
        every { readyFlow(any()) } returns rescanReadyFlow
    }
    private val excludedTokenQueryIdsFlow = MutableStateFlow<Set<String>>(emptySet())
    private val excludedFromTotalWalletStorage = mockk<ExcludedFromTotalWalletStorage>(relaxed = true) {
        every { observeTokenQueryIds(any()) } returns excludedTokenQueryIdsFlow
    }
    private val activeWalletsFlow = MutableStateFlow<List<Wallet>>(emptyList())
    private val walletManager = mockk<IWalletManager>(relaxed = true)

    // Controllable flows
    private lateinit var transactionHiddenFlow: MutableStateFlow<TransactionHiddenState>
    private lateinit var transactionItemsFlow: MutableStateFlow<List<TransactionItem>>
    private lateinit var balanceItemFlow: MutableStateFlow<BalanceItem?>
    private lateinit var walletBalanceHiddenFlow: MutableStateFlow<Boolean>
    private lateinit var anyTransactionVisibilityChangedFlow: MutableSharedFlow<Unit>
    private lateinit var amlStatusUpdates: MutableSharedFlow<AmlStatusManager.AmlStatusUpdate>
    private lateinit var amlEnabledStateFlow: MutableStateFlow<Boolean>
    private lateinit var syncingFlow: MutableStateFlow<Boolean>
    private lateinit var recordsLoadedFlow: MutableStateFlow<Boolean>
    private lateinit var recordsLoadFailedFlow: MutableStateFlow<Boolean>
    private lateinit var searchScanStateFlow: MutableStateFlow<SearchScanState>
    private lateinit var nativeBalanceUpdatedFlow: MutableSharedFlow<Unit>
    private lateinit var smartMiddleEnabledFlow: MutableStateFlow<Boolean>
    private val accountsFlow = MutableSharedFlow<List<Account>>(extraBufferCapacity = 1)
    private var nativeBalanceData = BalanceData(available = BigDecimal.ZERO)

    private lateinit var testWallet: Wallet

    private val saplingWarning = MutableStateFlow<SaplingPauseWarning?>(null)

    @get:Rule
    val koinRule = KoinTestRule.create {
        modules(
            module {
                single { mockk<UpdateSwapProviderTransactionsStatusUseCase>(relaxed = true) }
                single { adapterManager }
                single { locallyCreatedTransactionRepository }
                single<PendingTransactionRegistrar> { pendingRegistrar }
                single {
                    mockk<SwapProviderTransactionsStorage>(relaxed = true) {
                        every { observeByToken(any(), any(), any()) } returns flowOf(emptyList())
                    }
                }
                single { mockk<cash.p.terminal.wallet.MarketKitWrapper>(relaxed = true) }
                single {
                    mockk<PoisonAddressManager>(relaxed = true) {
                        every { poisonDbChangedFlow } returns MutableSharedFlow()
                    }
                }
                single { addressLabelManager }
                single { evmBlockchainManager }
                single<SaplingPauseWarningProvider> { mockk { every { warningFlow(any()) } returns saplingWarning } }
                single { addressSearch }
                single { syncScheduler }
            }
        )
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)

        transactionHiddenFlow = MutableStateFlow(createHiddenState(hidden = false))
        transactionItemsFlow = MutableStateFlow(emptyList())
        balanceItemFlow = MutableStateFlow(null)
        walletBalanceHiddenFlow = MutableStateFlow(false)
        anyTransactionVisibilityChangedFlow = MutableSharedFlow()
        amlStatusUpdates = MutableSharedFlow()
        amlEnabledStateFlow = MutableStateFlow(false)
        nativeBalanceUpdatedFlow = MutableSharedFlow()
        smartMiddleEnabledFlow = MutableStateFlow(true)
        nativeBalanceData = BalanceData(available = BigDecimal.ZERO)

        testWallet = createTestWallet()
        resetExclusionMocks()
        every { accountManager.accountsFlow } returns accountsFlow
        every { accountManager.account(any()) } returns null

        every { transactionHiddenManager.transactionHiddenFlow } returns transactionHiddenFlow
        every { transactionHiddenManager.showAllTransactions(any()) } returns Unit
        every { transactionsService.transactionItemsFlow } returns transactionItemsFlow
        syncingFlow = MutableStateFlow(true)
        recordsLoadedFlow = MutableStateFlow(false)
        recordsLoadFailedFlow = MutableStateFlow(false)
        every { transactionsService.syncingFlow } returns syncingFlow
        every { transactionsService.recordsLoadedFlow } returns recordsLoadedFlow
        every { transactionsService.recordsLoadFailedFlow } returns recordsLoadFailedFlow
        searchScanStateFlow = MutableStateFlow(SearchScanState.Idle)
        every { transactionsService.searchScanStateFlow } returns searchScanStateFlow
        every { transactionsService.setSearchQuery(any()) } returns Unit
        every { transactionsService.refreshList() } returns Unit
        every { transactionsService.historyExhaustedFlow } returns MutableStateFlow(false)
        coEvery { transactionsService.oldestTimestamp() } returns null
        every { balanceService.balanceItemFlow } returns balanceItemFlow
        every { balanceService.balanceItem } returns null
        every { balanceHiddenManager.walletBalanceHiddenFlow(any()) } returns walletBalanceHiddenFlow
        every { balanceHiddenManager.isWalletBalanceHidden(any()) } returns false
        every { balanceHiddenManager.anyTransactionVisibilityChangedFlow } returns anyTransactionVisibilityChangedFlow
        every { contactsRepository.contactsFlow } returns MutableStateFlow(emptyList())
        stubAmlAndDisplayDefaults()
        coEvery { transactionViewItemFactory.convertToViewItemCached(any(), any(), any()) } answers {
            createMockTransactionViewItem(firstArg<TransactionItem>().record.uid)
        }
        coEvery { adapterManager.awaitAdapterForWallet<IReceiveAdapter>(any(), any()) } returns null
        // The relaxed mock would return a bare Object, which fails the caller's unchecked cast.
        every { adapterManager.getAdapterForWallet<Any>(any()) } returns null
        every { evmBlockchainManager.getBlockchain(any<Token>()) } returns null
    }

    private fun stubAmlAndDisplayDefaults() {
        every { amlStatusManager.statusUpdates } returns amlStatusUpdates
        every { amlStatusManager.enabledStateFlow } returns amlEnabledStateFlow
        every { amlStatusManager.isEnabled } returns false
        every { amlStatusManager.applyStatus(any()) } answers { firstArg() }
        every { premiumSettings.getAmlCheckShowAlert() } returns false
        every { totalBalance.stateFlow } returns MutableStateFlow(TotalService.State.Hidden)
        every { stackingManager.infoFlow(any()) } returns MutableStateFlow<StackingInfo?>(null)
        every { stackingManager.unpaidFlow(any()) } returns MutableStateFlow<BigDecimal?>(BigDecimal.ZERO)
        every { stackingManager.infoFor(any()) } returns null
        every { stackingManager.unpaidFor(any()) } returns BigDecimal.ZERO
        every { priceManager.displayPricePeriodFlow } returns MutableStateFlow(DisplayPricePeriod.ONE_DAY)
        every { priceManager.displayDiffOptionTypeFlow } returns MutableStateFlow(DisplayDiffOptionType.BOTH)
        every { localStorage.displayDiffPricePeriod } returns DisplayPricePeriod.ONE_DAY
        every { localStorage.displayDiffOptionType } returns DisplayDiffOptionType.BOTH
        every { localStorage.isRoundingAmountMainPage } returns false
        every { localStorage.smartMiddleEnabled } answers { smartMiddleEnabledFlow.value }
        every { localStorage.smartMiddleEnabledFlow } returns smartMiddleEnabledFlow
    }

    private fun resetExclusionMocks() {
        excludedTokenQueryIdsFlow.value = emptySet()
        activeWalletsFlow.value = listOf(testWallet)
        every { walletManager.activeWallets } answers { activeWalletsFlow.value }
        every { walletManager.activeWalletsFlow } returns activeWalletsFlow
        coEvery { excludedFromTotalWalletStorage.setExcluded(any(), any(), any()) } returns true
    }

    @After
    fun tearDown() {
        stopKoin()
        Dispatchers.resetMain()
        unmockkAll()
    }

    // region Core Fix Tests

    @Test
    fun transactionHiddenFlowEmits_callsRefreshList() = runTest(dispatcher) {
        // Given: ViewModel initialized
        createViewModel()
        advanceUntilIdle()

        // Clear call counts from initialization
        clearMocks(transactionsService, answers = false)

        // When: transactionHiddenFlow emits new value
        transactionHiddenFlow.value = createHiddenState(hidden = true)
        advanceUntilIdle()

        // Then: refreshList() must be called (this is the core fix)
        verify(exactly = 1) { transactionsService.refreshList() }
    }

    @Test
    fun transactionHiddenFlowEmitsMultipleTimes_callsRefreshListEachTime() = runTest(dispatcher) {
        // Given: ViewModel initialized
        createViewModel()
        advanceUntilIdle()
        clearMocks(transactionsService, answers = false)

        // When: transactionHiddenFlow emits twice
        transactionHiddenFlow.value = createHiddenState(hidden = true)
        advanceUntilIdle()
        transactionHiddenFlow.value = createHiddenState(hidden = false)
        advanceUntilIdle()

        // Then: refreshList() must be called at least twice
        verify(exactly = 2) { transactionsService.refreshList() }
    }

    @Test
    fun labelsChangedFlow_emits_clearsTransactionViewItemCache() = runTest(dispatcher) {
        createViewModel()
        advanceUntilIdle()
        clearMocks(transactionViewItemFactory, answers = false)

        addressLabelsChangedFlow.emit(Unit)
        advanceUntilIdle()

        verify(exactly = 1) { transactionViewItemFactory.clearCache() }
    }

    @Test
    fun transactionHiddenFlowEmits_updatesTransactionsFromCache() = runTest(dispatcher) {
        // Given: cached transactions are loaded before hidden state changes
        transactionItemsFlow.value = listOf(
            createTransactionItem("tx-1"),
            createTransactionItem("tx-2")
        )
        transactionHiddenFlow.value = createHiddenState(hidden = false)

        val viewModel = createViewModel()
        advanceUntilIdle()

        assertEquals(2, viewModel.uiState.transactions?.values?.flatten()?.size)
        assertEquals(false, viewModel.uiState.hasHiddenTransactions)

        // When: transactionHiddenFlow emits (no new transaction items)
        transactionHiddenFlow.value = createHiddenState(
            hidden = true,
            level = TransactionDisplayLevel.LAST_1_TRANSACTION
        )
        advanceUntilIdle()

        // Then: cached transactions are re-processed using the new hidden state
        assertEquals(1, viewModel.uiState.transactions?.values?.flatten()?.size)
        assertEquals(true, viewModel.uiState.hasHiddenTransactions)
    }

    // endregion

    // region Sync Message Tests

    @Test
    fun updateTransactions_emptyItemsDuringSyncing_transactionsStaysNull() = runTest(dispatcher) {
        syncingFlow.value = true
        recordsLoadedFlow.value = false

        val viewModel = createViewModel()
        advanceUntilIdle()

        // Empty items arrive while syncing — guard should block
        transactionItemsFlow.value = emptyList()
        advanceUntilIdle()

        assertEquals(null, viewModel.uiState.transactions)
        assertEquals(true, viewModel.uiState.syncing)
    }

    @Test
    fun updateTransactions_syncFinishesNoTransactions_showsEmptyNotNull() = runTest(dispatcher) {
        syncingFlow.value = true
        recordsLoadedFlow.value = false

        val viewModel = createViewModel()
        advanceUntilIdle()

        // Records loaded, empty items emitted — guard blocks (still syncing)
        recordsLoadedFlow.value = true
        transactionItemsFlow.value = emptyList()
        advanceUntilIdle()

        assertEquals(null, viewModel.uiState.transactions)

        // Sync finishes — re-trigger should set transactions to empty map
        syncingFlow.value = false
        advanceUntilIdle()

        assertEquals(false, viewModel.uiState.syncing)
        assertEquals(emptyMap<String, List<TransactionViewItem>>(), viewModel.uiState.transactions)
    }

    @Test
    fun updateTransactions_syncFinishesWithTransactions_showsTransactions() = runTest(dispatcher) {
        syncingFlow.value = true
        recordsLoadedFlow.value = false

        val viewModel = createViewModel()
        advanceUntilIdle()

        // Non-empty items arrive — guard does not block
        recordsLoadedFlow.value = true
        transactionItemsFlow.value = listOf(createTransactionItem("tx-1"))
        advanceUntilIdle()

        assertEquals(1, viewModel.uiState.transactions?.values?.flatten()?.size)

        // Sync finishes — transactions remain
        syncingFlow.value = false
        advanceUntilIdle()

        assertEquals(false, viewModel.uiState.syncing)
        assertEquals(1, viewModel.uiState.transactions?.values?.flatten()?.size)
    }

    @Test
    fun recordsLoadFailedFlow_emitsTrue_stopsSyncingAndFlagsFailure() = runTest(dispatcher) {
        syncingFlow.value = false
        recordsLoadedFlow.value = false

        val viewModel = createViewModel()
        advanceUntilIdle()

        assertEquals(true, viewModel.uiState.syncing)

        recordsLoadFailedFlow.value = true
        advanceUntilIdle()

        assertEquals(false, viewModel.uiState.syncing)
        assertEquals(true, viewModel.uiState.transactionsLoadFailed)
    }

    @Test
    fun refresh_afterFailedLoad_reloadsTransactions() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()

        recordsLoadFailedFlow.value = true
        advanceUntilIdle()

        viewModel.refresh()
        advanceUntilIdle()

        verify(exactly = 1) { transactionsService.reload() }
    }

    @Test
    fun refresh_afterSuccessfulLoad_doesNotReloadTransactions() = runTest(dispatcher) {
        syncingFlow.value = false
        recordsLoadedFlow.value = true

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.refresh()
        advanceUntilIdle()

        verify(exactly = 0) { transactionsService.reload() }
    }

    @Test
    fun recordsLoaded_reopensAfterTransactionsKnown_keepsTransactionsVisible() = runTest(dispatcher) {
        syncingFlow.value = false
        recordsLoadedFlow.value = true

        val viewModel = createViewModel()
        advanceUntilIdle()

        transactionItemsFlow.value = listOf(createTransactionItem("tx-1"))
        advanceUntilIdle()

        assertEquals(1, viewModel.uiState.transactions?.values?.flatten()?.size)

        recordsLoadedFlow.value = false
        syncingFlow.value = true
        advanceUntilIdle()

        assertEquals(true, viewModel.uiState.syncing)
        assertEquals(1, viewModel.uiState.transactions?.values?.flatten()?.size)
    }

    // endregion

    // region Delegation Tests

    @Test
    fun showAllTransactions_delegatesToManager() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.showAllTransactions(true)
        verify(exactly = 1) { transactionHiddenManager.showAllTransactions(true) }

        viewModel.showAllTransactions(false)
        verify(exactly = 1) { transactionHiddenManager.showAllTransactions(false) }
    }

    @Test
    fun balanceItemFlowEmits_swapEnabledAndRegularAccount_showsSwap() = runTest(dispatcher) {
        testWallet = createTestWallet(account = createAccount())

        val balanceItem = createBalanceItem(wallet = testWallet)
        every { balanceService.balanceItem } returns balanceItem
        every { balanceViewItemFactory.viewItem(any(), any(), any(), any(), any(), any(), any()) } answers {
            createBalanceViewItem(swapVisible = args[5] as Boolean)
        }

        val viewModel = createViewModel()
        balanceItemFlow.value = balanceItem
        advanceUntilIdle()

        assertEquals(true, viewModel.uiState.balanceViewItem?.swapVisible)
    }

    @Test
    fun balanceItemFlowEmits_watchAccount_hidesSwap() = runTest(dispatcher) {
        testWallet = createTestWallet(account = createAccount(isWatchAccount = true))

        val balanceItem = createBalanceItem(wallet = testWallet)
        every { balanceService.balanceItem } returns balanceItem
        every { balanceViewItemFactory.viewItem(any(), any(), any(), any(), any(), any(), any()) } answers {
            createBalanceViewItem(swapVisible = args[5] as Boolean)
        }

        val viewModel = createViewModel()
        balanceItemFlow.value = balanceItem
        advanceUntilIdle()

        assertEquals(false, viewModel.uiState.balanceViewItem?.swapVisible)
    }

    @Test
    fun balanceItemFlowEmits_nonBackedUpAccount_showsSwapAndRequiresBackup() = runTest(dispatcher) {
        testWallet = createTestWallet(account = createAccount(hasAnyBackup = false))

        val balanceItem = createBalanceItem(wallet = testWallet)
        every { balanceService.balanceItem } returns balanceItem
        every { balanceViewItemFactory.viewItem(any(), any(), any(), any(), any(), any(), any()) } answers {
            createBalanceViewItem(swapVisible = args[5] as Boolean)
        }

        val viewModel = createViewModel()
        balanceItemFlow.value = balanceItem
        advanceUntilIdle()

        assertEquals(true, viewModel.uiState.balanceViewItem?.swapVisible)
        assertEquals(true, viewModel.uiState.backupRequired)
    }

    @Test
    fun balanceItemFlowEmits_nonBackedUpMoneroAccount_hidesSwapAndRequiresBackup() = runTest(dispatcher) {
        val moneroType = AccountType.MnemonicMonero(
            words = List(25) { "word$it" },
            password = "",
            height = 0,
            walletInnerName = "wallet"
        )
        testWallet = createTestWallet(account = createAccount(hasAnyBackup = false, type = moneroType))

        val balanceItem = createBalanceItem(wallet = testWallet)
        every { balanceService.balanceItem } returns balanceItem
        every { balanceViewItemFactory.viewItem(any(), any(), any(), any(), any(), any(), any()) } answers {
            createBalanceViewItem(swapVisible = args[5] as Boolean)
        }

        val viewModel = createViewModel()
        balanceItemFlow.value = balanceItem
        advanceUntilIdle()

        assertEquals(false, viewModel.uiState.balanceViewItem?.swapVisible)
        assertEquals(true, viewModel.uiState.backupRequired)
    }

    @Test
    fun balanceItemFlowEmits_backedUpAccount_backupNotRequired() = runTest(dispatcher) {
        testWallet = createTestWallet(account = createAccount(hasAnyBackup = true))

        val balanceItem = createBalanceItem(wallet = testWallet)
        every { balanceService.balanceItem } returns balanceItem
        every { balanceViewItemFactory.viewItem(any(), any(), any(), any(), any(), any(), any()) } answers {
            createBalanceViewItem(swapVisible = args[5] as Boolean)
        }

        val viewModel = createViewModel()
        balanceItemFlow.value = balanceItem
        advanceUntilIdle()

        assertEquals(false, viewModel.uiState.backupRequired)
    }

    @Test
    fun accountsFlowEmits_accountBackedUpWhileScreenOpen_requiresBackupClearsAndSwapShown() = runTest(dispatcher) {
        val unbackedAccount = createAccount(hasAnyBackup = false)
        val backedUpAccount = createAccount(hasAnyBackup = true)
        testWallet = createTestWallet(account = unbackedAccount)
        every { accountManager.account(any()) } returns unbackedAccount

        val balanceItem = createBalanceItem(wallet = testWallet)
        every { balanceService.balanceItem } returns balanceItem
        every { balanceViewItemFactory.viewItem(any(), any(), any(), any(), any(), any(), any()) } answers {
            createBalanceViewItem(swapVisible = args[5] as Boolean)
        }

        val viewModel = createViewModel()
        balanceItemFlow.value = balanceItem
        advanceUntilIdle()
        assertEquals(true, viewModel.uiState.backupRequired)

        every { accountManager.account(any()) } returns backedUpAccount
        accountsFlow.tryEmit(listOf(backedUpAccount))
        advanceUntilIdle()

        assertEquals(false, viewModel.uiState.backupRequired)
        assertEquals(true, viewModel.uiState.balanceViewItem?.swapVisible)
    }

    @Test
    fun balanceItemFlowEmits_backupNotRequiredAccount_showsSwap() = runTest(dispatcher) {
        testWallet = createTestWallet(
            account = createAccount(
                supportsBackup = false,
                hasAnyBackup = false
            )
        )

        val balanceItem = createBalanceItem(wallet = testWallet)
        every { balanceService.balanceItem } returns balanceItem
        every { balanceViewItemFactory.viewItem(any(), any(), any(), any(), any(), any(), any()) } answers {
            createBalanceViewItem(swapVisible = args[5] as Boolean)
        }

        val viewModel = createViewModel()
        balanceItemFlow.value = balanceItem
        advanceUntilIdle()

        assertEquals(true, viewModel.uiState.balanceViewItem?.swapVisible)
    }

    @Test
    fun offlineStateFlowEmits_offlineEnabled_recomputesBalanceViewItem() = runTest(dispatcher) {
        val balanceItem = createBalanceItem(wallet = testWallet)
        every { balanceService.balanceItem } returns balanceItem
        var offline = false
        every { balanceViewItemFactory.viewItem(any(), any(), any(), any(), any(), any(), any()) } answers {
            createBalanceViewItem(failedIconVisible = !offline)
        }

        val viewModel = createViewModel()
        balanceItemFlow.value = balanceItem
        advanceUntilIdle()
        assertEquals(true, viewModel.uiState.balanceViewItem?.failedIconVisible)

        offline = true
        offlineStateFlow.value = mapOf(offlineKey() to offlineBlockchain(enabledAt = OFFLINE_SINCE))
        advanceUntilIdle()

        assertEquals(false, viewModel.uiState.balanceViewItem?.failedIconVisible)
        assertEquals(OFFLINE_SINCE, viewModel.uiState.offlineSince)
    }

    @Test
    fun offlineStateFlowEmits_noBalanceItem_publishesOfflineSince() = runTest(dispatcher) {
        every { balanceService.balanceItem } returns null

        val viewModel = createViewModel()
        offlineStateFlow.value = mapOf(offlineKey() to offlineBlockchain(enabledAt = OFFLINE_SINCE))
        advanceUntilIdle()

        assertEquals(OFFLINE_SINCE, viewModel.uiState.offlineSince)
    }

    @Test
    fun isShowShieldFunds_transparentZcashPendingOnly_hidesShieldFunds() = runTest(dispatcher) {
        testWallet = zcashTransparentWallet()
        val balanceItem = createBalanceItem(
            wallet = testWallet,
            balanceData = BalanceData(
                available = BigDecimal.ZERO,
                pending = ZcashAdapter.MINERS_FEE + BigDecimal.ONE
            )
        )
        balanceItemFlow.value = balanceItem
        every { balanceService.balanceItem } answers { balanceItemFlow.value }
        every {
            balanceViewItemFactory.viewItem(
                any(), any(), any(), any(), any(), any(), any()
            )
        } returns createBalanceViewItem()

        val viewModel = createViewModel()
        advanceUntilIdle()

        assertEquals(false, viewModel.uiState.isShowShieldFunds)
    }

    @Test
    fun isShowShieldFunds_transparentZcashAvailableAboveFee_showsShieldFunds() = runTest(dispatcher) {
        testWallet = zcashTransparentWallet()
        val balanceItem = createBalanceItem(
            wallet = testWallet,
            balanceData = BalanceData(
                available = ZcashAdapter.MINERS_FEE + BigDecimal.ONE,
                pending = BigDecimal.ZERO
            )
        )
        balanceItemFlow.value = balanceItem
        every { balanceService.balanceItem } answers { balanceItemFlow.value }
        every {
            balanceViewItemFactory.viewItem(
                any(), any(), any(), any(), any(), any(), any()
            )
        } returns createBalanceViewItem()

        val viewModel = createViewModel()
        advanceUntilIdle()

        assertEquals(true, viewModel.uiState.isShowShieldFunds)
    }

    @Test
    fun isShowShieldFunds_mnemonicAccount_showsShieldFunds() = runTest(dispatcher) {
        assertShieldFundsOffer(
            AccountType.Mnemonic(List(12) { "word$it" }, "", MnemonicScheme.Standard),
            expected = true,
        )
    }

    @Test
    fun isShowShieldFunds_transparentPrivateKeyAccount_hidesShieldFunds() = runTest(dispatcher) {
        assertShieldFundsOffer(AccountType.HdExtendedKey(ACCOUNT_XPRV), expected = false)
    }

    @Test
    fun isShowShieldFunds_transparentPublicKeyAccount_hidesShieldFunds() = runTest(dispatcher) {
        assertShieldFundsOffer(AccountType.HdExtendedKey(ACCOUNT_XPUB), expected = false)
    }

    @Test
    fun isShowShieldFunds_unifiedViewingKeyAccount_hidesShieldFunds() = runTest(dispatcher) {
        mockkStatic(ZCASH_SDK_EXTENSIONS)
        every { ZcashSdk.keyPools(any(), any()) } returns PoolSet.of(Pool.TRANSPARENT, Pool.ORCHARD)

        assertShieldFundsOffer(AccountType.ZCashUfvKey(UFVK), expected = false)
    }

    @Test
    fun isShowShieldFunds_postQuantumWalletWithShieldableCoins_showsShieldFundsWithPerCoinFee() = runTest(dispatcher) {
        val viewModel = postQuantumShieldViewModel(shieldable = true)

        assertEquals(true, viewModel.uiState.isShowShieldFunds)
        assertEquals(Res.string.zcash_shield_post_quantum_fee_hint, testWallet.shieldFeeHint)
    }

    @Test
    fun isShowShieldFunds_postQuantumWalletNothingToShield_hidesShieldFunds() = runTest(dispatcher) {
        val viewModel = postQuantumShieldViewModel(shieldable = false)

        assertEquals(false, viewModel.uiState.isShowShieldFunds)
    }

    @Test
    fun isShowShieldFunds_postQuantumFlagResolvedWithoutBalanceChange_showsShieldFunds() = runTest(dispatcher) {
        val viewModel = postQuantumShieldViewModel(shieldable = false)

        postQuantumShieldableFlow.value = true
        advanceUntilIdle()

        assertEquals(true, viewModel.uiState.isShowShieldFunds)
    }

    @Test
    fun uiState_saplingPauseWarning_shownOnTheShieldedPageOnly() = runTest(dispatcher) {
        saplingWarning.value = SaplingPauseWarning("account", Instant.parse("2027-01-12T00:00:00Z"), keyOnly = false)

        for (spec in TokenType.AddressSpecType.entries) {
            testWallet = createTestWallet(
                blockchainType = BlockchainType.Zcash,
                blockchainName = "Zcash",
                tokenType = TokenType.AddressSpecTyped(spec),
            )
            val viewModel = createViewModel()
            advanceUntilIdle()

            val expected = saplingWarning.value.takeIf { spec == TokenType.AddressSpecType.Shielded }
            assertEquals(spec.name, expected, viewModel.uiState.saplingPauseWarning)
        }
    }

    private val postQuantumShieldableFlow = MutableStateFlow(false)

    // Post-quantum coins count as available, so only the adapter knows whether a Shield moves anything.
    private fun TestScope.postQuantumShieldViewModel(shieldable: Boolean): TokenBalanceViewModel {
        testWallet = createTestWallet(
            coin = Coin(uid = "zcash", name = "Zcash", code = "ZEC"),
            blockchainType = BlockchainType.Zcash,
            blockchainName = "Zcash",
            tokenType = TokenType.AddressSpecTyped(TokenType.AddressSpecType.PostQuantum),
            account = zcashMnemonicAccount(),
        )
        postQuantumShieldableFlow.value = shieldable
        every { adapterManager.getAdapterForWallet<ZcashAdapter>(testWallet) } returns mockk(relaxed = true) {
            every { postQuantumShieldable } answers { postQuantumShieldableFlow.value }
            every { postQuantumShieldableFlow } returns this@TokenBalanceViewModelTest.postQuantumShieldableFlow
            every { ironwoodMigrationRequiredBalance } returns null
        }
        balanceItemFlow.value = createBalanceItem(
            wallet = testWallet,
            balanceData = BalanceData(available = BigDecimal.ONE, pending = BigDecimal.ZERO)
        )
        every { balanceService.balanceItem } answers { balanceItemFlow.value }
        every {
            balanceViewItemFactory.viewItem(
                any(), any(), any(), any(), any(), any(), any()
            )
        } returns createBalanceViewItem()

        val viewModel = createViewModel()
        advanceUntilIdle()
        return viewModel
    }

    /** A transparent ZEC wallet with enough to shield — only the account type varies. */
    private fun TestScope.assertShieldFundsOffer(accountType: AccountType, expected: Boolean) {
        testWallet = zcashTransparentWallet(
            Account(
                id = "zcash-account",
                name = "Zcash Account",
                type = accountType,
                origin = AccountOrigin.Restored,
                level = 0,
                isBackedUp = true,
            )
        )
        balanceItemFlow.value = createBalanceItem(
            wallet = testWallet,
            balanceData = BalanceData(
                available = ZcashAdapter.MINERS_FEE + BigDecimal.ONE,
                pending = BigDecimal.ZERO
            )
        )
        every { balanceService.balanceItem } answers { balanceItemFlow.value }
        every {
            balanceViewItemFactory.viewItem(
                any(), any(), any(), any(), any(), any(), any()
            )
        } returns createBalanceViewItem()

        val viewModel = createViewModel()
        advanceUntilIdle()

        assertEquals(expected, viewModel.uiState.isShowShieldFunds)
        assertEquals(Res.string.typical_fee, testWallet.shieldFeeHint)
    }

    // endregion

    // region Secondary Value Tests

    @Test
    fun secondaryValue_globalBalanceHiddenPerWalletRevealed_showsFiatValue() = runTest(dispatcher) {
        val expectedFiat = "$142.35"

        // Global balance hidden → TotalService emits State.Hidden
        val totalStateFlow = MutableStateFlow<TotalService.State>(TotalService.State.Hidden)
        every { totalBalance.stateFlow } returns totalStateFlow

        // balanceViewItemFactory returns a view item with real fiat value (visible)
        val balanceViewItem = createBalanceViewItem(
            secondaryValue = DeemedValue(value = expectedFiat, dimmed = false, visible = true)
        )
        every {
            balanceViewItemFactory.viewItem(
                any(), any(), any(), any(), any(), any(), any()
            )
        } returns balanceViewItem
        every { balanceHiddenManager.isWalletBalanceHidden(any()) } returns false

        val testBalanceItem = createBalanceItem()
        every { balanceService.balanceItem } returns testBalanceItem

        // Create ViewModel, then emit balance data
        val viewModel = createViewModel()
        balanceItemFlow.value = testBalanceItem
        advanceUntilIdle()

        // Simulate per-wallet reveal (tap on token screen)
        walletBalanceHiddenFlow.value = false
        advanceUntilIdle()

        // Secondary value must show fiat, not be empty
        assertEquals(expectedFiat, viewModel.secondaryValue.value)
        assertEquals(true, viewModel.secondaryValue.visible)
    }

    // endregion

    // region Staking Status Tests

    @Test
    fun stakingStatus_balanceAboveThreshold_showsActive() = runTest(dispatcher) {
        val pirateWallet = createPirateCashWallet()
        testWallet = pirateWallet

        val balanceItem = createBalanceItem(balance = BigDecimal("150"), wallet = pirateWallet)
        every { balanceService.balanceItem } returns balanceItem
        every {
            balanceViewItemFactory.viewItem(
                any(), any(), any(), any(), any(), any(), any()
            )
        } returns createBalanceViewItem()

        val viewModel = createViewModel()
        advanceUntilIdle()

        balanceItemFlow.value = balanceItem
        advanceUntilIdle()

        assertEquals(TokenBalanceModule.StakingStatus.ACTIVE, viewModel.uiState.stakingStatus)
    }

    @Test
    fun stakingStatus_balanceBelowThreshold_showsInactive() = runTest(dispatcher) {
        val pirateWallet = createPirateCashWallet()
        testWallet = pirateWallet

        val balanceItem = createBalanceItem(balance = BigDecimal("1"), wallet = pirateWallet)
        every { balanceService.balanceItem } returns balanceItem
        every {
            balanceViewItemFactory.viewItem(
                any(), any(), any(), any(), any(), any(), any()
            )
        } returns createBalanceViewItem()

        val viewModel = createViewModel()
        balanceItemFlow.value = balanceItem
        advanceUntilIdle()

        assertEquals(TokenBalanceModule.StakingStatus.INACTIVE, viewModel.uiState.stakingStatus)
    }

    @Test
    fun stakingStatus_balanceBelowThresholdWithUnpaidRewards_showsInactive() = runTest(dispatcher) {
        val pirateWallet = createPirateCashWallet()
        testWallet = pirateWallet

        // Simulate unpaid rewards from StackingManager
        val infoFlow = MutableStateFlow<StackingInfo?>(StackingInfo(unpaid = BigDecimal("0.7897")))
        every { stackingManager.infoFlow(any()) } returns infoFlow

        val balanceItem = createBalanceItem(balance = BigDecimal("1"), wallet = pirateWallet)
        every { balanceService.balanceItem } returns balanceItem
        every {
            balanceViewItemFactory.viewItem(
                any(), any(), any(), any(), any(), any(), any()
            )
        } returns createBalanceViewItem()

        val viewModel = createViewModel()
        balanceItemFlow.value = balanceItem
        advanceUntilIdle()

        // Must show INACTIVE even when unpaid rewards exist
        assertEquals(TokenBalanceModule.StakingStatus.INACTIVE, viewModel.uiState.stakingStatus)
    }

    @Test
    fun stakingStatus_balanceExactlyAtThreshold_showsActive() = runTest(dispatcher) {
        val pirateWallet = createPirateCashWallet()
        testWallet = pirateWallet

        val balanceItem = createBalanceItem(balance = BigDecimal("100"), wallet = pirateWallet)
        every { balanceService.balanceItem } returns balanceItem
        every {
            balanceViewItemFactory.viewItem(
                any(), any(), any(), any(), any(), any(), any()
            )
        } returns createBalanceViewItem()

        val viewModel = createViewModel()
        balanceItemFlow.value = balanceItem
        advanceUntilIdle()

        assertEquals(TokenBalanceModule.StakingStatus.ACTIVE, viewModel.uiState.stakingStatus)
    }

    @Test
    fun stakingStatus_wdashBalanceAtItsOwnThreshold_showsActiveWithWdashType() = runTest(dispatcher) {
        val wdashWallet = createWDashWallet()
        testWallet = wdashWallet

        val balanceItem = createBalanceItem(balance = BigDecimal.ONE, wallet = wdashWallet)
        every { balanceService.balanceItem } returns balanceItem
        every {
            balanceViewItemFactory.viewItem(
                any(), any(), any(), any(), any(), any(), any()
            )
        } returns createBalanceViewItem()

        val viewModel = createViewModel()
        balanceItemFlow.value = balanceItem
        advanceUntilIdle()

        assertEquals(TokenBalanceModule.StakingStatus.ACTIVE, viewModel.uiState.stakingStatus)
        assertEquals(StackingType.WDASH, viewModel.uiState.stackingType)
    }

    @Test
    fun stakingStatus_wdashBalanceBelowThreshold_showsInactive() = runTest(dispatcher) {
        val wdashWallet = createWDashWallet()
        testWallet = wdashWallet

        val balanceItem = createBalanceItem(balance = BigDecimal("0.5"), wallet = wdashWallet)
        every { balanceService.balanceItem } returns balanceItem
        every {
            balanceViewItemFactory.viewItem(
                any(), any(), any(), any(), any(), any(), any()
            )
        } returns createBalanceViewItem()

        val viewModel = createViewModel()
        balanceItemFlow.value = balanceItem
        advanceUntilIdle()

        assertEquals(TokenBalanceModule.StakingStatus.INACTIVE, viewModel.uiState.stakingStatus)
    }

    // endregion

    // region Network Fee Warning Tests

    @Test
    fun networkFeeWarning_nativeToken_noWarning() = runTest(dispatcher) {
        val balanceItem = createBalanceItem()
        every { balanceService.balanceItem } returns balanceItem
        every {
            balanceViewItemFactory.viewItem(
                any(), any(), any(), any(), any(), any(), any()
            )
        } returns createBalanceViewItem()

        val viewModel = createViewModel()
        balanceItemFlow.value = balanceItem
        advanceUntilIdle()

        assertEquals(null, viewModel.uiState.networkFeeWarning)
    }

    @Test
    fun networkFeeWarning_nonNativeTokenZeroBalance_showsWarning() = runTest(dispatcher) {
        val bep20Wallet = createBep20Wallet()
        testWallet = bep20Wallet
        setupFeeWarningMocks()

        val viewModel = createViewModel()
        val balanceItem = createBalanceItem(wallet = bep20Wallet)
        every { balanceService.balanceItem } returns balanceItem
        balanceItemFlow.value = balanceItem
        advanceUntilIdle()

        assertEquals(true, viewModel.uiState.networkFeeWarning != null)
    }

    @Test
    fun networkFeeWarning_tronControlledByOthers_hidesBanner() = runTest(dispatcher) {
        assertFeeBannerShown(BalanceWarning.TronControlledByOthersWarning, expected = false)
    }

    @Test
    fun networkFeeWarning_tronInactiveAccount_keepsBanner() = runTest(dispatcher) {
        assertFeeBannerShown(BalanceWarning.TronInactiveAccountWarning, expected = true)
    }

    @Test
    fun networkFeeWarning_watchAccount_hidesBanner() = runTest(dispatcher) {
        assertFeeBannerShown(warning = null, expected = false, watchAccount = true)
    }

    private fun TestScope.assertFeeBannerShown(
        warning: BalanceWarning?,
        expected: Boolean,
        watchAccount: Boolean = false
    ) {
        val bep20Wallet = createBep20Wallet()
        every { bep20Wallet.account.isWatchAccount } returns watchAccount
        testWallet = bep20Wallet
        setupFeeWarningMocks()

        val viewModel = createViewModel()
        val balanceItem = createBalanceItem(wallet = bep20Wallet).copy(warning = warning)
        every { balanceService.balanceItem } returns balanceItem
        balanceItemFlow.value = balanceItem
        advanceUntilIdle()

        assertEquals(expected, viewModel.uiState.networkFeeWarning != null)
    }

    @Test
    fun networkFeeWarning_balanceSyncing_doesNotShowWarning() = runTest(dispatcher) {
        val bep20Wallet = createBep20Wallet()
        testWallet = bep20Wallet
        setupFeeWarningMocks()

        val balanceItem = createBalanceItem(
            wallet = bep20Wallet,
            state = AdapterState.Syncing()
        )
        every { balanceService.balanceItem } returns balanceItem

        val viewModel = createViewModel()
        balanceItemFlow.value = balanceItem
        advanceUntilIdle()

        assertEquals(null, viewModel.uiState.networkFeeWarning)
    }

    @Test
    fun networkFeeWarning_balanceBecomesSyncedWithZeroNativeBalance_showsWarning() = runTest(dispatcher) {
        val bep20Wallet = createBep20Wallet()
        testWallet = bep20Wallet
        setupFeeWarningMocks()

        var balanceItem = createBalanceItem(
            wallet = bep20Wallet,
            state = AdapterState.Syncing()
        )
        every { balanceService.balanceItem } answers { balanceItem }

        val viewModel = createViewModel()
        balanceItemFlow.value = balanceItem
        advanceUntilIdle()

        assertEquals(null, viewModel.uiState.networkFeeWarning)

        balanceItem = balanceItem.copy(state = AdapterState.Synced)
        balanceItemFlow.value = balanceItem
        advanceUntilIdle()

        assertEquals(true, viewModel.uiState.networkFeeWarning != null)
    }

    @Test
    fun networkFeeWarning_resyncAfterFirstSynced_keepsWarningVisible() = runTest(dispatcher) {
        val bep20Wallet = createBep20Wallet()
        testWallet = bep20Wallet
        setupFeeWarningMocks()

        var balanceItem = createBalanceItem(
            wallet = bep20Wallet,
            state = AdapterState.Synced
        )
        every { balanceService.balanceItem } answers { balanceItem }

        val viewModel = createViewModel()
        balanceItemFlow.value = balanceItem
        advanceUntilIdle()

        assertEquals(true, viewModel.uiState.networkFeeWarning != null)

        balanceItem = balanceItem.copy(state = AdapterState.Syncing())
        balanceItemFlow.value = balanceItem
        advanceUntilIdle()

        assertEquals(true, viewModel.uiState.networkFeeWarning != null)
    }

    @Test
    fun networkFeeWarning_sufficientNativeBalance_noWarning() = runTest(dispatcher) {
        val bep20Wallet = createBep20Wallet()
        testWallet = bep20Wallet
        setupFeeWarningMocks()
        setupNativeBalanceMocks(nativeBalance = BigDecimal("0.1"))

        val balanceItem = createBalanceItem(wallet = bep20Wallet)
        every { balanceService.balanceItem } returns balanceItem
        every {
            balanceViewItemFactory.viewItem(
                any(), any(), any(), any(), any(), any(), any()
            )
        } returns createBalanceViewItem()

        val viewModel = createViewModel()
        balanceItemFlow.value = balanceItem
        advanceUntilIdle()

        assertEquals(null, viewModel.uiState.networkFeeWarning)
    }

    @Test
    fun networkFeeWarning_nativeBalanceBecomesSufficient_clearsWarning() = runTest(dispatcher) {
        val bep20Wallet = createBep20Wallet()
        testWallet = bep20Wallet
        setupFeeWarningMocks()
        setupNativeBalanceMocks(nativeBalance = BigDecimal.ZERO)

        val balanceItem = createBalanceItem(wallet = bep20Wallet)
        every { balanceService.balanceItem } returns balanceItem

        val viewModel = createViewModel()
        balanceItemFlow.value = balanceItem
        advanceUntilIdle()

        assertEquals(true, viewModel.uiState.networkFeeWarning != null)

        updateNativeBalance(BigDecimal("0.1"))
        advanceUntilIdle()

        assertEquals(null, viewModel.uiState.networkFeeWarning)
    }

    @Test
    fun networkFeeWarning_exactlyAtThreshold_noWarning() = runTest(dispatcher) {
        val tronWallet = createTrc20Wallet()
        testWallet = tronWallet
        setupNativeBalanceMocks(
            nativeBalance = BigDecimal("50"),
            nativeCoinCode = "TRX",
            blockchainType = BlockchainType.Tron,
            blockchainName = "TRON"
        )
        every {
            balanceViewItemFactory.viewItem(
                any(), any(), any(), any(), any(), any(), any()
            )
        } returns createBalanceViewItem()

        val viewModel = createViewModel()
        val balanceItem = createBalanceItem(wallet = tronWallet)
        every { balanceService.balanceItem } returns balanceItem
        balanceItemFlow.value = balanceItem
        advanceUntilIdle()

        assertEquals(null, viewModel.uiState.networkFeeWarning)
    }

    @Test
    fun networkFeeWarning_justBelowThreshold_showsWarning() = runTest(dispatcher) {
        val tronWallet = createTrc20Wallet()
        testWallet = tronWallet
        setupNativeBalanceMocks(
            nativeBalance = BigDecimal("49.99"),
            nativeCoinCode = "TRX",
            blockchainType = BlockchainType.Tron,
            blockchainName = "TRON"
        )
        every {
            balanceViewItemFactory.viewItem(
                any(), any(), any(), any(), any(), any(), any()
            )
        } returns createBalanceViewItem()

        val viewModel = createViewModel()
        val balanceItem = createBalanceItem(wallet = tronWallet)
        every { balanceService.balanceItem } returns balanceItem
        balanceItemFlow.value = balanceItem
        advanceUntilIdle()

        assertEquals(true, viewModel.uiState.networkFeeWarning != null)
    }

    @Test
    fun networkFeeWarning_noNativeWalletAdded_showsWarning() = runTest(dispatcher) {
        val bep20Wallet = createBep20Wallet()
        testWallet = bep20Wallet
        setupFeeWarningMocks()

        // getBalanceAdapterForWallet returns adapter that does NOT implement INativeBalanceProvider
        val mockAdapterManager = getKoin().get<cash.p.terminal.wallet.IAdapterManager>()
        every { mockAdapterManager.getBalanceAdapterForWallet(any()) } returns mockk(relaxed = true)

        val balanceItem = createBalanceItem(wallet = bep20Wallet)
        every { balanceService.balanceItem } returns balanceItem

        val viewModel = createViewModel()
        balanceItemFlow.value = balanceItem
        advanceUntilIdle()

        assertEquals(true, viewModel.uiState.networkFeeWarning != null)
    }

    @Test
    fun networkFeeWarning_dismissed_noWarning() = runTest(dispatcher) {
        val bep20Wallet = createBep20Wallet()
        testWallet = bep20Wallet
        setupFeeWarningMocks()
        every { localStorage.isNetworkFeeWarningDismissed(any()) } returns true

        val balanceItem = createBalanceItem(wallet = bep20Wallet)
        every { balanceService.balanceItem } returns balanceItem

        val viewModel = createViewModel()
        balanceItemFlow.value = balanceItem
        advanceUntilIdle()

        assertEquals(null, viewModel.uiState.networkFeeWarning)
    }

    @Test
    fun dismissNetworkFeeWarning_persistsAndClearsWarning() = runTest(dispatcher) {
        val bep20Wallet = createBep20Wallet()
        testWallet = bep20Wallet
        setupFeeWarningMocks()

        val balanceItem = createBalanceItem(wallet = bep20Wallet)
        every { balanceService.balanceItem } returns balanceItem

        val viewModel = createViewModel()
        balanceItemFlow.value = balanceItem
        advanceUntilIdle()

        assertEquals(true, viewModel.uiState.networkFeeWarning != null)

        viewModel.dismissNetworkFeeWarning()
        advanceUntilIdle()

        assertEquals(null, viewModel.uiState.networkFeeWarning)
        verify { localStorage.dismissNetworkFeeWarning(BlockchainType.BinanceSmartChain.uid) }
    }

    @Test
    fun networkFeeWarning_ethL2Token_bodyHasOtherNetworkHint() = runTest(dispatcher) {
        val warning = feeWarningFor(
            BlockchainType.ArbitrumOne,
            "Arbitrum",
            nativeCoinUid = "ethereum",
            nativeCoinCode = "ETH"
        )

        assertEquals("token_balance_need_native_coin_title[ETH|USDC|Arbitrum]", warning?.title)
        assertEquals(
            "token_balance_need_native_coin_body[ETH|Arbitrum|" +
                "token_balance_need_native_coin_other_network_hint[ETH|Ethereum]|0]",
            warning?.body
        )
    }

    @Test
    fun networkFeeWarning_nonEthNetworkToken_bodyHasNoOtherNetworkHint() = runTest(dispatcher) {
        val warning = feeWarningFor(
            BlockchainType.BinanceSmartChain,
            "BNB Smart Chain",
            nativeCoinUid = "binancecoin",
            nativeCoinCode = "BNB"
        )

        assertEquals("token_balance_need_native_coin_body[BNB|BNB Smart Chain||0]", warning?.body)
    }

    @Test
    fun networkFeeWarning_ethereumToken_bodyHasNoOtherNetworkHint() = runTest(dispatcher) {
        val warning = feeWarningFor(
            BlockchainType.Ethereum,
            "Ethereum",
            nativeCoinUid = "ethereum",
            nativeCoinCode = "ETH"
        )

        assertEquals("token_balance_need_native_coin_body[ETH|Ethereum||0]", warning?.body)
    }

    private fun TestScope.feeWarningFor(
        blockchainType: BlockchainType,
        blockchainName: String,
        nativeCoinUid: String,
        nativeCoinCode: String
    ): TokenBalanceModule.NetworkFeeWarningBannerData? {
        val usdcWallet = createUsdcWallet(Blockchain(blockchainType, blockchainName, null))
        testWallet = usdcWallet
        setupNativeBalanceMocks(
            nativeBalance = BigDecimal.ZERO,
            nativeCoinCode = nativeCoinCode,
            blockchainType = blockchainType,
            blockchainName = blockchainName,
            nativeCoinUid = nativeCoinUid
        )
        every {
            balanceViewItemFactory.viewItem(
                any(), any(), any(), any(), any(), any(), any()
            )
        } returns createBalanceViewItem()
        mockkObject(Translator)
        every { Translator.getString(any(), *anyVararg()) } answers {
            "${firstArg<StringResource>().key}[" + (args[1] as Array<*>).joinToString("|") + "]"
        }

        val viewModel = createViewModel()
        val balanceItem = createBalanceItem(wallet = usdcWallet)
        every { balanceService.balanceItem } returns balanceItem
        balanceItemFlow.value = balanceItem
        advanceUntilIdle()

        return viewModel.uiState.networkFeeWarning
    }

    @Test
    fun onShieldClick_success_registersPendingRowForShieldedTarget() = runTest(dispatcher) {
        val target = SHIELDING_TARGET
        val zcashAdapter = shieldingZcashAdapter()
        coEvery { zcashAdapter.proposeShielding(target) } returns SHIELDING_TX_HASH
        val draft = slot<PendingTransactionDraft>()
        coEvery { pendingRegistrar.register(capture(draft)) } answers { draft.captured.id }

        val viewModel = createViewModel()

        viewModel.onShieldClick()
        advanceUntilIdle()

        assertEquals(target.address, draft.captured.toAddress)
        assertEquals(target.amount.convertZatoshiToZec(), draft.captured.amount)
        assertEquals(null, draft.captured.fee)
        coVerify { pendingRegistrar.updateTxId(draft.captured.id, SHIELDING_TX_HASH) }
    }

    @Test
    fun onShieldClick_calledTwiceWhileShielding_proposesOnce() = runTest(dispatcher) {
        val zcashAdapter = shieldingZcashAdapter()
        val broadcast = CompletableDeferred<String>()
        coEvery { zcashAdapter.proposeShielding(SHIELDING_TARGET) } coAnswers { broadcast.await() }
        val viewModel = createViewModel()

        viewModel.onShieldClick()
        viewModel.onShieldClick()
        broadcast.complete(SHIELDING_TX_HASH)
        advanceUntilIdle()

        coVerify(exactly = 1) { zcashAdapter.proposeShielding(SHIELDING_TARGET) }
    }

    @Test
    fun onShieldClick_retryWithinResetDelay_keepsRetrySending() = runTest(dispatcher) {
        val zcashAdapter = shieldingZcashAdapter()
        val retryBroadcast = CompletableDeferred<String>()
        var attempts = 0
        coEvery { zcashAdapter.proposeShielding(SHIELDING_TARGET) } coAnswers {
            check(++attempts > 1) { "shielding failed" }
            retryBroadcast.await()
        }
        val viewModel = createViewModel()
        viewModel.onShieldClick()
        assertIs<SendResult.Failed>(viewModel.sendResult)

        viewModel.onShieldClick()
        advanceTimeBy(1_001)

        assertEquals(SendResult.Sending, viewModel.sendResult)
        retryBroadcast.complete(SHIELDING_TX_HASH)
        advanceUntilIdle()
    }

    @Test
    fun onShieldClick_transparentWallet_broadcastsWithoutConfirmation() = runTest(dispatcher) {
        val zcashAdapter = shieldingZcashAdapter(TokenType.AddressSpecType.Transparent)
        coEvery { zcashAdapter.proposeShielding(SHIELDING_TARGET) } returns SHIELDING_TX_HASH
        val viewModel = createViewModel()

        viewModel.onShieldClick()
        advanceUntilIdle()

        coVerify(exactly = 1) { zcashAdapter.proposeShielding(SHIELDING_TARGET) }
        coVerify(exactly = 0) { zcashAdapter.shieldingQuote(any()) }
        assertNull(viewModel.shieldingConfirmation)
    }

    @Test
    fun onShieldClick_postQuantumWallet_showsQuoteWithoutBroadcasting() = runTest(dispatcher) {
        val zcashAdapter = postQuantumShieldingAdapter()
        val viewModel = createViewModel()

        viewModel.onShieldClick()
        advanceUntilIdle()

        assertEquals(
            ShieldingConfirmation(amount = "0.001", coins = 3, fee = "0.0003", receives = "0.0007"),
            viewModel.shieldingConfirmation,
        )
        coVerify(exactly = 0) { zcashAdapter.shield(any()) }
        coVerify(exactly = 0) { zcashAdapter.proposeShielding(any()) }
    }

    @Test
    fun confirmShielding_shownQuote_broadcastsThatQuote() = runTest(dispatcher) {
        val zcashAdapter = postQuantumShieldingAdapter()
        coEvery { zcashAdapter.shield(SHIELDING_QUOTE) } returns SHIELDING_TX_HASH
        val viewModel = createViewModel()
        viewModel.onShieldClick()
        advanceUntilIdle()

        viewModel.confirmShielding()
        advanceUntilIdle()

        coVerify(exactly = 1) { zcashAdapter.shield(SHIELDING_QUOTE) }
        coVerify(exactly = 0) { zcashAdapter.proposeShielding(any()) }
        assertNull(viewModel.shieldingConfirmation)
    }

    @Test
    fun dismissShielding_shownQuote_broadcastsNothing() = runTest(dispatcher) {
        val zcashAdapter = postQuantumShieldingAdapter()
        val viewModel = createViewModel()
        viewModel.onShieldClick()
        advanceUntilIdle()

        viewModel.dismissShielding()
        viewModel.confirmShielding()
        advanceUntilIdle()

        coVerify(exactly = 0) { zcashAdapter.shield(any()) }
        coVerify(exactly = 0) { zcashAdapter.proposeShielding(any()) }
        assertNull(viewModel.shieldingConfirmation)
    }

    private fun postQuantumShieldingAdapter(): ZcashAdapter {
        val zcashAdapter = shieldingZcashAdapter(TokenType.AddressSpecType.PostQuantum)
        coEvery { zcashAdapter.shieldingQuote(SHIELDING_TARGET) } returns SHIELDING_QUOTE
        every { numberFormatter.formatCoinNotRounded(any(), any(), any()) } answers {
            firstArg<BigDecimal>().stripTrailingZeros().toPlainString()
        }
        return zcashAdapter
    }

    private fun shieldingZcashAdapter(
        spec: TokenType.AddressSpecType = TokenType.AddressSpecType.Shielded,
    ): ZcashAdapter {
        testWallet = createTestWallet(
            coin = Coin(uid = "zcash", name = "Zcash", code = "ZEC"),
            blockchainType = BlockchainType.Zcash,
            blockchainName = "Zcash",
            tokenType = TokenType.AddressSpecTyped(spec),
        )
        val zcashAdapter = mockk<ZcashAdapter> {
            coEvery { shieldingTarget() } returns SHIELDING_TARGET
            every { postQuantumShieldableFlow } returns this@TokenBalanceViewModelTest.postQuantumShieldableFlow
            every { ironwoodMigrationRequiredBalance } returns null
        }
        every { adapterManager.getAdapterForWallet<ZcashAdapter>(testWallet) } returns zcashAdapter
        return zcashAdapter
    }

    private fun setupFeeWarningMocks() {
        val nativeToken = mockk<Token>(relaxed = true) {
            every { coin } returns Coin(uid = "bnb", name = "BNB", code = "BNB")
            every { decimals } returns 18
        }
        val mockMarketKit = getKoin().get<MarketKitWrapper>()
        every { mockMarketKit.token(any()) } returns nativeToken
        every { mockMarketKit.blockchain(any<String>()) } returns Blockchain(
            type = BlockchainType.BinanceSmartChain, name = "BNB Smart Chain", eip3091url = null
        )
        every { numberFormatter.formatCoinShort(any(), any(), any()) } returns "0"
        every {
            balanceViewItemFactory.viewItem(
                any(), any(), any(), any(), any(), any(), any()
            )
        } returns createBalanceViewItem()
    }

    private fun setupNativeBalanceMocks(
        nativeBalance: BigDecimal,
        nativeCoinCode: String = "BNB",
        blockchainType: BlockchainType = BlockchainType.BinanceSmartChain,
        blockchainName: String = "BNB Smart Chain",
        nativeCoinUid: String = nativeCoinCode.lowercase()
    ) {
        val nativeToken = mockk<Token>(relaxed = true) {
            every { coin } returns Coin(uid = nativeCoinUid, name = nativeCoinCode, code = nativeCoinCode)
            every { decimals } returns 18
        }
        val mockMarketKit = getKoin().get<MarketKitWrapper>()
        every { mockMarketKit.token(any()) } returns nativeToken
        every { mockMarketKit.blockchain(any<String>()) } answers {
            when (firstArg<String>()) {
                blockchainType.uid -> Blockchain(blockchainType, blockchainName, null)
                BlockchainType.Ethereum.uid -> Blockchain(BlockchainType.Ethereum, "Ethereum", null)
                else -> null
            }
        }
        nativeBalanceData = BalanceData(available = nativeBalance)

        val mockAdapterManager = getKoin().get<IAdapterManager>()
        val balanceAdapter = object : IBalanceAdapter, INativeBalanceProvider {
            override val nativeBalanceData get() = this@TokenBalanceViewModelTest.nativeBalanceData
            override val nativeBalanceUpdatedFlow get() = this@TokenBalanceViewModelTest.nativeBalanceUpdatedFlow
            override val balanceData get() = BalanceData(available = BigDecimal.ZERO)
            override val balanceStateUpdatedFlow = MutableSharedFlow<Unit>()
            override val balanceState get() = AdapterState.Synced
            override val balanceUpdatedFlow = MutableSharedFlow<Unit>()
        }
        every { mockAdapterManager.getBalanceAdapterForWallet(any()) } returns balanceAdapter

        every { numberFormatter.formatCoinShort(any(), any(), any()) } answers {
            nativeBalanceData.total.toPlainString()
        }
    }

    private suspend fun updateNativeBalance(nativeBalance: BigDecimal) {
        nativeBalanceData = BalanceData(available = nativeBalance)
        nativeBalanceUpdatedFlow.emit(Unit)
    }

    // region Address Poisoning View Mode Tests

    @Test
    fun refreshTransactionDisplaySettings_modeNotChanged_doesNotRefresh() = runTest(dispatcher) {
        every { localStorage.addressPoisoningViewMode } returns AddressPoisoningViewMode.STANDARD

        val viewModel = createViewModel()
        advanceUntilIdle()
        clearMocks(transactionViewItemFactory, answers = false)

        viewModel.refreshTransactionDisplaySettings()

        verify(exactly = 0) { transactionViewItemFactory.updateCache() }
    }

    @Test
    fun refreshTransactionDisplaySettings_modeChanged_refreshesCache() = runTest(dispatcher) {
        every { localStorage.addressPoisoningViewMode } returns AddressPoisoningViewMode.STANDARD

        val viewModel = createViewModel()
        advanceUntilIdle()
        clearMocks(transactionViewItemFactory, answers = false)

        every { localStorage.addressPoisoningViewMode } returns AddressPoisoningViewMode.COMPACT

        viewModel.refreshTransactionDisplaySettings()

        verify(exactly = 1) { transactionViewItemFactory.updateCache() }
    }

    @Test
    fun refreshTransactionDisplaySettings_modeChangedBack_refreshesTwice() = runTest(dispatcher) {
        every { localStorage.addressPoisoningViewMode } returns AddressPoisoningViewMode.STANDARD

        val viewModel = createViewModel()
        advanceUntilIdle()
        clearMocks(transactionViewItemFactory, answers = false)

        every { localStorage.addressPoisoningViewMode } returns AddressPoisoningViewMode.COMPACT
        viewModel.refreshTransactionDisplaySettings()

        every { localStorage.addressPoisoningViewMode } returns AddressPoisoningViewMode.STANDARD
        viewModel.refreshTransactionDisplaySettings()

        verify(exactly = 2) { transactionViewItemFactory.updateCache() }
    }

    @Test
    fun refreshTransactionDisplaySettings_calledTwiceWithoutChange_refreshesOnlyOnce() = runTest(dispatcher) {
        every { localStorage.addressPoisoningViewMode } returns AddressPoisoningViewMode.STANDARD

        val viewModel = createViewModel()
        advanceUntilIdle()
        clearMocks(transactionViewItemFactory, answers = false)

        every { localStorage.addressPoisoningViewMode } returns AddressPoisoningViewMode.COMPACT
        viewModel.refreshTransactionDisplaySettings()
        viewModel.refreshTransactionDisplaySettings()

        verify(exactly = 1) { transactionViewItemFactory.updateCache() }
    }

    @Test
    fun refreshTransactionDisplaySettings_modeChanged_reprocessesTransactions() = runTest(dispatcher) {
        every { localStorage.addressPoisoningViewMode } returns AddressPoisoningViewMode.STANDARD

        transactionItemsFlow.value = listOf(
            createTransactionItem("tx-1"),
            createTransactionItem("tx-2")
        )

        val viewModel = createViewModel()
        advanceUntilIdle()

        every { localStorage.addressPoisoningViewMode } returns AddressPoisoningViewMode.COMPACT

        viewModel.refreshTransactionDisplaySettings()

        verify(exactly = 1) { transactionViewItemFactory.updateCache() }
        assertEquals(2, viewModel.uiState.transactions?.values?.flatten()?.size)
    }

    private fun createRealTransactionViewItemFactory(): TransactionViewItemFactory {
        mockkObject(DateHelper)
        mockkObject(Translator)
        every { DateHelper.getOnlyTime(any()) } returns "12:00"
        every { DateHelper.shortDate(any(), any(), any()) } returns "Apr 6"
        every { Translator.getString(any()) } returns "Sent"
        every { Translator.getString(any(), *anyVararg()) } answers {
            secondArg<Array<Any>>().firstOrNull()?.toString() ?: "To"
        }
        every { numberFormatter.formatCoinShort(any(), any(), any()) } returns "1 BTC"
        every { numberFormatter.formatFiatShort(any(), any(), any()) } returns "$10"

        val realBalanceHidden = mockk<BalanceHiddenManager>(relaxed = true) {
            every { balanceHidden } returns false
            every { isTransactionInfoHidden(any()) } returns false
            every { isTransactionInfoHiddenForWallet(any(), any()) } returns false
        }
        val realPoisonManager = mockk<PoisonAddressManager>(relaxed = true) {
            coEvery { getPoisonStatus(any<TransactionRecord>()) } returns PoisonStatus.BLOCKCHAIN
        }
        return TransactionViewItemFactory(
            addressMetadataManager = AddressMetadataManager(contactsRepository, addressLabelManager),
            balanceHiddenManager = realBalanceHidden,
            swapProviderRecordResolver = SwapProviderRecordResolver(mockk(relaxed = true), mockk(relaxed = true)),
            coinAmountFormatter = testCoinAmountFormatter(numberFormatter),
            marketKit = mockk(relaxed = true),
            localStorage = localStorage,
            poisonAddressManager = realPoisonManager,
            unstoppableProviderTitles = AndroidUnstoppableProviderTitles(),
            speedUpAvailability = noSpeedUp(),
        )
    }

    private fun createPendingTransactionItem(uid: String) = TransactionItem(
        record = PendingTransactionRecord(
            uid = uid,
            transactionHash = "hash-$uid",
            timestamp = 1_700_000_000L,
            source = testWallet.transactionSource,
            token = testWallet.token,
            amount = BigDecimal("1"),
            toAddress = "0x7a3B9c41De0f5c0ffee29d8b3a6e17f4E7c2d9A0",
            fromAddress = "0x1111111111111111111111111111111111111111",
            expiresAt = Long.MAX_VALUE,
            memo = null,
        ),
        currencyValue = null,
        lastBlockInfo = null,
    )

    @Test
    fun smartMiddleEnabledFlowEmits_updatesAlreadyLoadedAndSubsequentRows() = runTest(dispatcher) {
        every { localStorage.addressPoisoningViewMode } returns AddressPoisoningViewMode.COMPACT
        val realFactory = createRealTransactionViewItemFactory()

        transactionItemsFlow.value = listOf(createPendingTransactionItem("tx-1"))
        val viewModel = createViewModel(factory = realFactory)
        advanceUntilIdle()

        val initialRows = viewModel.uiState.transactions?.values?.flatten().orEmpty()
        assertEquals(listOf(true), initialRows.map { it.smartMiddleEnabled })

        smartMiddleEnabledFlow.value = false
        advanceUntilIdle()

        val updatedRows = viewModel.uiState.transactions?.values?.flatten().orEmpty()
        assertEquals(listOf(false), updatedRows.map { it.smartMiddleEnabled })

        transactionItemsFlow.value = listOf(
            createPendingTransactionItem("tx-1"),
            createPendingTransactionItem("tx-2"),
        )
        advanceUntilIdle()

        val subsequentRows = viewModel.uiState.transactions?.values?.flatten().orEmpty()
        assertEquals(listOf("tx-1", "tx-2"), subsequentRows.map { it.uid })
        assertEquals(listOf(false, false), subsequentRows.map { it.smartMiddleEnabled })
    }

    @Test
    fun refreshTransactionDisplaySettings_modeSwitchedAroundSmartMiddleToggle_updatesToStandard() =
        runTest(dispatcher) {
            var currentMode = AddressPoisoningViewMode.STANDARD
            every { localStorage.addressPoisoningViewMode } answers { currentMode }
            val realFactory = createRealTransactionViewItemFactory()

            transactionItemsFlow.value = listOf(createPendingTransactionItem("tx-1"))
            val viewModel = createViewModel(factory = realFactory)
            advanceUntilIdle()

            val initialRows = viewModel.uiState.transactions?.values?.flatten().orEmpty()
            assertEquals(listOf(AddressPoisoningViewMode.STANDARD), initialRows.map { it.addressPoisoningViewMode })
            assertEquals(listOf(true), initialRows.map { it.smartMiddleEnabled })

            currentMode = AddressPoisoningViewMode.COMPACT
            smartMiddleEnabledFlow.value = false
            advanceUntilIdle()

            val afterSmartMiddleToggle = viewModel.uiState.transactions?.values?.flatten().orEmpty()
            assertEquals(
                listOf(AddressPoisoningViewMode.STANDARD),
                afterSmartMiddleToggle.map { it.addressPoisoningViewMode },
            )
            assertEquals(listOf(false), afterSmartMiddleToggle.map { it.smartMiddleEnabled })

            currentMode = AddressPoisoningViewMode.STANDARD
            viewModel.refreshTransactionDisplaySettings()
            advanceUntilIdle()

            val refreshedRows = viewModel.uiState.transactions?.values?.flatten().orEmpty()
            assertEquals(listOf(AddressPoisoningViewMode.STANDARD), refreshedRows.map { it.addressPoisoningViewMode })
            assertEquals(listOf(false), refreshedRows.map { it.smartMiddleEnabled })

            transactionItemsFlow.value = listOf(
                createPendingTransactionItem("tx-1"),
                createPendingTransactionItem("tx-2"),
            )
            advanceUntilIdle()

            val subsequentRows = viewModel.uiState.transactions?.values?.flatten().orEmpty()
            assertEquals(listOf("tx-1", "tx-2"), subsequentRows.map { it.uid })
            assertEquals(
                listOf(AddressPoisoningViewMode.STANDARD, AddressPoisoningViewMode.STANDARD),
                subsequentRows.map { it.addressPoisoningViewMode },
            )
            assertEquals(listOf(false, false), subsequentRows.map { it.smartMiddleEnabled })
        }

    @Test
    fun refreshTransactionDisplaySettings_autoHideDuringIntermediateMode_keepsModeConsistent() =
        runTest(dispatcher) {
            var currentMode = AddressPoisoningViewMode.COMPACT
            smartMiddleEnabledFlow.value = false
            every { localStorage.addressPoisoningViewMode } answers { currentMode }
            every { balanceService.balanceItem } returns createBalanceItem()
            every { balanceViewItemFactory.viewItem(any(), any(), any(), any(), any(), any(), any()) } returns
                createBalanceViewItem()
            val realFactory = createRealTransactionViewItemFactory()

            transactionItemsFlow.value = listOf(createPendingTransactionItem("tx-1"))
            val viewModel = createViewModel(factory = realFactory)
            advanceUntilIdle()

            currentMode = AddressPoisoningViewMode.STANDARD
            walletBalanceHiddenFlow.value = true
            advanceUntilIdle()

            currentMode = AddressPoisoningViewMode.COMPACT
            viewModel.refreshTransactionDisplaySettings()
            transactionItemsFlow.value = listOf(
                createPendingTransactionItem("tx-1"),
                createPendingTransactionItem("tx-2"),
            )
            advanceUntilIdle()

            val rowsAfterReturnToCompact = viewModel.uiState.transactions?.values?.flatten().orEmpty()
            assertEquals(listOf("tx-1", "tx-2"), rowsAfterReturnToCompact.map { it.uid })
            assertEquals(
                listOf(AddressPoisoningViewMode.COMPACT, AddressPoisoningViewMode.COMPACT),
                rowsAfterReturnToCompact.map { it.addressPoisoningViewMode },
            )

            currentMode = AddressPoisoningViewMode.STANDARD
            viewModel.refreshTransactionDisplaySettings()
            advanceUntilIdle()

            val rowsAfterSwitchToStandard = viewModel.uiState.transactions?.values?.flatten().orEmpty()
            assertEquals(
                listOf(AddressPoisoningViewMode.STANDARD, AddressPoisoningViewMode.STANDARD),
                rowsAfterSwitchToStandard.map { it.addressPoisoningViewMode },
            )
        }

    // endregion

    // region Transaction Filter Tests

    @Test
    fun setTransactionFiltersEnabled_true_emitsAllTypesWithAllSelected() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.setTransactionFiltersEnabled(true)

        assertEquals(true, viewModel.uiState.transactionFiltersEnabled)
        assertEquals(
            FilterTransactionType.entries.size,
            viewModel.uiState.transactionFilterTypes.size
        )
        val selected = viewModel.uiState.transactionFilterTypes.single { it.selected }
        assertEquals(FilterTransactionType.All, selected.item)
        verify { localStorage.transactionFiltersEnabled = true }
    }

    @Test
    fun setTransactionFiltersEnabled_false_emitsEmptyTypes() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.setTransactionFiltersEnabled(false)

        assertEquals(false, viewModel.uiState.transactionFiltersEnabled)
        assertEquals(
            emptyList<Filter<FilterTransactionType>>(),
            viewModel.uiState.transactionFilterTypes
        )
    }

    @Test
    fun setTransactionType_newType_callsServiceAndSelectsType() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.setTransactionFiltersEnabled(true)

        viewModel.setTransactionType(FilterTransactionType.Incoming)

        verify(exactly = 1) { transactionsService.setTransactionType(FilterTransactionType.Incoming) }
        val selected = viewModel.uiState.transactionFilterTypes.single { it.selected }
        assertEquals(FilterTransactionType.Incoming, selected.item)
    }

    @Test
    fun transactionItems_incomingFilterProviderSwap_excludesSwap() = runTest(dispatcher) {
        coEvery {
            transactionViewItemFactory.convertToViewItemCached(any(), any(), any())
        } answers {
            val uid = firstArg<TransactionItem>().record.uid
            createMockTransactionViewItem(
                uid = uid,
                swapTransactionId = "swap-id".takeIf { uid == "swap" },
            )
        }
        val viewModel = createViewModel()
        viewModel.setTransactionType(FilterTransactionType.Incoming)

        transactionItemsFlow.value = listOf(
            createTransactionItem("swap"),
            createTransactionItem("receive"),
        )
        advanceUntilIdle()

        assertEquals(
            listOf("receive"),
            viewModel.uiState.transactions?.values?.flatten()?.map { it.uid },
        )
    }

    @Test
    fun transactionItems_outgoingFilterOnChainSwap_excludesSwap() = runTest(dispatcher) {
        coEvery {
            transactionViewItemFactory.convertToViewItemCached(any(), any(), any())
        } answers {
            val uid = firstArg<TransactionItem>().record.uid
            createMockTransactionViewItem(
                uid = uid,
                isSwap = uid == "pancake-swap",
            )
        }
        val viewModel = createViewModel()
        viewModel.setTransactionType(FilterTransactionType.Outgoing)

        transactionItemsFlow.value = listOf(
            createTransactionItem("pancake-swap"),
            createTransactionItem("send"),
        )
        advanceUntilIdle()

        assertEquals(
            listOf("send"),
            viewModel.uiState.transactions?.values?.flatten()?.map { it.uid },
        )
    }

    @Test
    fun setTransactionType_sameTypeAsCurrent_doesNotCallService() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()

        // Default selected type is All
        viewModel.setTransactionType(FilterTransactionType.All)

        verify(exactly = 0) { transactionsService.setTransactionType(any()) }
    }

    @Test
    fun setTransactionType_newType_resetsTransactionsToLoadingState() = runTest(dispatcher) {
        // Steady state: filter All loaded with one transaction, not syncing.
        recordsLoadedFlow.value = true
        syncingFlow.value = false
        transactionItemsFlow.value = listOf(createTransactionItem("a1"))

        val viewModel = createViewModel()
        viewModel.setTransactionFiltersEnabled(true)
        advanceUntilIdle()

        // Sanity: the previous filter's list is shown and we are not syncing.
        assertEquals(1, viewModel.uiState.transactions?.values?.flatten()?.size)
        assertEquals(false, viewModel.uiState.syncing)

        // Switching filter opens a loading window: the new filter's data is not ready yet.
        viewModel.setTransactionType(FilterTransactionType.Incoming)

        // It must show "please wait" (transactions == null, syncing == true), never flash
        // "you don't have" (emptyMap + !syncing) before the new list arrives.
        assertEquals(null, viewModel.uiState.transactions)
        assertEquals(true, viewModel.uiState.syncing)
    }

    @Test
    fun setTransactionFiltersEnabled_falseAfterFilterSelected_resetsToAll() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.setTransactionFiltersEnabled(true)
        viewModel.setTransactionType(FilterTransactionType.Outgoing)
        clearMocks(transactionsService, answers = false)

        viewModel.setTransactionFiltersEnabled(false)

        // Disabling resets the active filter back to All through the service
        verify(exactly = 1) { transactionsService.setTransactionType(FilterTransactionType.All) }
        assertEquals(false, viewModel.uiState.transactionFiltersEnabled)
    }

    // endregion

    // region Calendar Tests

    private val calendarRange = TransactionPeriod(from = LocalDate.of(2026, 8, 1), to = LocalDate.of(2026, 8, 28))

    @Test
    fun onPeriodSelect_range_serviceReceivesPeriod() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onCalendarClick()
        viewModel.onPeriodSelect(calendarRange)
        advanceUntilIdle()

        verify(exactly = 1) { transactionsService.setPeriod(calendarRange) }
        assertEquals(calendarRange, viewModel.uiState.period.period)
    }

    @Test
    fun onBackToLatest_appliedPeriod_serviceReceivesNoPeriod() = runTest(dispatcher) {
        val viewModel = createViewModel()
        viewModel.onCalendarClick()
        viewModel.onPeriodSelect(calendarRange)
        advanceUntilIdle()

        viewModel.onBackToLatest()
        advanceUntilIdle()

        verify(exactly = 1) { transactionsService.setPeriod(null) }
        assertEquals(null, viewModel.uiState.period.period)
    }

    @Test
    fun setTransactionType_appliedPeriod_keepsPeriod() = runTest(dispatcher) {
        val viewModel = createViewModel()
        viewModel.onCalendarClick()
        viewModel.onPeriodSelect(calendarRange)
        advanceUntilIdle()

        viewModel.setTransactionType(FilterTransactionType.Incoming)
        advanceUntilIdle()

        verify(exactly = 0) { transactionsService.setPeriod(null) }
        assertEquals(calendarRange, viewModel.uiState.period.period)
    }

    @Test
    fun transactionsHiddenAgain_periodAndSearch_clearsPeriodAndClosesSearch() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.onSearchClick()
        viewModel.onCalendarClick()
        viewModel.onPeriodSelect(calendarRange)
        advanceUntilIdle()

        transactionHiddenFlow.value = createHiddenState(hidden = true)
        advanceUntilIdle()

        verify(exactly = 1) { transactionsService.setPeriod(null) }
        assertEquals(null, viewModel.uiState.period.period)
        assertEquals(false, viewModel.uiState.searchActive)
        assertEquals(true, viewModel.uiState.transactionsHidden)
    }

    @Test
    fun onPeriodSelect_toDatePeriod_requestsOldestOnce() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onCalendarClick()
        viewModel.onPeriodSelect(calendarRange)
        advanceUntilIdle()
        coVerify(exactly = 0) { transactionsService.oldestTimestamp() }

        viewModel.onCalendarClick()
        viewModel.onPeriodSelect(TransactionPeriod(from = null, to = calendarRange.to))
        advanceUntilIdle()
        coVerify(exactly = 1) { transactionsService.oldestTimestamp() }
    }

    // endregion

    // region Search Tests

    @Test
    fun onSearchQueryChange_debounced_appliesQueryAndUpdatesUiState() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onSearchClick()
        viewModel.onSearchQueryChange("needle")

        // Debounce has not elapsed yet: query is reflected immediately, service is not called yet.
        assertEquals(true, viewModel.uiState.searchActive)
        assertEquals("needle", viewModel.uiState.searchQuery)
        verify(exactly = 0) { transactionsService.setSearchQuery(any()) }

        advanceUntilIdle()

        verify(exactly = 1) { transactionsService.setSearchQuery("needle") }
    }

    @Test
    fun onSearchQueryChange_matchArrivesAfterScanning_showsResultOnlyWhenFinished() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onSearchClick()
        viewModel.onSearchQueryChange("needle")
        advanceUntilIdle()
        verify(exactly = 1) { transactionsService.setSearchQuery("needle") }

        // The service starts (possibly deep-)scanning: nothing must be shown but the spinner,
        // even though the loading-window reset already made transactionItemsFlow empty.
        searchScanStateFlow.value = SearchScanState.Scanning
        advanceUntilIdle()

        assertEquals(emptyMap<String, List<TransactionViewItem>>(), viewModel.uiState.transactions)
        assertEquals(true, viewModel.uiState.searchScanning)
        assertEquals(false, viewModel.uiState.searchEmptyResult)

        // The scan finds a match buried deeper than the first batch and reports its single
        // terminal (Finished) emission - only then must the result be shown.
        transactionItemsFlow.value = listOf(createTransactionItem("match-1"))
        searchScanStateFlow.value = SearchScanState.Finished
        advanceUntilIdle()

        assertEquals(1, viewModel.uiState.transactions?.values?.flatten()?.size)
        assertEquals(false, viewModel.uiState.searchScanning)
        assertEquals(false, viewModel.uiState.searchEmptyResult)
    }

    @Test
    fun searchEmptyResult_whileScanning_staysFalseUntilScanFinishes() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onSearchClick()
        viewModel.onSearchQueryChange("nothing-matches")
        advanceUntilIdle()

        searchScanStateFlow.value = SearchScanState.Scanning
        advanceUntilIdle()

        // Mid-scan the list is empty, but this must never be reported as a final "no results" -
        // the scan is still in progress and could still find a match on a deeper page.
        assertEquals(true, viewModel.uiState.searchScanning)
        assertEquals(false, viewModel.uiState.searchEmptyResult)

        // The scan is exhausted with nothing found - only now is the empty result final.
        searchScanStateFlow.value = SearchScanState.Finished
        advanceUntilIdle()

        assertEquals(false, viewModel.uiState.searchScanning)
        assertEquals(true, viewModel.uiState.searchEmptyResult)
    }

    @Test
    fun searchScanState_scanningThenPausedWithoutResults_neverShowsFinalNoResults() = runTest(dispatcher) {
        every { numberFormatter.format(any(), 0, 0, any(), any()) } answers { "#${firstArg<Number>()}" }
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.onSearchClick()
        viewModel.onSearchQueryChange("nothing-matches")
        advanceUntilIdle()

        searchScanStateFlow.value = SearchScanState.Scanning
        advanceUntilIdle()
        assertEquals(false, viewModel.uiState.searchEmptyResult)
        assertEquals(null, viewModel.uiState.searchPausedCount)

        searchScanStateFlow.value = SearchScanState.Paused(scannedCount = 12_345)
        advanceUntilIdle()
        assertEquals(false, viewModel.uiState.searchScanning)
        assertEquals(false, viewModel.uiState.searchEmptyResult)
        assertEquals("#12300", viewModel.uiState.searchPausedCount)
    }

    @Test
    fun searchScanState_pausedWithResults_keepsResultsAndReportsPausedCount() = runTest(dispatcher) {
        every { numberFormatter.format(any(), 0, 0, any(), any()) } answers { "#${firstArg<Number>()}" }
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.onSearchClick()
        viewModel.onSearchQueryChange("needle")
        advanceUntilIdle()

        transactionItemsFlow.value = listOf(createTransactionItem("match-1"))
        searchScanStateFlow.value = SearchScanState.Paused(scannedCount = 20_000)
        advanceUntilIdle()

        assertEquals(1, viewModel.uiState.transactions?.values?.flatten()?.size)
        assertEquals(false, viewModel.uiState.searchEmptyResult)
        assertEquals("#20000", viewModel.uiState.searchPausedCount)
    }

    @Test
    fun searchFurther_pausedWithResults_keepsResultsWhileScanning() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.onSearchClick()
        viewModel.onSearchQueryChange("needle")
        advanceUntilIdle()
        transactionItemsFlow.value = listOf(createTransactionItem("match-1"))
        searchScanStateFlow.value = SearchScanState.Paused(scannedCount = 10_000)
        advanceUntilIdle()

        viewModel.searchFurther()
        searchScanStateFlow.value = SearchScanState.Scanning
        advanceUntilIdle()

        verify(exactly = 1) { transactionsService.searchFurther() }
        assertEquals(true, viewModel.uiState.searchScanning)
        assertEquals(1, viewModel.uiState.transactions?.values?.flatten()?.size)
        assertEquals(false, viewModel.uiState.searchEmptyResult)
    }

    @Test
    fun onSearchClose_afterActiveSearch_reopensLoadingWindowThenShowsFullList() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onSearchClick()
        viewModel.onSearchQueryChange("needle")
        advanceUntilIdle()
        searchScanStateFlow.value = SearchScanState.Scanning
        advanceUntilIdle()
        transactionItemsFlow.value = listOf(createTransactionItem("match-1"))
        searchScanStateFlow.value = SearchScanState.Finished
        advanceUntilIdle()
        assertEquals(1, viewModel.uiState.transactions?.values?.flatten()?.size)

        viewModel.onSearchClose()
        advanceUntilIdle()

        // Closing the search must reopen the loading window rather than flashing the stale
        // search result or an empty list before the full reload lands.
        verify(exactly = 1) { transactionsService.setSearchQuery(null) }
        assertEquals(false, viewModel.uiState.searchActive)
        assertEquals("", viewModel.uiState.searchQuery)

        // The reload lands with the full (unfiltered) list restored, sync reported complete.
        searchScanStateFlow.value = SearchScanState.Idle
        recordsLoadedFlow.value = true
        transactionItemsFlow.value = listOf(createTransactionItem("full-1"), createTransactionItem("full-2"))
        syncingFlow.value = false
        advanceUntilIdle()

        assertEquals(2, viewModel.uiState.transactions?.values?.flatten()?.size)
        assertEquals(false, viewModel.uiState.syncing)
    }

    @Test
    fun setTransactionType_duringActiveSearch_preservesSearchUiStateAndOpensLoadingWindow() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.setTransactionFiltersEnabled(true)

        viewModel.onSearchClick()
        viewModel.onSearchQueryChange("needle")
        advanceUntilIdle()
        verify(exactly = 1) { transactionsService.setSearchQuery("needle") }

        viewModel.setTransactionType(FilterTransactionType.Incoming)

        // The filter switch opens its own loading window...
        assertEquals(null, viewModel.uiState.transactions)
        assertEquals(true, viewModel.uiState.syncing)
        // ...without touching the still-active search.
        assertEquals(true, viewModel.uiState.searchActive)
        assertEquals("needle", viewModel.uiState.searchQuery)
        verify(exactly = 1) { transactionsService.setTransactionType(FilterTransactionType.Incoming) }
    }

    // endregion

    // region Swap Filter & Pagination (PR #438)

    @Test
    fun updateTransactions_allSwapsOnIncomingFilter_requestsNextPage() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()
        // Incoming/Outgoing hide swaps, so a page of only swaps yields no visible row.
        viewModel.setTransactionType(FilterTransactionType.Incoming)
        markSwapsByUidPrefix()
        clearMocks(transactionsService, answers = false)

        transactionItemsFlow.value = listOf(
            createTransactionItem("swap-1"),
            createTransactionItem("swap-2"),
            createTransactionItem("swap-3")
        )
        advanceUntilIdle()

        // No visible row can reach the list bottom, so paging must be requested to keep loading.
        verify(exactly = 1) { transactionsService.loadNext() }
        assertEquals(emptyMap<String, List<TransactionViewItem>>(), viewModel.uiState.transactions)
    }

    @Test
    fun updateTransactions_visibleTransferOnIncomingFilter_doesNotRequestNextPage() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.setTransactionType(FilterTransactionType.Incoming)
        markSwapsByUidPrefix()
        clearMocks(transactionsService, answers = false)

        transactionItemsFlow.value = listOf(
            createTransactionItem("swap-1"),
            createTransactionItem("real-1")
        )
        advanceUntilIdle()

        // A visible transfer is present, so the list can page on its own - no forced load.
        verify(exactly = 0) { transactionsService.loadNext() }
        assertEquals(1, viewModel.uiState.transactions?.values?.flatten()?.size)
    }

    @Test
    fun updateTransactions_hiddenLimitWithSwaps_countsOnlyVisibleTransfers() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.setTransactionType(FilterTransactionType.Incoming)
        markSwapsByUidPrefix()
        transactionHiddenFlow.value = createHiddenState(
            hidden = true,
            level = TransactionDisplayLevel.LAST_1_TRANSACTION
        )

        // Newest first: the leading swap must not consume the "last 1" quota.
        transactionItemsFlow.value = listOf(
            createTransactionItem("swap-1"),
            createTransactionItem("real-1"),
            createTransactionItem("real-2")
        )
        advanceUntilIdle()

        val shown = viewModel.uiState.transactions?.values?.flatten().orEmpty()
        assertEquals(1, shown.size)
        // The kept row is the newest visible transfer, not the filtered-out swap.
        assertEquals("real-1", shown.single().uid)
        // Two transfers are visible but only one is shown, so more are hidden.
        assertEquals(true, viewModel.uiState.hasHiddenTransactions)
    }

    // endregion

    // region Monero Trezor send preparation

    @Test
    fun moneroReadiness_keyImageSyncRequired_enablesSendEntry() = runTest(dispatcher) {
        setMoneroWallet()
        val readiness = MutableStateFlow(MoneroSpendReadiness.NeedsKeyImageSync)
        val adapter = mockMoneroAdapter(readiness)
        every {
            adapterManager.getAdapterForWallet<ISendMoneroAdapter>(testWallet)
        } returns adapter

        val viewModel = createViewModel()
        advanceUntilIdle()

        assertEquals(true, viewModel.uiState.moneroKeyImageSyncRequired)
        assertEquals(true, viewModel.uiState.sendEntryEnabled)
        assertEquals(
            OperationAvailability.BlockedOffline,
            sendClickAvailability(createBalanceViewItem().copy(offline = true), enabled = true),
        )
    }

    @Test
    fun moneroAwaiting_adapterUpdatesWithUnchangedBalanceItem_refreshesProgress() = runTest(dispatcher) {
        setMoneroWallet()
        every {
            balanceViewItemFactory.viewItem(any(), any(), any(), any(), any(), any(), any())
        } returns createBalanceViewItem()
        val adapterUpdates = MutableSharedFlow<Unit>()
        val adapter = mockMoneroAdapter(MutableStateFlow(MoneroSpendReadiness.Ready)).also {
            every { it.balanceUpdatedFlow } returns adapterUpdates
            every { it.unlockProgress() } returnsMany listOf(
                MoneroUnlockProgress(confirmations = 3, requiredConfirmations = 10),
                MoneroUnlockProgress(confirmations = 4, requiredConfirmations = 10),
            )
        }
        every { adapterManager.getAdapterForWallet<ISendMoneroAdapter>(testWallet) } returns adapter
        val viewModel = createViewModel()
        advanceUntilIdle()

        val balanceItem = createBalanceItem(
            balanceData = BalanceData(available = BigDecimal("70"), timeLocked = BigDecimal("30")),
        )
        every { balanceService.balanceItem } returns balanceItem
        balanceItemFlow.value = balanceItem
        advanceUntilIdle()
        assertEquals(3, viewModel.uiState.moneroAwaiting?.progress?.confirmations)

        adapterUpdates.emit(Unit)
        advanceUntilIdle()

        assertEquals(4, viewModel.uiState.moneroAwaiting?.progress?.confirmations)
        assertEquals(BigDecimal("30"), viewModel.uiState.moneroAwaiting?.awaiting)
    }

    @Test
    fun moneroAwaiting_nothingAwaiting_isNull() = runTest(dispatcher) {
        setMoneroWallet()
        every {
            balanceViewItemFactory.viewItem(any(), any(), any(), any(), any(), any(), any())
        } returns createBalanceViewItem()
        val adapter = mockMoneroAdapter(MutableStateFlow(MoneroSpendReadiness.Ready)).also {
            every { it.balanceUpdatedFlow } returns MutableSharedFlow()
        }
        every { adapterManager.getAdapterForWallet<ISendMoneroAdapter>(testWallet) } returns adapter
        val viewModel = createViewModel()

        balanceItemFlow.value = createBalanceItem(balanceData = BalanceData(available = BigDecimal("100")))
        advanceUntilIdle()

        assertEquals(null, viewModel.uiState.moneroAwaiting)
    }

    @Test
    fun swapClickAvailability_backupRequiredSwapUnsupported_returnsNotSupported() {
        val viewItem = createBalanceViewItem().copy(
            swapAvailability = OperationAvailability.NotSupportedOnPlatform,
        )

        assertEquals(
            OperationAvailability.NotSupportedOnPlatform,
            swapClickAvailability(viewItem, backupRequired = true),
        )
    }

    @Test
    fun swapClickAvailability_backupRequiredOffline_skipsOfflineGate() {
        val viewItem = createBalanceViewItem().copy(swapAvailability = OperationAvailability.BlockedOffline)

        assertEquals(OperationAvailability.Available, swapClickAvailability(viewItem, backupRequired = true))
    }

    @Test
    fun syncMoneroKeyImages_success_emitsOpenSendEvent() = runTest(dispatcher) {
        setMoneroWallet()
        val readiness = MutableStateFlow(MoneroSpendReadiness.NeedsKeyImageSync)
        val adapter = mockMoneroAdapter(readiness)
        every {
            adapterManager.getAdapterForWallet<ISendMoneroAdapter>(testWallet)
        } returns adapter
        coEvery { adapter.refreshHardwareKeyImages() } answers {
            readiness.value = MoneroSpendReadiness.Ready
        }
        val viewModel = createViewModel()
        advanceUntilIdle()
        val event = async { viewModel.events.first() }

        viewModel.syncMoneroKeyImages()
        advanceUntilIdle()

        assertEquals(TokenBalanceModule.Event.OpenSend(testWallet), event.await())
        assertEquals(false, viewModel.uiState.moneroKeyImageSyncInProgress)
        coVerify(exactly = 1) { adapter.refreshHardwareKeyImages() }
    }

    @Test
    fun prepareMoneroSend_startupRefreshInProgress_opensOnceWhenReady() = runTest(dispatcher) {
        setMoneroWallet()
        val readiness = MutableStateFlow(MoneroSpendReadiness.Syncing)
        val adapter = mockMoneroAdapter(readiness)
        every {
            adapterManager.getAdapterForWallet<ISendMoneroAdapter>(testWallet)
        } returns adapter
        val viewModel = createViewModel()
        val event = async { viewModel.events.first() }
        advanceUntilIdle()

        viewModel.prepareMoneroSend()
        readiness.value = MoneroSpendReadiness.Ready

        assertEquals(TokenBalanceModule.Event.OpenSend(testWallet), event.await())
        coVerify(exactly = 0) { adapter.refreshHardwareKeyImages() }
    }

    @Test
    fun syncMoneroKeyImages_reconciliationStarted_stopsProgressAndEmitsOneOpenSendWhenReady() = runTest(dispatcher) {
        setMoneroWallet()
        val readiness = MutableStateFlow(MoneroSpendReadiness.NeedsKeyImageSync)
        val adapter = mockMoneroAdapter(readiness)
        every {
            adapterManager.getAdapterForWallet<ISendMoneroAdapter>(testWallet)
        } returns adapter
        coEvery { adapter.refreshHardwareKeyImages() } answers {
            readiness.value = MoneroSpendReadiness.ReconcilingSpentStatus
        }
        val viewModel = createViewModel()
        val events = mutableListOf<TokenBalanceModule.Event>()
        val eventsJob = launch { viewModel.events.collect { events.add(it) } }
        advanceUntilIdle()

        viewModel.syncMoneroKeyImages()
        advanceUntilIdle()

        assertEquals(emptyList<TokenBalanceModule.Event>(), events)
        assertEquals(false, viewModel.uiState.moneroKeyImageSyncInProgress)
        readiness.value = MoneroSpendReadiness.Ready
        advanceUntilIdle()

        assertEquals(listOf(TokenBalanceModule.Event.OpenSend(testWallet)), events)
        assertEquals(false, viewModel.uiState.moneroKeyImageSyncInProgress)

        readiness.value = MoneroSpendReadiness.Syncing
        advanceUntilIdle()
        readiness.value = MoneroSpendReadiness.Ready
        advanceUntilIdle()
        assertEquals(listOf(TokenBalanceModule.Event.OpenSend(testWallet)), events)
        eventsJob.cancel()
    }

    @Test
    fun syncMoneroKeyImages_reconciliationRequiresRetry_stopsProgressWithoutOpeningSend() = runTest(dispatcher) {
        setMoneroWallet()
        val readiness = MutableStateFlow(MoneroSpendReadiness.NeedsKeyImageSync)
        val adapter = mockMoneroAdapter(readiness)
        every {
            adapterManager.getAdapterForWallet<ISendMoneroAdapter>(testWallet)
        } returns adapter
        coEvery { adapter.refreshHardwareKeyImages() } answers {
            readiness.value = MoneroSpendReadiness.ReconcilingSpentStatus
        }
        val viewModel = createViewModel()
        val events = mutableListOf<TokenBalanceModule.Event>()
        val eventsJob = launch { viewModel.events.collect { events.add(it) } }
        advanceUntilIdle()

        viewModel.syncMoneroKeyImages()
        advanceUntilIdle()
        assertEquals(false, viewModel.uiState.moneroKeyImageSyncInProgress)

        readiness.value = MoneroSpendReadiness.NeedsKeyImageSync
        advanceUntilIdle()

        assertEquals(false, viewModel.uiState.moneroKeyImageSyncInProgress)
        assertEquals(true, viewModel.uiState.moneroKeyImageSyncRequired)
        assertEquals(emptyList<TokenBalanceModule.Event>(), events)
        eventsJob.cancel()
    }

    @Test
    fun syncMoneroKeyImages_reconciliationFailsAfterReturn_stopsWithErrorAndCanRetry() = runTest(dispatcher) {
        setMoneroWallet()
        val readiness = MutableStateFlow(MoneroSpendReadiness.NeedsKeyImageSync)
        val adapter = mockMoneroAdapter(readiness)
        every {
            adapterManager.getAdapterForWallet<ISendMoneroAdapter>(testWallet)
        } returns adapter
        var attempts = 0
        coEvery { adapter.refreshHardwareKeyImages() } answers {
            attempts += 1
            readiness.value = MoneroSpendReadiness.ReconcilingSpentStatus
        }
        val viewModel = createViewModel()
        val events = mutableListOf<TokenBalanceModule.Event>()
        val eventsJob = launch { viewModel.events.collect { events.add(it) } }
        advanceUntilIdle()

        viewModel.syncMoneroKeyImages()
        advanceUntilIdle()
        readiness.value = MoneroSpendReadiness.ReconciliationFailed
        advanceUntilIdle()

        assertEquals(false, viewModel.uiState.moneroKeyImageSyncInProgress)
        assertEquals(Res.string.hardware_connect_device_to_sync, viewModel.uiState.moneroKeyImageSyncError)
        assertEquals(true, viewModel.uiState.moneroKeyImageSyncRequired)
        assertEquals(emptyList<TokenBalanceModule.Event>(), events)

        viewModel.syncMoneroKeyImages()
        advanceUntilIdle()

        assertEquals(false, viewModel.uiState.moneroKeyImageSyncInProgress)
        readiness.value = MoneroSpendReadiness.Ready
        advanceUntilIdle()

        assertEquals(listOf(TokenBalanceModule.Event.OpenSend(testWallet)), events)
        coVerify(exactly = 2) { adapter.refreshHardwareKeyImages() }
        eventsJob.cancel()
    }

    @Test
    fun syncMoneroKeyImages_deviceNotInitialized_exposesSpecificError() = runTest(dispatcher) {
        setMoneroWallet()
        val readiness = MutableStateFlow(MoneroSpendReadiness.NeedsKeyImageSync)
        val adapter = mockMoneroAdapter(readiness)
        every {
            adapterManager.getAdapterForWallet<ISendMoneroAdapter>(testWallet)
        } returns adapter
        coEvery { adapter.refreshHardwareKeyImages() } throws HardwareWalletOperationException(
            HardwareWalletErrorCode.DeviceNotInitialized,
            null,
        )
        val viewModel = createViewModel()
        advanceUntilIdle()

        assertEquals(true, viewModel.uiState.moneroKeyImageSyncRequired)
        viewModel.syncMoneroKeyImages()
        advanceUntilIdle()

        coVerify(exactly = 1) { adapter.refreshHardwareKeyImages() }
        assertEquals(
            Res.string.trezor_not_initialized_description,
            viewModel.uiState.moneroKeyImageSyncError,
        )
        assertEquals(false, viewModel.uiState.moneroKeyImageSyncInProgress)
        assertEquals(false, viewModel.uiState.moneroFullWalletRecoveryAvailable)
    }

    @Test
    fun syncMoneroKeyImages_protocolFailure_offersAndRunsFullWalletRecovery() = runTest(dispatcher) {
        setMoneroWallet()
        val readiness = MutableStateFlow(MoneroSpendReadiness.NeedsKeyImageSync)
        val adapter = mockMoneroAdapter(readiness)
        every {
            adapterManager.getAdapterForWallet<ISendMoneroAdapter>(testWallet)
        } returns adapter
        coEvery { adapter.refreshHardwareKeyImages() } throws HardwareWalletOperationException(
            HardwareWalletErrorCode.Protocol,
            null,
        )
        coEvery { adapter.fullWalletRecovery() } answers { readiness.value = MoneroSpendReadiness.Ready }
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.syncMoneroKeyImages()
        advanceUntilIdle()

        assertEquals(true, viewModel.uiState.moneroFullWalletRecoveryAvailable)
        viewModel.fullMoneroWalletRecovery()
        advanceUntilIdle()

        coVerify(exactly = 1) { adapter.refreshHardwareKeyImages() }
        coVerify(exactly = 1) { adapter.fullWalletRecovery() }
    }

    @Test
    fun syncMoneroKeyImages_disconnected_doesNotOfferFullWalletRecovery() = runTest(dispatcher) {
        setMoneroWallet()
        val readiness = MutableStateFlow(MoneroSpendReadiness.NeedsKeyImageSync)
        val adapter = mockMoneroAdapter(readiness)
        every {
            adapterManager.getAdapterForWallet<ISendMoneroAdapter>(testWallet)
        } returns adapter
        coEvery { adapter.refreshHardwareKeyImages() } throws HardwareWalletOperationException(
            HardwareWalletErrorCode.Disconnected,
            null,
        )
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.syncMoneroKeyImages()
        advanceUntilIdle()
        viewModel.fullMoneroWalletRecovery()
        advanceUntilIdle()

        assertEquals(false, viewModel.uiState.moneroFullWalletRecoveryAvailable)
        coVerify(exactly = 0) { adapter.fullWalletRecovery() }
    }

    @Test
    fun syncMoneroKeyImages_connectionFailureThenBackgroundReady_clearsErrorAndContinuesSend() =
        runTest(dispatcher) {
            setMoneroWallet()
            val readiness = MutableStateFlow(MoneroSpendReadiness.NeedsKeyImageSync)
            val adapter = mockMoneroAdapter(readiness)
            every {
                adapterManager.getAdapterForWallet<ISendMoneroAdapter>(testWallet)
            } returns adapter
            coEvery { adapter.refreshHardwareKeyImages() } throws HardwareWalletOperationException(
                HardwareWalletErrorCode.Disconnected,
                null,
            )
            val viewModel = createViewModel()
            val events = mutableListOf<TokenBalanceModule.Event>()
            val eventsJob = launch { viewModel.events.collect { events.add(it) } }
            advanceUntilIdle()

            viewModel.syncMoneroKeyImages()
            advanceUntilIdle()

            assertEquals(Res.string.trezor_connect_failed, viewModel.uiState.moneroKeyImageSyncError)
            assertEquals(false, viewModel.uiState.moneroKeyImageSyncInProgress)
            assertEquals(emptyList<TokenBalanceModule.Event>(), events)

            readiness.value = MoneroSpendReadiness.Ready
            advanceUntilIdle()

            assertEquals(null, viewModel.uiState.moneroKeyImageSyncError)
            assertEquals(listOf(TokenBalanceModule.Event.OpenSend(testWallet)), events)
            eventsJob.cancel()
        }

    @Test
    fun syncMoneroKeyImages_reconciliationFailureThenBackgroundReady_clearsErrorAndContinuesSend() =
        runTest(dispatcher) {
            setMoneroWallet()
            val readiness = MutableStateFlow(MoneroSpendReadiness.NeedsKeyImageSync)
            val adapter = mockMoneroAdapter(readiness)
            every {
                adapterManager.getAdapterForWallet<ISendMoneroAdapter>(testWallet)
            } returns adapter
            coEvery { adapter.refreshHardwareKeyImages() } answers {
                readiness.value = MoneroSpendReadiness.ReconcilingSpentStatus
            }
            val viewModel = createViewModel()
            val events = mutableListOf<TokenBalanceModule.Event>()
            val eventsJob = launch { viewModel.events.collect { events.add(it) } }
            advanceUntilIdle()

            viewModel.syncMoneroKeyImages()
            advanceUntilIdle()
            readiness.value = MoneroSpendReadiness.ReconciliationFailed
            advanceUntilIdle()

            assertEquals(Res.string.hardware_connect_device_to_sync, viewModel.uiState.moneroKeyImageSyncError)
            assertEquals(false, viewModel.uiState.moneroKeyImageSyncInProgress)
            assertEquals(emptyList<TokenBalanceModule.Event>(), events)

            readiness.value = MoneroSpendReadiness.Ready
            advanceUntilIdle()

            assertEquals(null, viewModel.uiState.moneroKeyImageSyncError)
            assertEquals(listOf(TokenBalanceModule.Event.OpenSend(testWallet)), events)
            eventsJob.cancel()
        }

    @Test
    fun cancelMoneroKeyImageSync_operationInProgress_stopsLoading() = runTest(dispatcher) {
        setMoneroWallet()
        val readiness = MutableStateFlow(MoneroSpendReadiness.NeedsKeyImageSync)
        val adapter = mockMoneroAdapter(readiness)
        every {
            adapterManager.getAdapterForWallet<ISendMoneroAdapter>(testWallet)
        } returns adapter
        coEvery { adapter.refreshHardwareKeyImages() } coAnswers { awaitCancellation() }
        val viewModel = createViewModel()
        val events = mutableListOf<TokenBalanceModule.Event>()
        val eventsJob = launch { viewModel.events.collect { events.add(it) } }
        advanceUntilIdle()

        viewModel.syncMoneroKeyImages()

        assertEquals(true, viewModel.uiState.moneroKeyImageSyncInProgress)
        viewModel.cancelMoneroKeyImageSync()
        advanceUntilIdle()
        assertEquals(false, viewModel.uiState.moneroKeyImageSyncInProgress)

        readiness.value = MoneroSpendReadiness.Ready
        advanceUntilIdle()

        assertEquals(emptyList<TokenBalanceModule.Event>(), events)
        coVerify(exactly = 1) { adapter.refreshHardwareKeyImages() }
        eventsJob.cancel()
    }

    // endregion

    // region Sync Trigger Tests

    @Test
    fun init_evmWallet_requestsHistorySync() = runTest(dispatcher) {
        val bep20Wallet = createBep20Wallet()
        testWallet = bep20Wallet
        val blockchain = Blockchain(
            type = BlockchainType.BinanceSmartChain,
            name = "BNB Smart Chain",
            eip3091url = null
        )
        every { evmBlockchainManager.getBlockchain(bep20Wallet.token) } returns blockchain

        createViewModel()
        advanceUntilIdle()

        verify(exactly = 1) { evmBlockchainManager.syncTransactionHistory(BlockchainType.BinanceSmartChain) }
    }

    // endregion

    // region Helper Methods

    @Test
    fun addressSearchUiState_searchRunning_showsCheckedOfTargetAndRoundedPercent() = runTest(dispatcher) {
        setZcashTransparentWallet()
        val viewModel = createViewModel()

        addressSearchFlow.value = ZcashAddressSearchState(checkedThrough = 2360, target = 5520, checkedAt = null, found = 1)
        advanceUntilIdle()

        val state = checkNotNull(viewModel.addressSearchUiState)
        assertEquals(true, state.running)
        assertEquals(43, state.percent)
        assertEquals("2,360", state.checkedText)
        assertEquals("5,520", state.targetText)
        assertEquals("1", state.foundText)
    }

    @Test
    fun onAddressSearchMoreChange_input_validatesAndRecomputesTheTotal() = runTest(dispatcher) {
        setZcashTransparentWallet()
        val viewModel = createViewModel()
        addressSearchFlow.value = ZcashAddressSearchState(checkedThrough = 520, target = null, checkedAt = null, found = 0)
        advanceUntilIdle()

        assertEquals(1020, viewModel.addressSearchUiState?.total)
        assertEquals(null, viewModel.addressSearchUiState?.longSearchMinutes)

        viewModel.onAddressSearchMoreChange("0")
        assertEquals(null, viewModel.addressSearchUiState?.total)

        viewModel.onAddressSearchMoreChange("1a2")
        assertEquals("12", viewModel.addressSearchUiState?.moreText)
        assertEquals(532, viewModel.addressSearchUiState?.total)

        viewModel.onAddressSearchMoreChange("5000")
        assertEquals(4, viewModel.addressSearchUiState?.longSearchMinutes)
    }

    @Test
    fun startAddressSearch_validInput_startsWithThatCount() = runTest(dispatcher) {
        setZcashTransparentWallet()
        val viewModel = createViewModel()
        addressSearchFlow.value = ZcashAddressSearchState(checkedThrough = 520, target = null, checkedAt = null, found = 0)
        advanceUntilIdle()

        viewModel.onAddressSearchMoreChange("")
        viewModel.startAddressSearch()
        advanceUntilIdle()
        coVerify(exactly = 0) { addressSearch.start(any(), any()) }

        viewModel.onAddressSearchMoreChange("700")
        viewModel.startAddressSearch()
        advanceUntilIdle()
        coVerify(exactly = 1) { addressSearch.start(any(), 700) }
        verify(exactly = 1) { syncScheduler.wakeUp() }
    }

    @Test
    fun addressSearchUiState_notZcash_staysHidden() = runTest(dispatcher) {
        val viewModel = createViewModel()
        addressSearchFlow.value = ZcashAddressSearchState(checkedThrough = 520, target = null, checkedAt = null, found = 0)
        advanceUntilIdle()

        assertEquals(null, viewModel.addressSearchUiState)
    }

    private fun setZcashTransparentWallet() {
        val token = Token(
            coin = Coin(uid = "zcash", name = "Zcash", code = "ZEC"),
            blockchain = Blockchain(BlockchainType.Zcash, "Zcash", null),
            type = TokenType.AddressSpecTyped(TokenType.AddressSpecType.Unified),
            decimals = 8,
        )
        val account = Account(
            id = "zcash-account",
            name = "Zcash",
            type = AccountType.Mnemonic(emptyList(), "", MnemonicScheme.Standard),
            origin = AccountOrigin.Restored,
            level = 0,
        )
        testWallet = checkNotNull(WalletFactory(mockk(relaxed = true)).create(token, account, null))
        // The real formatter: it rejects Int, which a pass-through mock would hide.
        val formatter = NumberFormatter(mockk { every { currentLocale } returns Locale.US })
        every { numberFormatter.format(any(), 0, 0, any(), any()) } answers { formatter.format(firstArg(), 0, 0) }
    }

    private fun markSwapsByUidPrefix() {
        coEvery { transactionViewItemFactory.convertToViewItemCached(any(), any(), any()) } answers {
            val uid = firstArg<TransactionItem>().record.uid
            createMockTransactionViewItem(uid = uid, isSwap = uid.startsWith("swap-"))
        }
    }

    private fun mockMoneroAdapter(
        readiness: MutableStateFlow<MoneroSpendReadiness>,
    ) = mockk<ISendMoneroAdapter>(relaxed = true) {
        every { hardwareWallet } returns true
        every { spendReadiness } returns readiness
    }

    private fun setMoneroWallet() {
        val token = Token(
            coin = Coin(uid = "monero", name = "Monero", code = "XMR"),
            blockchain = Blockchain(BlockchainType.Monero, "Monero", null),
            type = TokenType.Native,
            decimals = 12,
        )
        val account = Account(
            id = "monero-account",
            name = "Monero",
            type = AccountType.Mnemonic(emptyList(), "", MnemonicScheme.Standard),
            origin = AccountOrigin.Created,
            level = 0,
        )
        testWallet = checkNotNull(
            WalletFactory(mockk(relaxed = true)).create(token, account, null)
        )
    }

    @Test
    fun historyRescan_unsupportedNetwork_isHidden() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()

        assertEquals(null, viewModel.uiState.historyRescan)
    }

    @Test
    fun historyRescan_readinessAndOfflineChange_rowFollows() = runTest(dispatcher) {
        val key = setRescannableWallet()
        val viewModel = createViewModel()
        assertEquals(HistoryRescanRowState.Available, viewModel.uiState.historyRescan?.row)

        rescanReadyFlow.value = false
        assertEquals(HistoryRescanRowState.AwaitingSync, viewModel.uiState.historyRescan?.row)

        pausedNetworksFlow.value = setOf(key)
        assertEquals(HistoryRescanRowState.Offline, viewModel.uiState.historyRescan?.row)
        assertEquals(null, viewModel.uiState.historyRescan?.card)
    }

    @Test
    fun historyRescan_running_showsProgressInRowAndCard() = runTest(dispatcher) {
        val key = setRescannableWallet()
        val viewModel = createViewModel()

        rescanStatesFlow.value = mapOf(key to HistoryRescanState.Running())

        val state = checkNotNull(viewModel.uiState.historyRescan)
        assertEquals(HistoryRescanRowState.Running, state.row)
        assertEquals(HistoryRescanCardState.Running, state.card)
    }

    @Test
    fun historyRescan_failed_retryIsEnabledOnlyWhenRescanCanStart() = runTest(dispatcher) {
        val key = setRescannableWallet()
        val viewModel = createViewModel()
        rescanStatesFlow.value = mapOf(key to HistoryRescanState.Failed)
        assertEquals(HistoryRescanCardState.Failed(retryEnabled = true), viewModel.uiState.historyRescan?.card)

        rescanReadyFlow.value = false
        assertEquals(HistoryRescanCardState.Failed(retryEnabled = false), viewModel.uiState.historyRescan?.card)

        rescanReadyFlow.value = true
        pausedNetworksFlow.value = setOf(key)
        assertEquals(HistoryRescanCardState.Failed(retryEnabled = false), viewModel.uiState.historyRescan?.card)
    }

    @Test
    fun historyRescan_completed_isReportedUntilShown() = runTest(dispatcher) {
        val key = setRescannableWallet()
        every { historyRescanManager.clearCompleted(key) } answers { rescanStatesFlow.value = emptyMap() }
        rescanStatesFlow.value = mapOf(key to HistoryRescanState.Completed)
        val viewModel = createViewModel()
        assertEquals(true, viewModel.uiState.historyRescan?.completed)

        viewModel.onRescanResultShown()

        assertEquals(false, viewModel.uiState.historyRescan?.completed)
    }

    @Test
    fun startHistoryRescan_startsTheWholeNetworkOfTheAccount() = runTest(dispatcher) {
        val key = setRescannableWallet()

        createViewModel().startHistoryRescan()

        verify(exactly = 1) { historyRescanManager.start(key) }
    }

    @Test
    fun excludedFromTotal_reflectsStorageFlow() = runTest(dispatcher) {
        val viewModel = createViewModel()
        assertEquals(false, viewModel.uiState.excludedFromTotal)

        excludedTokenQueryIdsFlow.value = setOf(testWallet.tokenQueryId)
        assertEquals(true, viewModel.uiState.excludedFromTotal)

        excludedTokenQueryIdsFlow.value = emptySet()
        assertEquals(false, viewModel.uiState.excludedFromTotal)
    }

    @Test
    fun setIncludedInTotalBalance_activeWallet_callsSetExcluded() = runTest(dispatcher) {
        val accountId = testWallet.account.id
        val tokenQueryId = testWallet.tokenQueryId
        val viewModel = createViewModel()

        viewModel.setIncludedInTotalBalance(included = false)
        coVerify(exactly = 1) {
            excludedFromTotalWalletStorage.setExcluded(accountId, tokenQueryId, true)
        }

        viewModel.setIncludedInTotalBalance(included = true)
        coVerify(exactly = 1) {
            excludedFromTotalWalletStorage.setExcluded(accountId, tokenQueryId, false)
        }
    }

    @Test
    fun setIncludedInTotalBalance_disabledWallet_doesNotWriteAndReconcilesState() = runTest(dispatcher) {
        activeWalletsFlow.value = emptyList()
        val viewModel = createViewModel()

        viewModel.setIncludedInTotalBalance(included = false)

        coVerify(exactly = 0) { excludedFromTotalWalletStorage.setExcluded(any(), any(), any()) }
        assertEquals(false, viewModel.uiState.excludedFromTotal)
    }

    @Test
    fun activeWalletsFlow_removesWallet_updatesIsWalletActiveToFalse() = runTest(dispatcher) {
        val viewModel = createViewModel()
        assertEquals(true, viewModel.uiState.isWalletActive)

        activeWalletsFlow.value = emptyList()
        assertEquals(false, viewModel.uiState.isWalletActive)

        activeWalletsFlow.value = listOf(testWallet)
        assertEquals(true, viewModel.uiState.isWalletActive)
    }

    @Test
    fun setIncludedInTotalBalance_rapidToggleWhileFirstWriteSuspends_preservesRequestOrder() =
        runTest(dispatcher) {
            val firstEntered = CompletableDeferred<Unit>()
            val releaseFirst = CompletableDeferred<Unit>()
            val secondEntered = CompletableDeferred<Unit>()
            val releaseSecond = CompletableDeferred<Unit>()
            val writeOrder = mutableListOf<Boolean>()
            coEvery { excludedFromTotalWalletStorage.setExcluded(any(), any(), any()) } coAnswers {
                val excluded = thirdArg<Boolean>()
                writeOrder += excluded
                if (excluded) {
                    firstEntered.complete(Unit)
                    releaseFirst.await()
                    excludedTokenQueryIdsFlow.value = setOf(testWallet.tokenQueryId)
                } else {
                    secondEntered.complete(Unit)
                    releaseSecond.await()
                    excludedTokenQueryIdsFlow.value = emptySet()
                }
                true
            }
            val viewModel = createViewModel()

            viewModel.setIncludedInTotalBalance(included = false)
            firstEntered.await()
            viewModel.setIncludedInTotalBalance(included = true)

            assertEquals(listOf(true), writeOrder)
            assertEquals(false, viewModel.uiState.excludedFromTotal)

            releaseFirst.complete(Unit)
            secondEntered.await()

            assertEquals(listOf(true, false), writeOrder)
            assertEquals(false, viewModel.uiState.excludedFromTotal)

            releaseSecond.complete(Unit)
            advanceUntilIdle()

            assertEquals(listOf(true, false), writeOrder)
            assertEquals(false, viewModel.uiState.excludedFromTotal)
        }

    @Test
    fun setIncludedInTotalBalance_storageReturnsFalseOrThrows_revertsAndAllowsRetry() = runTest(dispatcher) {
        val accountId = testWallet.account.id
        val tokenQueryId = testWallet.tokenQueryId
        val viewModel = createViewModel()
        coEvery { excludedFromTotalWalletStorage.setExcluded(any(), any(), any()) } returns false

        viewModel.setIncludedInTotalBalance(included = false)
        assertEquals(false, viewModel.uiState.excludedFromTotal)

        coEvery { excludedFromTotalWalletStorage.setExcluded(any(), any(), any()) } throws IOException("disk full")

        viewModel.setIncludedInTotalBalance(included = false)
        assertEquals(false, viewModel.uiState.excludedFromTotal)

        coEvery { excludedFromTotalWalletStorage.setExcluded(any(), any(), any()) } coAnswers {
            excludedTokenQueryIdsFlow.value = setOf(tokenQueryId)
            true
        }

        viewModel.setIncludedInTotalBalance(included = false)
        coVerify(exactly = 3) {
            excludedFromTotalWalletStorage.setExcluded(accountId, tokenQueryId, true)
        }
        assertEquals(true, viewModel.uiState.excludedFromTotal)
    }

    @Test
    fun updateBalanceViewItem_whenExcludedFromTotal_stillFeedsTokenTotalBalance() = runTest(dispatcher) {
        every {
            balanceViewItemFactory.viewItem(any(), any(), any(), any(), any(), any(), any())
        } returns createBalanceViewItem()
        excludedTokenQueryIdsFlow.value = setOf(testWallet.tokenQueryId)
        val viewModel = createViewModel()

        balanceItemFlow.value = createBalanceItem(balance = BigDecimal("2.5"))

        assertEquals(true, viewModel.uiState.excludedFromTotal)
        verify {
            totalBalance.setTotalServiceItems(match { it?.size == 1 && it[0].value == BigDecimal("2.5") })
        }
    }

    private fun setRescannableWallet(): OfflineKey {
        testWallet = createTestWallet(blockchainType = BlockchainType.Stellar, blockchainName = "Stellar")
        return OfflineKey(testWallet.account.id, BlockchainType.Stellar)
    }

    private fun createViewModel(
        factory: TransactionViewItemFactory = transactionViewItemFactory,
    ): TokenBalanceViewModel = TokenBalanceViewModel(
        totalBalance = totalBalance,
        wallet = testWallet,
        balanceService = balanceService,
        balanceViewItemFactory = balanceViewItemFactory,
        transactionsService = transactionsService,
        transactionViewItem2Factory = factory,
        balanceHiddenManager = balanceHiddenManager,
        connectivityManager = connectivityManager,
        accountManager = accountManager,
        transactionHiddenManager = transactionHiddenManager,
        premiumSettings = premiumSettings,
        amlStatusManager = amlStatusManager,
        marketFavoritesManager = marketFavoritesManager,
        stackingManager = stackingManager,
        priceManager = priceManager,
        balanceSettings = localStorage,
        transactionSettings = localStorage,
        networkSettings = localStorage,
        numberFormatter = numberFormatter,
        contactsRepository = contactsRepository,
        offlineModeManager = offlineModeManager,
        historyRescanManager = historyRescanManager,
        excludedFromTotalWalletStorage = excludedFromTotalWalletStorage,
        walletManager = walletManager,
        dispatcherProvider = mockk { every { io } returns dispatcher },
    )

    private fun createHiddenState(
        hidden: Boolean,
        level: TransactionDisplayLevel = TransactionDisplayLevel.LAST_2_TRANSACTIONS
    ) = TransactionHiddenState(
        transactionHidden = hidden,
        transactionHideEnabled = true,
        transactionDisplayLevel = level,
        transactionAutoHidePinExists = false
    )

    private fun createTestWallet(
        account: Account = createAccount(),
        coin: Coin = Coin(uid = "test-coin", name = "Test Coin", code = "TEST"),
        blockchainType: BlockchainType = BlockchainType.Bitcoin,
        blockchainName: String = "Bitcoin",
        tokenType: TokenType = TokenType.Native,
    ): Wallet {
        val testToken = Token(
            coin = coin,
            blockchain = Blockchain(
                type = blockchainType,
                name = blockchainName,
                eip3091url = null
            ),
            type = tokenType,
            decimals = 8
        )
        return mockk<Wallet>(relaxed = true) {
            every { this@mockk.coin } returns coin
            every { this@mockk.account } returns account
            every { tokenQueryId } returns testToken.tokenQuery.id
            // Last: the getters stubbed above read the token and would leave a mock in its place.
            every { this@mockk.token } returns testToken
        }
    }

    private fun createAccount(
        isWatchAccount: Boolean = false,
        supportsBackup: Boolean = true,
        hasAnyBackup: Boolean = true,
        type: AccountType? = null,
    ) = mockk<Account>(relaxed = true) {
        every { this@mockk.isWatchAccount } returns isWatchAccount
        every { this@mockk.supportsBackup } returns supportsBackup
        every { this@mockk.hasAnyBackup } returns hasAnyBackup
        if (type != null) {
            every { this@mockk.type } returns type
        }
    }

    private fun createTransactionItem(uid: String): TransactionItem {
        val record = mockk<TransactionRecord>(relaxed = true) {
            every { this@mockk.uid } returns uid
            every { timestamp } returns 0L
        }

        return TransactionItem(
            record = record,
            currencyValue = null,
            lastBlockInfo = null
        )
    }

    private fun createMockTransactionViewItem(
        uid: String,
        swapTransactionId: String? = null,
        isSwap: Boolean = swapTransactionId != null,
    ) = mockk<TransactionViewItem>(relaxed = true) {
        every { this@mockk.uid } returns uid
        every { formattedDate } returns "DATE"
        every { this@mockk.isSwap } returns isSwap
        every { changeNowTransactionId } returns swapTransactionId
    }

    private fun createBalanceViewItem(
        secondaryValue: DeemedValue<String> = DeemedValue("", dimmed = false, visible = true),
        swapVisible: Boolean = false,
        failedIconVisible: Boolean = false,
    ) = BalanceViewItem(
        wallet = testWallet,
        primaryValue = DeemedValue("1.5 TEST", dimmed = false, visible = true),
        exchangeValue = DeemedValue("", dimmed = false, visible = false),
        secondaryValue = secondaryValue,
        lockedValues = emptyList(),
        sendAvailability = OperationAvailability.Unavailable,
        syncingProgress = SyncingProgress(null, null),
        syncingTextValue = null,
        syncedUntilTextValue = null,
        failedIconVisible = failedIconVisible,
        coinIconVisible = true,
        badge = null,
        swapVisible = swapVisible,
        swapAvailability = OperationAvailability.Unavailable,
        errorMessage = null,
        isWatchAccount = false,
        warning = null
    )

    private fun createPirateCashWallet() =
        createBscWallet(
            Coin(uid = "pirate-cash", name = "PirateCash", code = "PIRATE"),
            PirateContracts.PIRATE_CONTRACT,
            18,
        )

    private fun createWDashWallet() =
        createBscWallet(Coin(uid = "dash", name = "Dash", code = "DASH"), PirateContracts.WDASH_CONTRACT, 8)

    private fun createBscWallet(coin: Coin, contract: String, decimals: Int): Wallet {
        val token = Token(
            coin = coin,
            blockchain = Blockchain(
                type = BlockchainType.BinanceSmartChain,
                name = "BNB Smart Chain",
                eip3091url = null
            ),
            type = TokenType.Eip20(contract),
            decimals = decimals
        )
        val account = mockk<Account>(relaxed = true)
        val walletFactory = WalletFactory(mockk(relaxed = true))
        return checkNotNull(walletFactory.create(token, account, null))
    }

    private fun createBep20Wallet(): Wallet {
        val coin = Coin(uid = "test-bep20", name = "TestBep20", code = "TBEP")
        val token = Token(
            coin = coin,
            blockchain = Blockchain(
                type = BlockchainType.BinanceSmartChain,
                name = "BNB Smart Chain",
                eip3091url = null
            ),
            type = TokenType.Eip20("0x1234567890abcdef1234567890abcdef12345678"),
            decimals = 18
        )
        return createWallet(token)
    }

    private fun createUsdcWallet(blockchain: Blockchain): Wallet {
        val token = Token(
            coin = Coin(uid = "usd-coin", name = "USD Coin", code = "USDC"),
            blockchain = blockchain,
            type = TokenType.Eip20("0xaf88d065e77c8cc2239327c5edb3a432268e5831"),
            decimals = 6
        )
        return createWallet(token)
    }

    private fun createTrc20Wallet(): Wallet {
        val usdtCoin = Coin(uid = "tether", name = "Tether", code = "USDT")
        val usdtToken = Token(
            coin = usdtCoin,
            blockchain = Blockchain(
                type = BlockchainType.Tron,
                name = "TRON",
                eip3091url = null
            ),
            type = TokenType.Eip20("TR7NHqjeKQxGTCi8q8ZY4pL8otSzgjLj6t"),
            decimals = 6
        )
        return createWallet(usdtToken)
    }

    private fun createWallet(token: Token): Wallet {
        val account = mockk<Account>(relaxed = true)
        val walletFactory = WalletFactory(mockk(relaxed = true))
        return checkNotNull(walletFactory.create(token, account, null))
    }

    private fun createBalanceItem(
        balance: BigDecimal = BigDecimal("1.5"),
        wallet: Wallet = testWallet,
        state: AdapterState = AdapterState.Synced,
        balanceData: BalanceData = BalanceData(available = balance)
    ) = BalanceItem(
        wallet = wallet,
        balanceData = balanceData,
        state = state,
        sendAllowed = true,
        coinPrice = null
    )

    private fun offlineKey() = OfflineKey(testWallet.account.id, testWallet.token.blockchainType)

    private fun offlineBlockchain(lastSyncedAt: Long? = null, enabledAt: Long? = null) = OfflineBlockchain(
        accountId = testWallet.account.id,
        blockchainType = testWallet.token.blockchainType,
        offline = true,
        enabledAt = enabledAt,
        lastSyncedAt = lastSyncedAt,
    )

    // endregion

    private companion object {
        const val OFFLINE_SINCE = 1_700_000_000_000L
        const val SHIELDING_TX_HASH = "a1b2c3"
        val SHIELDING_TARGET = ZcashAdapter.ShieldingTarget(address = "zs1shielded", amount = 100_000L)
        val SHIELDING_QUOTE = ZcashAdapter.ShieldingQuote(
            target = SHIELDING_TARGET,
            fee = 30_000L,
            coins = 3,
            prepared = PreparedTransaction(byteArrayOf(1)),
        )
        const val ZCASH_SDK_EXTENSIONS = "cash.p.zcash.ZcashSdkKt"
        const val UFVK = "uview1qunifiedviewingkey"

        private val zcashAccountKey =
            HDKeychain(ByteArray(64) { (it + 1).toByte() }, Curve.Secp256K1)
                .getKeyByPath("m/44'/0'/0'")

        val ACCOUNT_XPRV: String =
            HDExtendedKey(zcashAccountKey, HDExtendedKeyVersion.xprv).serializePrivate()
        val ACCOUNT_XPUB: String =
            HDExtendedKey(zcashAccountKey, HDExtendedKeyVersion.xprv).serializePublic()
    }
}

private interface WalletSettings : BalanceSettingsStorage, TransactionSettingsStorage, NetworkSettingsStorage
