package cash.p.terminal.modules.transactionInfo

import cash.p.beam.BeamTransactionStatus
import cash.p.terminal.core.ITransactionsAdapter
import cash.p.terminal.core.RebroadcastOutcome
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.RescannedRecord
import cash.p.terminal.core.TransactionDeliveryInfo
import cash.p.terminal.core.TransactionDeliveryInfo.Stage
import cash.p.terminal.core.TransactionExplorerData
import cash.p.terminal.core.TransactionRescanAdapter
import cash.p.terminal.core.adapters.BitcoinBaseAdapter
import cash.p.terminal.core.adapters.TonTransactionsAdapter
import cash.p.terminal.core.managers.AmlStatusManager
import cash.p.terminal.core.managers.OfflineKey
import cash.p.terminal.core.managers.OfflineModeManager
import cash.p.terminal.core.managers.PendingTransactionMatcher
import cash.p.terminal.core.managers.PoisonAddressManager
import cash.p.terminal.core.storage.SwapProviderTransactionsStorage
import cash.p.terminal.core.usecase.UpdateSwapProviderTransactionsStatusUseCase
import cash.p.terminal.entities.LastBlockInfo
import cash.p.terminal.entities.SwapProviderTransaction
import cash.p.terminal.entities.TransactionValue
import cash.p.terminal.entities.transactionrecords.PendingTransactionRecord
import cash.p.terminal.entities.transactionrecords.TransactionRecord
import cash.p.terminal.entities.transactionrecords.TransactionRecordType
import cash.p.terminal.entities.transactionrecords.bitcoin.BitcoinTransactionRecord
import cash.p.terminal.entities.transactionrecords.evm.EvmTransactionRecord
import cash.p.terminal.entities.transactionrecords.monero.MoneroTransactionRecord
import cash.p.terminal.entities.transactionrecords.beam.BeamTransactionRecord
import cash.p.terminal.entities.transactionrecords.thorchain.ThorchainTransactionRecord
import cash.p.terminal.entities.transactionrecords.ton.TonTransactionRecord
import cash.p.terminal.modules.transactions.FilterTransactionType
import cash.p.terminal.modules.transactions.TransactionStatus
import cash.p.terminal.modules.transactions.beamHistoryRecord
import cash.p.terminal.modules.transactions.poison_status.PoisonStatus
import cash.p.terminal.network.changenow.domain.entity.TransactionStatusEnum
import cash.p.terminal.modules.swapprogress.SupportContact
import cash.p.terminal.modules.swapprogress.SwapProgressSummary
import cash.p.terminal.network.swaprepository.SwapProvider
import cash.p.terminal.network.unstoppable.domain.entity.UnstoppableProviderContacts
import cash.p.terminal.network.unstoppable.domain.entity.UnstoppableProviderInfo
import cash.p.terminal.network.unstoppable.domain.entity.UnstoppableTrack
import cash.p.terminal.network.unstoppable.domain.entity.UnstoppableTrackLeg
import cash.p.terminal.network.unstoppable.domain.repository.UnstoppableRepository
import cash.p.terminal.ui_compose.ColorName
import cash.p.terminal.ui_compose.ColoredValue
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.transaction.TransactionSource
import cash.p.terminal.wallet.managers.IBalanceHiddenManager
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.thorchainkit.models.Transaction
import io.horizontalsystems.tonkit.models.Event
import io.mockk.clearMocks
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import io.mockk.unmockkAll
import io.mockk.verify
import io.reactivex.BackpressureStrategy
import io.reactivex.subjects.PublishSubject
import junit.framework.TestCase.assertEquals
import junit.framework.TestCase.assertFalse
import junit.framework.TestCase.assertNotNull
import junit.framework.TestCase.assertNull
import junit.framework.TestCase.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.assertSame
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.koin.test.KoinTest
import org.koin.test.KoinTestRule
import java.math.BigDecimal
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class TransactionInfoServiceTest : KoinTest {

    private val dispatcher = UnconfinedTestDispatcher()

    private val adapter = mockk<ITransactionsAdapter>(relaxed = true)
    private val marketKit = mockk<MarketKitWrapper>(relaxed = true)
    private val currencyManager = mockk<CurrencyManager>(relaxed = true)
    private val updateSwapProviderTransactionsStatusUseCase =
        mockk<UpdateSwapProviderTransactionsStatusUseCase>(relaxed = true)
    private val swapProviderTransactionsStorage =
        mockk<SwapProviderTransactionsStorage>(relaxed = true)
    private val unstoppableRepository = mockk<UnstoppableRepository>(relaxed = true)
    private val trackFlow = MutableStateFlow<UnstoppableTrack?>(null)
    private val transactionRecord = mockk<TransactionRecord>(relaxed = true)
    private val balanceHiddenManager = mockk<IBalanceHiddenManager>(relaxUnitFun = true)
    private val pendingTransactionMatcher = spyk(PendingTransactionMatcher())
    private val amlStatusManager = mockk<AmlStatusManager>(relaxed = true)
    private val poisonAddressManager = mockk<PoisonAddressManager>(relaxed = true)
    private val pausedNetworks = MutableStateFlow<Set<OfflineKey>>(emptySet())
    private val offlineModeManager = mockk<OfflineModeManager> {
        every { effectiveFlow } returns pausedNetworks
        every { isNetworkPaused(any<OfflineKey>()) } answers { firstArg<OfflineKey>() in pausedNetworks.value }
    }
    private lateinit var dispatcherProvider: DispatcherProvider

    private val lastBlockSubject = PublishSubject.create<Unit>()

    @get:Rule
    val koinRule = KoinTestRule.create {
        modules(
            module {
                single<IBalanceHiddenManager> { balanceHiddenManager }
                single { pendingTransactionMatcher }
                single { amlStatusManager }
                single { poisonAddressManager }
                single { offlineModeManager }
            }
        )
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        dispatcherProvider = TestDispatcherProvider(dispatcher, CoroutineScope(dispatcher))

        every { transactionRecord.uid } returns "tx-uid-1"
        every { transactionRecord.transactionHash } returns "0xabc"
        every { transactionRecord.timestamp } returns 1000L
        stubTransactionsAdapter(adapter)
        every { swapProviderTransactionsStorage.observeByDate(any()) } returns emptyFlow()
        every { unstoppableRepository.observeTrack(any()) } returns trackFlow
        val hiddenFlow = MutableStateFlow(false)
        every { balanceHiddenManager.transactionInfoHiddenFlow(any()) } returns hiddenFlow
        every { balanceHiddenManager.transactionInfoHiddenFlow(any(), any()) } returns hiddenFlow
        every { balanceHiddenManager.transactionInfoHiddenFlowForWallet(any(), any()) } returns hiddenFlow
        every { balanceHiddenManager.isTransactionInfoHidden(any()) } returns false
        every { balanceHiddenManager.isTransactionInfoHidden(any(), any()) } returns false
        every { balanceHiddenManager.isTransactionInfoHiddenForWallet(any(), any()) } returns false
        every { balanceHiddenManager.balanceHidden } returns false
        every { amlStatusManager.statusUpdates } returns MutableSharedFlow()
        coEvery { poisonAddressManager.getPoisonStatus(any()) } returns PoisonStatus.BLOCKCHAIN
    }

    private fun stubTransactionsAdapter(adapter: ITransactionsAdapter) {
        every { adapter.explorerTitle } returns "Explorer"
        every { adapter.getTransactionUrl(any()) } returns "https://explorer.com/tx/0xabc"
        every {
            adapter.getTransactionExplorerData(any())
        } returns listOf(TransactionExplorerData("Explorer", "https://explorer.com/tx/0xabc"))
        every { adapter.lastBlockInfo } returns null
        every { adapter.lastBlockUpdatedFlowable } returns lastBlockSubject.toFlowable(
            BackpressureStrategy.LATEST
        )
        every {
            adapter.getTransactionRecordsFlow(any(), any(), any())
        } returns MutableStateFlow(emptyList())
        every { adapter.getTransactionsReloadSignalFlow() } returns emptyFlow()
    }

    @After
    fun tearDown() {
        stopKoin()
        Dispatchers.resetMain()
        unmockkAll()
    }

    private fun createFinishedSwapTransaction(transactionId: String = "cn-tx-1") =
        SwapProviderTransaction(
            date = 1000L,
            outgoingRecordUid = "tx-uid-1",
            transactionId = transactionId,
            status = TransactionStatusEnum.FINISHED.name.lowercase(),
            provider = SwapProvider.CHANGENOW,
            coinUidIn = "bitcoin",
            blockchainTypeIn = "bitcoin",
            amountIn = BigDecimal("0.1"),
            addressIn = "addr-in",
            coinUidOut = "ethereum",
            blockchainTypeOut = "ethereum",
            amountOut = BigDecimal("1.5"),
            addressOut = "addr-out",
            accountId = "test-account",
        )

    private fun createService(
        initialTransactionRecord: TransactionRecord = transactionRecord,
        userSwapTransactionId: String? = null,
        adapter: ITransactionsAdapter = this.adapter,
        offlineStatus: ColoredValue? = null,
    ) = TransactionInfoService(
        initialTransactionRecord = initialTransactionRecord,
        userSwapTransactionId = userSwapTransactionId,
        walletUid = "wallet-1",
        adapter = adapter,
        marketKit = marketKit,
        currencyManager = currencyManager,
        updateSwapProviderTransactionsStatusUseCase = updateSwapProviderTransactionsStatusUseCase,
        swapProviderTransactionsStorage = swapProviderTransactionsStorage,
        unstoppableRepository = unstoppableRepository,
        dispatcherProvider = dispatcherProvider,
        transactionStatusUrl = null,
        offlineStatus = offlineStatus,
    )

    @Test
    fun adapterUpdate_completedBeamReorg_emitsRegisteringRecord() = runTest(dispatcher) {
        assertBeamUpdateEmitted(
            initial = beamHistoryRecord(),
            updated = beamHistoryRecord(status = BeamTransactionStatus.Registering),
        )
    }

    @Test
    fun adapterUpdate_sameFailedBeamUid_emitsChangedFailureReason() = runTest(dispatcher) {
        assertBeamUpdateEmitted(
            initial = beamHistoryRecord(status = BeamTransactionStatus.Failed, failureReason = "old failure"),
            updated = beamHistoryRecord(status = BeamTransactionStatus.Failed, failureReason = "new failure"),
        )
    }

    private suspend fun TestScope.assertBeamUpdateEmitted(
        initial: BeamTransactionRecord,
        updated: BeamTransactionRecord,
    ) {
        val updates = MutableSharedFlow<List<TransactionRecord>>()
        every { adapter.getTransactionRecordsFlow(any(), any(), any()) } returns updates
        val service = createService(initialTransactionRecord = initial)
        val emissions = mutableListOf<TransactionInfoItem>()
        backgroundScope.launch { service.transactionInfoItemFlow.collect { emissions.add(it) } }
        backgroundScope.launch { service.start() }
        advanceUntilIdle()
        val initialCount = emissions.size
        assertSame(initial, emissions.last().record)
        assertEquals(initial.uid, updated.uid)

        updates.emit(listOf(updated))
        advanceUntilIdle()

        assertEquals(initialCount + 1, emissions.size)
        assertSame(updated, emissions.last().record)
        assertSame(updated, service.transactionRecord)
        assertSame(updated, service.transactionInfoItemFlow.first().record)
    }

    @Test
    fun rescan_recordChanged_showsTheNewRecordAndItsRates() = runTest(dispatcher) {
        val rescanAdapter = rescanAdapter()
        coEvery { rescanAdapter.rescanTransaction(any()) } returns
            RescannedRecord(beamHistoryRecord(status = BeamTransactionStatus.Registering), changed = true)
        coEvery { marketKit.coinHistoricalPriceSingle(any(), any(), any()) } returns BigDecimal.TEN
        val service = createService(beamHistoryRecord(), adapter = rescanAdapter)

        val result = service.rescan()
        service.fetchRates()

        assertEquals(TransactionRescanResult.Updated, result)
        val item = service.transactionInfoItem
        assertEquals(BeamTransactionStatus.Registering, (item.record as BeamTransactionRecord).sdkStatus)
        assertEquals(1L, item.recordRevision)
        assertEquals(true, item.rates.isNotEmpty())
    }

    @Test
    fun fetchRates_laterRequestReturnsNothing_keepsTheRatesAlreadyShown() = runTest(dispatcher) {
        coEvery {
            marketKit.coinHistoricalPriceSingle(any(), any(), any())
        } returns BigDecimal.TEN andThenThrows Exception("offline")
        val service = createService(beamHistoryRecord())

        service.fetchRates()
        val shownRates = service.transactionInfoItem.rates
        service.fetchRates()

        assertEquals(true, shownRates.isNotEmpty())
        assertEquals(shownRates, service.transactionInfoItem.rates)
    }

    @Test
    fun rescan_recordUnchanged_reportsUnchanged() = runTest(dispatcher) {
        val rescanAdapter = rescanAdapter()
        coEvery { rescanAdapter.rescanTransaction(any()) } returns RescannedRecord(transactionRecord, changed = false)

        assertEquals(TransactionRescanResult.Unchanged, createService(adapter = rescanAdapter).rescan())
    }

    @Test
    fun rescan_recordNotStoredByTheKit_reportsFailure() = runTest(dispatcher) {
        val rescanAdapter = rescanAdapter()
        coEvery { rescanAdapter.rescanTransaction(any()) } returns null

        assertEquals(TransactionRescanResult.Failed, createService(adapter = rescanAdapter).rescan())
    }

    @Test
    fun rescan_kitThrowsNonException_reportsFailureAndKeepsTheRecord() = runTest(dispatcher) {
        val rescanAdapter = rescanAdapter()
        coEvery { rescanAdapter.rescanTransaction(any()) } throws object : Throwable("node error") {}
        val service = createService(adapter = rescanAdapter)

        assertEquals(TransactionRescanResult.Failed, service.rescan())
        assertSame(transactionRecord, service.transactionRecord)
    }

    @Test
    fun rescan_networkWentOffline_failsWithoutCallingTheKit() = runTest(dispatcher) {
        val rescanAdapter = rescanAdapter()
        val service = createService(beamHistoryRecord(), adapter = rescanAdapter)
        pausedNetworks.value = setOf(networkKey(service))

        assertEquals(TransactionRescanResult.Failed, service.rescan())
        coVerify(exactly = 0) { rescanAdapter.rescanTransaction(any()) }
    }

    @Test
    fun rescanState_unsupportedNetwork_isNull() = runTest(dispatcher) {
        assertNull(createService().transactionInfoItem.rescanState)
    }

    @Test
    fun rescanState_networkPausedAndResumed_followsOfflineMode() = runTest(dispatcher) {
        val service = createService(beamHistoryRecord(), adapter = rescanAdapter())
        backgroundScope.launch { service.start() }
        advanceUntilIdle()
        assertEquals(TransactionRescanState.Available, service.transactionInfoItem.rescanState)

        pausedNetworks.value = setOf(networkKey(service))
        advanceUntilIdle()
        assertEquals(TransactionRescanState.Offline, service.transactionInfoItem.rescanState)

        pausedNetworks.value = emptySet()
        advanceUntilIdle()
        assertEquals(TransactionRescanState.Available, service.transactionInfoItem.rescanState)
    }

    @Test
    fun rescanState_recordGetsConfirmed_becomesAvailable() = runTest(dispatcher) {
        val unconfirmed = beamHistoryRecord(status = BeamTransactionStatus.Registering)
        val confirmed = beamHistoryRecord()
        val rescanAdapter = rescanAdapter()
        every { rescanAdapter.canRescan(any()) } answers { firstArg<TransactionRecord>() === confirmed }
        val service = createService(unconfirmed, adapter = rescanAdapter)
        assertEquals(TransactionRescanState.AwaitingConfirmation, service.transactionInfoItem.rescanState)

        service.updateRecord(confirmed)

        assertEquals(TransactionRescanState.Available, service.transactionInfoItem.rescanState)
    }

    @Test
    fun rescanState_failedRecordThatCannotBeRescanned_isNull() = runTest(dispatcher) {
        val rescanAdapter = rescanAdapter()
        every { rescanAdapter.canRescan(any()) } returns false

        val service = createService(beamHistoryRecord(status = BeamTransactionStatus.Failed), adapter = rescanAdapter)

        assertNull(service.transactionInfoItem.rescanState)
    }

    private interface RescanningTransactionsAdapter : ITransactionsAdapter, TransactionRescanAdapter

    private fun rescanAdapter() = mockk<RescanningTransactionsAdapter>(relaxed = true) {
        every { canRescan(any()) } returns true
        every { lastBlockUpdatedFlowable } returns lastBlockSubject.toFlowable(BackpressureStrategy.LATEST)
    }

    private fun networkKey(service: TransactionInfoService) =
        OfflineKey(service.source.account.id, service.source.blockchain.type)

    @Test
    fun start_anyRecord_requestsMissingDetailsOnce() = runTest(dispatcher) {
        val service = createService()
        backgroundScope.launch { service.start() }
        advanceUntilIdle()

        coVerify(exactly = 1) { adapter.fetchMissingDetails(transactionRecord) }
    }

    @Test
    fun adapterUpdate_reEmitted_requestsMissingDetailsForUpdatedRecord() = runTest(dispatcher) {
        val updates = MutableSharedFlow<List<TransactionRecord>>()
        every { adapter.getTransactionRecordsFlow(any(), any(), any()) } returns updates
        val initial = beamHistoryRecord()
        val updated = beamHistoryRecord(status = BeamTransactionStatus.Registering)
        val service = createService(initialTransactionRecord = initial)
        backgroundScope.launch { service.start() }
        advanceUntilIdle()

        updates.emit(listOf(updated))
        advanceUntilIdle()

        coVerify(exactly = 1) { adapter.fetchMissingDetails(match { it === updated }) }
    }

    @Test
    fun start_nonSwapTransaction_externalStatusIsNull() = runTest(dispatcher) {
        val service = createService(userSwapTransactionId = null)
        backgroundScope.launch { service.start() }
        advanceUntilIdle()

        val item = service.transactionInfoItemFlow.first()
        assertEquals(null, item.externalStatus)
    }

    @Test
    fun transactionInfoItem_multipleExplorerData_preserved() {
        val explorerData = listOf(
            TransactionExplorerData("blockchair.com", "https://blockchair.com/litecoin/transaction/hash"),
            TransactionExplorerData("mwebexplorer.com", "https://www.mwebexplorer.com/blocks/block/900")
        )
        every { adapter.getTransactionExplorerData(transactionRecord) } returns explorerData

        val service = createService(userSwapTransactionId = null)

        assertEquals(
            explorerData.map { TransactionInfoModule.ExplorerData(it.title, it.url) },
            service.transactionInfoItem.explorerData
        )
    }

    @Test
    fun start_createdTransaction_firstEmissionHasComputedPoisonStatus() = runTest(dispatcher) {
        coEvery { poisonAddressManager.getPoisonStatus(transactionRecord) } returns PoisonStatus.CREATED
        val service = createService(userSwapTransactionId = null)
        val firstItem = async { service.transactionInfoItemFlow.first() }

        backgroundScope.launch { service.start() }
        advanceUntilIdle()

        assertEquals(PoisonStatus.CREATED, firstItem.await().poisonStatus)
    }

    @Test
    fun start_completedSwap_firstEmissionHasCompletedStatus() = runTest(dispatcher) {
        val swap = createFinishedSwapTransaction()
        coEvery { swapProviderTransactionsStorage.getTransaction("cn-tx-1") } returns swap
        coEvery {
            updateSwapProviderTransactionsStatusUseCase.updateTransactionStatusByDate(1000L)
        } returns TransactionStatusEnum.FINISHED

        val service = createService(userSwapTransactionId = "cn-tx-1")
        backgroundScope.launch { service.start() }
        advanceUntilIdle()

        val item = service.transactionInfoItemFlow.first()
        assertEquals(TransactionStatus.Completed, item.externalStatus)
    }

    @Test
    fun start_storedZeroAmountOutRealAndRefreshFails_emitsNullSwapAmountOutReal() = runTest(dispatcher) {
        val swap = createFinishedSwapTransaction().copy(
            status = TransactionStatusEnum.EXCHANGING.name.lowercase(),
            amountOutReal = BigDecimal.ZERO,
        )
        coEvery { swapProviderTransactionsStorage.getTransaction("cn-tx-1") } returns swap
        coEvery {
            updateSwapProviderTransactionsStatusUseCase.updateTransactionStatusByDate(1000L)
        } returns null

        val service = createService(userSwapTransactionId = "cn-tx-1")
        backgroundScope.launch { service.start() }
        advanceUntilIdle()

        assertNull(service.transactionInfoItemFlow.first().swapAmountOutReal)
    }

    @Test
    fun start_fixedRateSwapInProgress_rebuildsThePageOnceWhenItBecomesDelayed() = runTest(dispatcher) {
        val swap = createFinishedSwapTransaction().copy(
            date = (Clock.System.now() - 29.minutes).toEpochMilliseconds(),
            status = TransactionStatusEnum.WAITING.name.lowercase(),
            providerExternalId = "external-1",
            fixedRate = true,
        )
        coEvery { swapProviderTransactionsStorage.getTransaction("cn-tx-1") } returns swap
        coEvery {
            updateSwapProviderTransactionsStatusUseCase.updateTransactionStatusByDate(any())
        } returns TransactionStatusEnum.WAITING
        val service = createService(userSwapTransactionId = "cn-tx-1")
        val emissions = mutableListOf<TransactionInfoItem>()
        backgroundScope.launch { service.transactionInfoItemFlow.collect { emissions.add(it) } }
        backgroundScope.launch { service.start() }
        runCurrent()
        val emittedOnStart = emissions.size
        assertEquals("external-1", emissions.last().swapExternalId)

        advanceTimeBy(50.seconds)
        assertEquals(emittedOnStart, emissions.size)
        advanceTimeBy(20.seconds)
        assertEquals(emittedOnStart + 1, emissions.size)
    }

    @Test
    fun start_completedSwap_firstEmissionIncludesSwapAmounts() = runTest(dispatcher) {
        val swap = createFinishedSwapTransaction()
        coEvery { swapProviderTransactionsStorage.getTransaction("cn-tx-1") } returns swap
        coEvery {
            updateSwapProviderTransactionsStatusUseCase.updateTransactionStatusByDate(1000L)
        } returns TransactionStatusEnum.FINISHED

        val service = createService(userSwapTransactionId = "cn-tx-1")
        backgroundScope.launch { service.start() }
        advanceUntilIdle()

        val item = service.transactionInfoItemFlow.first()
        assertEquals(BigDecimal("0.1"), item.swapAmountIn)
        assertEquals(BigDecimal("1.5"), item.swapAmountOut)
        assertEquals(SwapProvider.CHANGENOW, item.swapProvider)
        assertEquals(TransactionStatus.Completed, item.externalStatus)
    }

    @Test
    fun start_payCoreSwapWithRubSide_firstEmissionHasRubCoinCode() = runTest(dispatcher) {
        val swap = createFinishedSwapTransaction().copy(provider = SwapProvider.PAYCORE, coinUidIn = "rub")
        coEvery { swapProviderTransactionsStorage.getTransaction("cn-tx-1") } returns swap
        coEvery {
            updateSwapProviderTransactionsStatusUseCase.updateTransactionStatusByDate(1000L)
        } returns TransactionStatusEnum.FINISHED

        val service = createService(userSwapTransactionId = "cn-tx-1")
        backgroundScope.launch { service.start() }
        advanceUntilIdle()

        val item = service.transactionInfoItemFlow.first()
        assertEquals("RUB", item.swapCoinCodeIn)
        assertEquals(SwapProvider.PAYCORE, item.swapProvider)
    }

    @Test
    fun start_unstoppableSwap_itemCarriesSwapDate() = runTest(dispatcher) {
        val service = startedUnstoppableService()

        assertEquals(1000L, service.transactionInfoItemFlow.first().swapDate)
    }

    @Test
    fun start_unstoppableSwapTrackEmitted_updatesSwapProgress() = runTest(dispatcher) {
        val service = startedUnstoppableService()
        assertEquals(null, service.transactionInfoItemFlow.first().swapProgress)

        trackFlow.value = track(UnstoppableTrackLeg.Status.Completed, UnstoppableTrackLeg.Status.InProgress)
        advanceUntilIdle()

        assertEquals(
            SwapProgressSummary(currentStep = 2, totalSteps = 2, allCompleted = false),
            service.transactionInfoItemFlow.first().swapProgress,
        )
    }

    @Test
    fun start_unstoppableSwap_contactsMatchedBySubProviderId() = runTest(dispatcher) {
        coEvery { unstoppableRepository.getProviders() } returns listOf(
            provider("OTHER", UnstoppableProviderContacts("other@example.com", null, null, null)),
            provider("PEGASUS", UnstoppableProviderContacts("support@pegasus.io", "@pegasus", null, null)),
        )

        val service = startedUnstoppableService(subProviderId = "PEGASUS")

        assertEquals(
            listOf(SupportContact.Telegram("https://t.me/pegasus"), SupportContact.Email("support@pegasus.io")),
            service.transactionInfoItemFlow.first().swapSupportContacts,
        )
    }

    @Test
    fun start_unstoppableSwapProvidersFail_contactsStayEmpty() = runTest(dispatcher) {
        coEvery { unstoppableRepository.getProviders() } throws object : Throwable("backend") {}

        val service = startedUnstoppableService()

        assertEquals(emptyList<SupportContact>(), service.transactionInfoItemFlow.first().swapSupportContacts)
    }

    @Test
    fun start_unstoppableSwapProvidersFail_trackStillUpdatesSwapProgress() = runTest(dispatcher) {
        coEvery { unstoppableRepository.getProviders() } throws object : Throwable("backend") {}
        val service = startedUnstoppableService()

        trackFlow.value = track(UnstoppableTrackLeg.Status.Completed)
        advanceUntilIdle()

        assertEquals(
            SwapProgressSummary(currentStep = 1, totalSteps = 1, allCompleted = true),
            service.transactionInfoItemFlow.first().swapProgress,
        )
    }

    @Test
    fun start_changeNowSwap_neverQueriesUnstoppable() = runTest(dispatcher) {
        coEvery { swapProviderTransactionsStorage.getTransaction("cn-tx-1") } returns createFinishedSwapTransaction()

        val service = createService(userSwapTransactionId = "cn-tx-1")
        backgroundScope.launch { service.start() }
        advanceUntilIdle()

        verify(exactly = 0) { unstoppableRepository.observeTrack(any()) }
        coVerify(exactly = 0) { unstoppableRepository.getProviders() }
    }

    private suspend fun TestScope.startedUnstoppableService(subProviderId: String? = "PEGASUS"): TransactionInfoService {
        coEvery { swapProviderTransactionsStorage.getTransaction("cn-tx-1") } returns
            createFinishedSwapTransaction().copy(provider = SwapProvider.UNSTOPPABLE, subProviderId = subProviderId)
        val service = createService(userSwapTransactionId = "cn-tx-1")
        backgroundScope.launch { service.start() }
        advanceUntilIdle()
        return service
    }

    private fun provider(id: String, contacts: UnstoppableProviderContacts) =
        UnstoppableProviderInfo(id, null, emptyList(), null, null, contacts)

    private fun track(vararg statuses: UnstoppableTrackLeg.Status) = UnstoppableTrack(
        status = null,
        actionRequired = false,
        pauseReason = null,
        toAmount = null,
        legs = statuses.map {
            UnstoppableTrackLeg(
                type = UnstoppableTrackLeg.Type.Swap,
                status = it,
                hash = null,
                chainId = null,
                fromAsset = null,
                fromAmount = null,
                toAsset = null,
                toAmount = null,
                toAddress = null,
            )
        },
    )

    @Test
    fun blockUpdate_completedSwap_doesNotRefetchStatus() = runTest(dispatcher) {
        val swap = createFinishedSwapTransaction()
        coEvery { swapProviderTransactionsStorage.getTransaction("cn-tx-1") } returns swap
        coEvery {
            updateSwapProviderTransactionsStatusUseCase.updateTransactionStatusByDate(1000L)
        } returns TransactionStatusEnum.FINISHED

        val service = createService(userSwapTransactionId = "cn-tx-1")
        backgroundScope.launch { service.start() }
        advanceUntilIdle()

        service.transactionInfoItemFlow.first()

        coVerify(exactly = 1) {
            updateSwapProviderTransactionsStatusUseCase.updateTransactionStatusByDate(1000L)
        }

        // Simulate block updates
        lastBlockSubject.onNext(Unit)
        advanceUntilIdle()
        lastBlockSubject.onNext(Unit)
        advanceUntilIdle()

        // Should still be exactly 1 call — block updates did not trigger re-fetch
        coVerify(exactly = 1) {
            updateSwapProviderTransactionsStatusUseCase.updateTransactionStatusByDate(1000L)
        }

        assertEquals(TransactionStatus.Completed, service.transactionInfoItem.externalStatus)
    }

    @Test
    fun blockUpdate_inProgressSwap_refetchesStatus() = runTest(dispatcher) {
        val swap = createFinishedSwapTransaction().copy(
            status = TransactionStatusEnum.EXCHANGING.name.lowercase()
        )
        coEvery { swapProviderTransactionsStorage.getTransaction("cn-tx-1") } returns swap
        coEvery {
            updateSwapProviderTransactionsStatusUseCase.updateTransactionStatusByDate(1000L)
        } returns TransactionStatusEnum.EXCHANGING

        val service = createService(userSwapTransactionId = "cn-tx-1")
        backgroundScope.launch { service.start() }
        advanceUntilIdle()

        service.transactionInfoItemFlow.first()

        coVerify(exactly = 1) {
            updateSwapProviderTransactionsStatusUseCase.updateTransactionStatusByDate(1000L)
        }

        lastBlockSubject.onNext(Unit)
        advanceUntilIdle()

        coVerify(exactly = 2) {
            updateSwapProviderTransactionsStatusUseCase.updateTransactionStatusByDate(1000L)
        }
    }

    @Test
    fun blockUpdate_failedSwap_stillRefetchesStatus() = runTest(dispatcher) {
        val swap = createFinishedSwapTransaction().copy(
            status = TransactionStatusEnum.UNKNOWN.name.lowercase()
        )
        coEvery { swapProviderTransactionsStorage.getTransaction("cn-tx-1") } returns swap
        coEvery {
            updateSwapProviderTransactionsStatusUseCase.updateTransactionStatusByDate(1000L)
        } returns TransactionStatusEnum.UNKNOWN

        val service = createService(userSwapTransactionId = "cn-tx-1")
        backgroundScope.launch { service.start() }
        advanceUntilIdle()

        service.transactionInfoItemFlow.first()

        coVerify(exactly = 1) {
            updateSwapProviderTransactionsStatusUseCase.updateTransactionStatusByDate(1000L)
        }

        lastBlockSubject.onNext(Unit)
        advanceUntilIdle()

        coVerify(exactly = 2) {
            updateSwapProviderTransactionsStatusUseCase.updateTransactionStatusByDate(1000L)
        }
    }

    @Test
    fun start_pendingIncomingLikeRecord_doesNotReplacePendingRecord() = runTest(dispatcher) {
        val token = createToken()
        val source = createSource(blockchain = token.blockchain)
        val pendingRecord = createPendingRecord(
            token = token,
            source = source,
            uid = "pending-1",
            transactionHash = "",
            timestamp = 1_715_000_000,
            amount = BigDecimal("0.00000563"),
            toAddress = "bc1-recipient-address",
        )
        val incomingRecord = createMockRecord(
            recordUid = "incoming-real",
            recordHash = "incoming-hash",
            source = source,
            recordToken = token,
            mainValue = TransactionValue.CoinValue(token, BigDecimal("0.00000563")),
            timestamp = 1_715_000_005,
            toAddress = "bc1-wallet-address",
            type = TransactionRecordType.BITCOIN_INCOMING,
        )
        every {
            adapter.getTransactionRecordsFlow(
                null, cash.p.terminal.modules.transactions.FilterTransactionType.All, null
            )
        } returns
                MutableStateFlow(listOf(incomingRecord))

        val service = createService(initialTransactionRecord = pendingRecord)
        backgroundScope.launch { service.start() }
        advanceUntilIdle()

        assertEquals(pendingRecord.uid, service.transactionRecord.uid)
    }

    @Test
    fun start_pendingSameAddressSameAmountButOldReal_doesNotReplacePendingRecord() = runTest(dispatcher) {
        val token = createToken()
        val source = createSource(blockchain = token.blockchain)
        val pendingRecord = createPendingRecord(
            token = token,
            source = source,
            uid = "pending-1",
            transactionHash = "",
            timestamp = 1_715_000_000,
            amount = BigDecimal("0.00000563"),
            toAddress = "bc1same-address",
        )
        val oldRealRecord = createMockRecord(
            recordUid = "old-real",
            recordHash = "old-real-hash",
            source = source,
            recordToken = token,
            mainValue = TransactionValue.CoinValue(token, BigDecimal("-0.00000563")),
            timestamp = 1_700_000_000,
            toAddress = "bc1same-address",
            type = TransactionRecordType.BITCOIN_OUTGOING,
        )
        every {
            adapter.getTransactionRecordsFlow(
                null, cash.p.terminal.modules.transactions.FilterTransactionType.All, null
            )
        } returns
                MutableStateFlow(listOf(oldRealRecord))

        val service = createService(initialTransactionRecord = pendingRecord)
        backgroundScope.launch { service.start() }
        advanceUntilIdle()

        assertEquals(pendingRecord.uid, service.transactionRecord.uid)
    }

    @Test
    fun start_pendingTokenTransfer_realOutgoingWithBaseToken_replacesPendingRecord() = runTest(dispatcher) {
        val blockchain = Blockchain(BlockchainType.Ethereum, "Ethereum", null)
        val source = createSource(blockchain = blockchain)
        val baseToken = createEvmToken(
            coinUid = "ethereum",
            coinName = "Ethereum",
            coinCode = "ETH",
            blockchain = blockchain,
            type = TokenType.Native,
            decimals = 18,
        )
        val assetToken = createEvmToken(
            coinUid = "usdc",
            coinName = "USD Coin",
            coinCode = "USDC",
            blockchain = blockchain,
            type = TokenType.Eip20("0xusdc"),
            decimals = 6,
        )
        val pendingRecord = createPendingRecord(
            token = assetToken,
            source = source,
            uid = "pending-1",
            transactionHash = "",
            timestamp = 1_715_000_000,
            amount = BigDecimal("12.34"),
            toAddress = "0xrecipient",
        )
        val realRecord = createMockRecord(
            recordUid = "real-outgoing",
            recordHash = "real-hash",
            source = source,
            recordToken = baseToken,
            mainValue = TransactionValue.CoinValue(assetToken, BigDecimal("-12.34")),
            timestamp = 1_715_000_005,
            toAddress = "0xrecipient",
            type = TransactionRecordType.EVM_OUTGOING,
        )
        every {
            adapter.getTransactionRecordsFlow(
                null, cash.p.terminal.modules.transactions.FilterTransactionType.All, null
            )
        } returns
                MutableStateFlow(listOf(realRecord))

        val service = createService(initialTransactionRecord = pendingRecord)
        backgroundScope.launch { service.start() }
        advanceUntilIdle()

        assertEquals(realRecord.uid, service.transactionRecord.uid)
    }

    @Test
    fun start_pendingSwap_realEvmSwapWithBaseToken_replacesPendingRecord() = runTest(dispatcher) {
        val blockchain = Blockchain(BlockchainType.Ethereum, "Ethereum", null)
        val source = createSource(blockchain = blockchain)
        val baseToken = createEvmToken(
            coinUid = "ethereum",
            coinName = "Ethereum",
            coinCode = "ETH",
            blockchain = blockchain,
            type = TokenType.Native,
            decimals = 18,
        )
        val assetToken = createEvmToken(
            coinUid = "usdc",
            coinName = "USD Coin",
            coinCode = "USDC",
            blockchain = blockchain,
            type = TokenType.Eip20("0xusdc"),
            decimals = 6,
        )
        val pendingRecord = createPendingRecord(
            token = assetToken,
            source = source,
            uid = "pending-swap",
            transactionHash = "",
            timestamp = 1_715_000_000,
            amount = BigDecimal("12.34"),
            toAddress = "0xrouter",
        )
        val realRecord = createMockEvmSwapRecord(
            recordUid = "real-swap",
            recordHash = "real-swap-hash",
            source = source,
            recordToken = baseToken,
            valueIn = TransactionValue.CoinValue(assetToken, BigDecimal("-12.34")),
            timestamp = 1_715_000_005,
            toAddress = "0xrouter",
        )
        every {
            adapter.getTransactionRecordsFlow(
                null, cash.p.terminal.modules.transactions.FilterTransactionType.All, null
            )
        } returns
                MutableStateFlow(listOf(realRecord))

        val service = createService(initialTransactionRecord = pendingRecord)
        backgroundScope.launch { service.start() }
        advanceUntilIdle()

        assertEquals(realRecord.uid, service.transactionRecord.uid)
    }

    @Test
    fun start_sameRecordReemittedWithFee_publishesRecordWithFee() = runTest(dispatcher) {
        val token = createEvmToken(
            coinUid = "thorchain",
            coinName = "THORChain",
            coinCode = "RUNE",
            blockchain = Blockchain(BlockchainType.Thorchain, "THORChain", null),
            type = TokenType.Native,
            decimals = 8,
        )
        val fee = TransactionValue.CoinValue(token, BigDecimal("0.02"))
        val recordWithoutFee = createThorchainRecord(token, fee = null)
        // Replay flow instead of StateFlow: uid-equal lists would be dropped by the fixture itself.
        val recordsFlow = MutableSharedFlow<List<TransactionRecord>>(replay = 1)
        recordsFlow.tryEmit(listOf(recordWithoutFee))
        every { adapter.getTransactionRecordsFlow(any(), any(), any()) } returns recordsFlow

        val service = createService(initialTransactionRecord = recordWithoutFee)
        var latest: TransactionInfoItem? = null
        backgroundScope.launch { service.transactionInfoItemFlow.collect { latest = it } }
        backgroundScope.launch { service.start() }
        advanceUntilIdle()

        recordsFlow.tryEmit(listOf(createThorchainRecord(token, fee)))
        advanceUntilIdle()

        assertEquals(fee, (latest?.record as? ThorchainTransactionRecord)?.fee)
    }

    @Test
    fun reloadSignal_transactionDeleted_deliveryReportsRemoval() = runTest(dispatcher) {
        val delivery = DeliveryFixture()
        val service = startedService(delivery)

        delivery.stage = Stage.NotFound
        delivery.reloadSignal.emit(Unit)
        advanceUntilIdle()

        val item = service.transactionInfoItemFlow.first()
        assertEquals(Stage.NotFound, item.delivery?.stage)
        assertTrue(item.removedFromWallet)
    }

    @Test
    fun start_invalidTransaction_deliveryInvalidNotRemoved() = runTest(dispatcher) {
        val delivery = DeliveryFixture(initialStage = Stage.Invalid)
        val service = startedService(delivery)

        val item = service.transactionInfoItemFlow.first()
        assertEquals(Stage.Invalid, item.delivery?.stage)
        assertFalse(item.removedFromWallet)
        assertTrue(item.canSendOffline)
    }

    @Test
    fun recordEmission_swapProviderRequestOutstanding_updatesDelivery() = runTest(dispatcher) {
        coEvery { swapProviderTransactionsStorage.getTransaction("cn-tx-1") } returns createFinishedSwapTransaction()
        coEvery {
            updateSwapProviderTransactionsStatusUseCase.updateTransactionStatusByDate(1000L)
        } coAnswers { CompletableDeferred<TransactionStatusEnum?>().await() }
        val delivery = DeliveryFixture()
        val service = startedService(delivery, userSwapTransactionId = "cn-tx-1")

        delivery.stage = Stage.InNetwork
        delivery.records.emit(listOf(delivery.record))
        advanceUntilIdle()

        assertEquals(Stage.InNetwork, service.transactionInfoItemFlow.first().delivery?.stage)
    }

    @Test
    fun reloadSignal_deliveryRefreshed_keepsListMappedRecord() = runTest(dispatcher) {
        val delivery = DeliveryFixture()
        val service = startedService(delivery)

        delivery.stage = Stage.InNetwork
        delivery.reloadSignal.emit(Unit)
        advanceUntilIdle()

        val item = service.transactionInfoItemFlow.first()
        assertEquals(Stage.InNetwork, item.delivery?.stage)
        assertSame(delivery.record, item.record)
        assertSame(delivery.record, service.transactionRecord)
    }

    @Test
    fun rebroadcast_submitted_refreshesDelivery() = runTest(dispatcher) {
        val delivery = DeliveryFixture()
        val service = startedService(delivery)
        coEvery { delivery.adapter.rebroadcast(DELIVERY_HASH) } coAnswers {
            delivery.stage = Stage.InNetwork
            RebroadcastOutcome.Submitted(2)
        }

        val outcome = service.rebroadcast()

        assertEquals(RebroadcastOutcome.Submitted(2), outcome)
        assertEquals(Stage.InNetwork, service.transactionInfoItemFlow.first().delivery?.stage)
    }

    private inner class DeliveryFixture(initialStage: Stage = Stage.Pending) {
        var stage = initialStage
        val records = MutableSharedFlow<List<TransactionRecord>>()
        val reloadSignal = MutableSharedFlow<Unit>()
        val record = mockk<BitcoinTransactionRecord>(relaxed = true) {
            every { uid } returns "btc-uid"
            every { transactionHash } returns DELIVERY_HASH
            every { hasDeliveryStatus } returns true
            every { showRawTransaction } returns true
        }
        val adapter = mockk<BitcoinBaseAdapter>(relaxed = true).also { adapter ->
            stubTransactionsAdapter(adapter)
            every { adapter.getTransactionRecordsFlow(any(), any(), any()) } returns records
            every { adapter.getTransactionsReloadSignalFlow() } returns reloadSignal
            every { adapter.deliveryInfo(DELIVERY_HASH) } answers {
                TransactionDeliveryInfo(stage, connectedPeers = 1, readyPeers = 1)
            }
        }
    }

    private fun TestScope.startedService(
        fixture: DeliveryFixture,
        userSwapTransactionId: String? = null,
    ): TransactionInfoService {
        val service = createService(fixture.record, userSwapTransactionId, fixture.adapter)
        backgroundScope.launch { service.start() }
        advanceUntilIdle()
        return service
    }

    @Test
    fun start_pendingReplacedByReal_hideAmountFollowsRealRecordUid() = runTest(dispatcher) {
        val service = startWithPendingThenReal(offlineStatus = null)

        assertEquals("real-outgoing", service.transactionRecord.uid)
        assertTrue(service.transactionInfoItem.hideAmount)
    }

    @Test
    fun start_pendingReplacedByReal_takesRealRecordVisibilityAtOnce() = runTest(dispatcher) {
        every { balanceHiddenManager.isTransactionInfoHidden("real-outgoing", any()) } returns true
        // A flow that has not delivered yet: only the synchronous read can hide the replacement.
        val silentHiddenFlow = mockk<StateFlow<Boolean>> {
            coEvery { collect(any()) } coAnswers { awaitCancellation() }
        }
        val service = startWithPendingThenReal(offlineStatus = null, realHiddenFlow = silentHiddenFlow)

        assertEquals("real-outgoing", service.transactionRecord.uid)
        assertTrue(service.transactionInfoItem.hideAmount)
    }

    @Test
    fun start_offlineSignedPendingReplacedByRealNonMonero_keepsOfflineStatus() = runTest(dispatcher) {
        val offlineStatus = ColoredValue("Awaiting broadcast", ColorName.Warning)
        val service = startWithPendingThenReal(offlineStatus = offlineStatus)

        assertEquals("real-outgoing", service.transactionRecord.uid)
        assertEquals(offlineStatus, service.transactionInfoItem.offlineStatus)
    }

    @Test
    fun start_offlineSignedMoneroReplacedByReal_dropsOfflineStatus() = runTest(dispatcher) {
        val service = startWithMoneroPending(
            pendingHash = "xmr-hash",
            history = listOf(createMoneroRecord(storedConfirmations = 1)),
            offlineStatus = ColoredValue("Awaiting broadcast", ColorName.Warning),
        )

        assertEquals("xmr-uid", service.transactionRecord.uid)
        assertNull(service.transactionInfoItem.offlineStatus)
    }

    @Test
    fun start_moneroPendingCounterpartBeyondRefreshedPage_replacedFromFullHistory() = runTest(dispatcher) {
        val service = startWithMoneroPending(
            pendingHash = "xmr-hash",
            history = listOf(createMoneroRecord(storedConfirmations = 6)),
            page = emptyList(),
        )

        assertEquals("xmr-uid", service.transactionRecord.uid)
    }

    @Test
    fun start_moneroPendingWithHash_ignoresSameAmountPaymentWithOtherHash() = runTest(dispatcher) {
        val service = startWithMoneroPending(
            pendingHash = "offline-signed-hash",
            history = listOf(createMoneroRecord(storedConfirmations = 1, type = TransactionRecordType.MONERO_OUTGOING)),
            offlineStatus = ColoredValue("Awaiting broadcast", ColorName.Warning),
        )

        assertEquals("offline-xmr", service.transactionRecord.uid)
        assertNotNull(service.transactionInfoItem.offlineStatus)
    }

    @Test
    fun start_moneroPendingHashInOtherCase_replacedByNativeRecord() = runTest(dispatcher) {
        val service = startWithMoneroPending(
            pendingHash = "XMR-HASH",
            history = listOf(createMoneroRecord(storedConfirmations = 1)),
        )

        assertEquals("xmr-uid", service.transactionRecord.uid)
    }

    @Test
    fun recordEmission_moneroPendingCounterpartInPage_skipsFullHistory() = runTest(dispatcher) {
        val records = MutableStateFlow(emptyList<TransactionRecord>())
        startWithMoneroPending(pendingHash = "xmr-hash", history = emptyList(), records = records)
        clearMocks(adapter, answers = false, recordedCalls = true, childMocks = false, verificationMarks = true)

        records.value = listOf(createMoneroRecord(storedConfirmations = 1))
        advanceUntilIdle()

        coVerify(exactly = 0) {
            adapter.getTransactions(null, null, Int.MAX_VALUE, FilterTransactionType.All, null, null)
        }
    }

    @Test
    fun recordEmission_tonPending_replacedOnlyByTheFinishedEvent() = runTest(dispatcher) {
        val pending = createPendingRecord(
            token = tonToken,
            source = createSource(tonToken.blockchain),
            uid = "pending-ton",
            transactionHash = "message-hash",
            timestamp = 1_000L,
            amount = BigDecimal.ONE,
            toAddress = "ton-recipient",
        )
        val records = MutableStateFlow(emptyList<TransactionRecord>())
        every { adapter.getTransactionRecordsFlow(any(), any(), any()) } returns records
        val service = createService(initialTransactionRecord = pending)
        backgroundScope.launch { service.start() }
        advanceUntilIdle()

        records.value = listOf(tonRecord(mempoolEvent))
        advanceUntilIdle()
        assertEquals("pending-ton", service.transactionRecord.uid)

        records.value = listOf(tonRecord(finishedEvent))
        advanceUntilIdle()
        assertEquals("event-id", service.transactionRecord.uid)
    }

    @Test
    fun start_tonOperationFinishedWithoutRecordBatch_cardShowsTheFinishedEvent() = runTest(dispatcher) {
        val stored = mutableListOf(tonRecord(mempoolEvent.copy(extMsgHash = "message-hash")))
        val rescanned = MutableSharedFlow<Unit>()
        val tonAdapter = mockk<TonTransactionsAdapter>(relaxed = true) {
            stubTransactionsAdapter(this)
            every { rescannedFlow } returns rescanned
            coEvery { getTransactionsByMessageHash(listOf("message-hash")) } answers { stored.toList() }
        }
        val opened = createService(tonRecord(mempoolEvent), adapter = tonAdapter)
        backgroundScope.launch { opened.start() }
        advanceUntilIdle()
        assertEquals("message-hash", opened.transactionRecord.uid)

        stored += tonRecord(finishedEvent)
        rescanned.emit(Unit)
        advanceUntilIdle()
        assertEquals("event-id", opened.transactionRecord.uid)

        val openedLate = createService(tonRecord(mempoolEvent), adapter = tonAdapter)
        backgroundScope.launch { openedLate.start() }
        advanceUntilIdle()
        assertEquals("event-id", openedLate.transactionRecord.uid)
    }

    @Test
    fun recordEmission_tonEventFinishesAndThenGetsRicher_ratesAreOfTheLastRecord() = runTest(dispatcher) {
        val pendingPrice = CompletableDeferred<BigDecimal>()
        coEvery { marketKit.coinHistoricalPriceSingle(any(), any(), 1_000L) } coAnswers { pendingPrice.await() }
        coEvery { marketKit.coinHistoricalPriceSingle(any(), any(), 2_000L) } returns BigDecimal.TEN
        val records = MutableStateFlow(emptyList<TransactionRecord>())
        every { adapter.getTransactionRecordsFlow(any(), any(), any()) } returns records
        val service = createService(tonRecord(mempoolEvent))
        backgroundScope.launch { service.start() }
        advanceUntilIdle()

        val finished = mempoolEvent.copy(inProgress = false, timestamp = 2_000L)
        records.value = listOf(tonRecord(finished))
        advanceUntilIdle()
        pendingPrice.complete(BigDecimal.ONE)
        advanceUntilIdle()
        assertEquals(mapOf("toncoin" to BigDecimal.TEN), service.transactionInfoItem.rates.mapValues { it.value.value })

        val received = TonTransactionRecord.Action.Type.Receive(
            value = TransactionValue.CoinValue(tonToken.copy(coin = Coin("tether", "Tether", "USDT")), BigDecimal.ONE),
            from = "router",
            to = null,
            memo = null,
        )
        // Records are equal by uid, so the same list would not be emitted twice in a row.
        records.value = emptyList()
        advanceUntilIdle()
        records.value = listOf(
            tonRecord(finished, listOf(TonTransactionRecord.Action(received, TransactionStatus.Completed)))
        )
        advanceUntilIdle()
        assertEquals(setOf("toncoin", "tether"), service.transactionInfoItem.rates.keys)
    }

    private val tonToken = Token(
        coin = Coin(uid = "toncoin", name = "Toncoin", code = "TON"),
        blockchain = Blockchain(BlockchainType.Ton, "TON", null),
        type = TokenType.Native,
        decimals = 9,
    )
    private val mempoolEvent =
        Event("message-hash", lt = 1L, 1_000L, scam = false, inProgress = true, extra = 0L, emptyList())
    private val finishedEvent = mempoolEvent.copy(id = "event-id", inProgress = false, extMsgHash = "message-hash")

    private fun tonRecord(event: Event, actions: List<TonTransactionRecord.Action> = emptyList()) =
        TonTransactionRecord(createSource(tonToken.blockchain), event, tonToken, actions)

    private suspend fun TestScope.startWithMoneroPending(
        pendingHash: String,
        history: List<TransactionRecord>,
        page: List<TransactionRecord> = history,
        offlineStatus: ColoredValue? = null,
        records: MutableStateFlow<List<TransactionRecord>> = MutableStateFlow(emptyList()),
    ): TransactionInfoService {
        val pending = createPendingRecord(
            token = moneroToken,
            source = createSource(moneroToken.blockchain),
            uid = "offline-xmr",
            transactionHash = pendingHash,
            timestamp = 1_000L,
            amount = BigDecimal.ONE,
            toAddress = "xmr-recipient",
        )
        every { adapter.getTransactionRecordsFlow(any(), any(), any()) } returns records
        coEvery { adapter.getTransactions(null, null, Int.MAX_VALUE, FilterTransactionType.All, null, null) } returns
            history
        val service = createService(initialTransactionRecord = pending, offlineStatus = offlineStatus)
        backgroundScope.launch { service.start() }
        advanceUntilIdle()

        records.value = page
        advanceUntilIdle()
        return service
    }

    private suspend fun TestScope.startWithPendingThenReal(
        offlineStatus: ColoredValue?,
        realHiddenFlow: StateFlow<Boolean> = MutableStateFlow(true),
    ): TransactionInfoService {
        val token = createToken()
        val source = createSource(blockchain = token.blockchain)
        val pendingRecord = createPendingRecord(
            token = token,
            source = source,
            uid = "pending-1",
            transactionHash = "",
            timestamp = 1_715_000_000,
            amount = BigDecimal("0.5"),
            toAddress = "bc1-recipient",
        )
        val realRecord = createMockRecord(
            recordUid = "real-outgoing",
            recordHash = "real-hash",
            source = source,
            recordToken = token,
            mainValue = TransactionValue.CoinValue(token, BigDecimal("-0.5")),
            timestamp = 1_715_000_005,
            toAddress = "bc1-recipient",
            type = TransactionRecordType.BITCOIN_OUTGOING,
        )
        val records = MutableStateFlow(emptyList<TransactionRecord>())
        every { adapter.getTransactionRecordsFlow(any(), any(), any()) } returns records
        every { balanceHiddenManager.transactionInfoHiddenFlow("pending-1", any()) } returns MutableStateFlow(false)
        every { balanceHiddenManager.transactionInfoHiddenFlow("real-outgoing", any()) } returns realHiddenFlow
        val service = createService(initialTransactionRecord = pendingRecord, offlineStatus = offlineStatus)
        backgroundScope.launch { service.start() }
        advanceUntilIdle()
        assertFalse(service.transactionInfoItem.hideAmount)
        assertEquals(offlineStatus, service.transactionInfoItem.offlineStatus)

        records.value = listOf(realRecord)
        advanceUntilIdle()
        return service
    }

    @Test
    fun recordEmission_moneroRecordDroppedFromHistory_stopsAdvancingWithChainHeight() = runTest(dispatcher) {
        val record = createMoneroRecord(storedConfirmations = 3)
        val chainHeight = MutableStateFlow(1_004)
        every { adapter.lastBlockInfo } answers { LastBlockInfo(chainHeight.value) }
        val updates = MutableSharedFlow<List<TransactionRecord>>()
        every { adapter.getTransactionRecordsFlow(any(), any(), any()) } returns updates
        val service = createService(initialTransactionRecord = record)
        backgroundScope.launch { service.start() }
        advanceUntilIdle()
        assertEquals(1_004, service.transactionInfoItem.lastBlockInfo?.height)

        updates.emit(emptyList())
        chainHeight.value = 1_012
        lastBlockSubject.onNext(Unit)
        advanceUntilIdle()

        assertNull(service.transactionInfoItem.lastBlockInfo)
        assertEquals(3L, record.confirmations(service.transactionInfoItem.lastBlockInfo?.height))
    }

    @Test
    fun recordEmission_moneroRecordListedAgain_resumesAdvancingWithChainHeight() = runTest(dispatcher) {
        val record = createMoneroRecord(storedConfirmations = 3)
        every { adapter.lastBlockInfo } returns LastBlockInfo(1_012)
        val updates = MutableSharedFlow<List<TransactionRecord>>()
        every { adapter.getTransactionRecordsFlow(any(), any(), any()) } returns updates
        val service = createService(initialTransactionRecord = record)
        backgroundScope.launch { service.start() }
        advanceUntilIdle()
        updates.emit(emptyList())
        advanceUntilIdle()
        assertNull(service.transactionInfoItem.lastBlockInfo)

        updates.emit(listOf(record))
        advanceUntilIdle()

        assertEquals(1_012, service.transactionInfoItem.lastBlockInfo?.height)
    }

    @Test
    fun recordEmission_awaitingMoneroRecordBeyondRefreshedPage_followsFullHistory() = runTest(dispatcher) {
        val record = createMoneroRecord(storedConfirmations = 3)
        every { adapter.lastBlockInfo } returns LastBlockInfo(1_006)
        coEvery { adapter.getTransactions(null, null, Int.MAX_VALUE, FilterTransactionType.All, null, null) } returns
            listOf(createMoneroRecord(storedConfirmations = 6))
        val updates = MutableSharedFlow<List<TransactionRecord>>()
        every { adapter.getTransactionRecordsFlow(any(), any(), any()) } returns updates
        val service = createService(initialTransactionRecord = record)
        backgroundScope.launch { service.start() }
        advanceUntilIdle()

        updates.emit(emptyList())
        advanceUntilIdle()

        assertEquals(1_006, service.transactionInfoItem.lastBlockInfo?.height)
        assertEquals(6L, (service.transactionRecord as MoneroTransactionRecord).confirmations)
    }

    @Test
    fun recordEmission_confirmedMoneroRecordBeyondRefreshedPage_keepsChainHeight() = runTest(dispatcher) {
        val record = createMoneroRecord(storedConfirmations = 500)
        every { adapter.lastBlockInfo } returns LastBlockInfo(1_506)
        val updates = MutableSharedFlow<List<TransactionRecord>>()
        every { adapter.getTransactionRecordsFlow(any(), any(), any()) } returns updates
        val service = createService(initialTransactionRecord = record)
        backgroundScope.launch { service.start() }
        advanceUntilIdle()

        updates.emit(emptyList())
        advanceUntilIdle()

        assertEquals(1_506, service.transactionInfoItem.lastBlockInfo?.height)
    }

    @Test
    fun recordEmission_nonMoneroRecordMissing_keepsChainHeight() = runTest(dispatcher) {
        every { adapter.lastBlockInfo } returns LastBlockInfo(1_012)
        val updates = MutableSharedFlow<List<TransactionRecord>>()
        every { adapter.getTransactionRecordsFlow(any(), any(), any()) } returns updates
        val service = createService()
        backgroundScope.launch { service.start() }
        advanceUntilIdle()

        updates.emit(emptyList())
        advanceUntilIdle()

        assertEquals(1_012, service.transactionInfoItem.lastBlockInfo?.height)
    }

    private val moneroToken = Token(
        Coin("monero", "Monero", "XMR"),
        Blockchain(BlockchainType.Monero, "Monero", null),
        TokenType.Native,
        12,
    )

    private fun createMoneroRecord(
        storedConfirmations: Long,
        type: TransactionRecordType = TransactionRecordType.MONERO_INCOMING,
    ): MoneroTransactionRecord {
        val token = moneroToken
        return MoneroTransactionRecord(
            uid = "xmr-uid",
            transactionHash = "xmr-hash",
            blockHeight = 1_000,
            confirmationsThreshold = 10,
            timestamp = 1_000L,
            source = createSource(token.blockchain),
            transactionRecordType = type,
            token = token,
            amount = BigDecimal.ONE,
            fee = TransactionValue.CoinValue(token, BigDecimal.ZERO),
            subaddressLabel = null,
            isPending = false,
            confirmations = storedConfirmations,
        )
    }

    private fun createThorchainRecord(token: Token, fee: TransactionValue?) = ThorchainTransactionRecord(
        uid = "HASH-rune",
        transaction = Transaction("HASH", 1, 1_000L, "send", "success", null, emptyList(), emptyList()),
        spam = false,
        source = createSource(blockchain = token.blockchain),
        token = token,
        type = ThorchainTransactionRecord.Type.Outgoing(
            TransactionValue.CoinValue(token, BigDecimal.ONE.negate()),
            to = null,
            sentToSelf = false,
        ),
        fee = fee,
    )

    private fun createPendingRecord(
        token: Token,
        source: TransactionSource,
        uid: String,
        transactionHash: String,
        timestamp: Long,
        amount: BigDecimal,
        toAddress: String,
    ) = PendingTransactionRecord(
        uid = uid,
        transactionHash = transactionHash,
        timestamp = timestamp,
        source = source,
        token = token,
        amount = amount,
        toAddress = toAddress,
        fromAddress = "",
        expiresAt = Long.MAX_VALUE,
        memo = null,
    )

    private fun createMockRecord(
        recordUid: String,
        recordHash: String,
        source: TransactionSource,
        recordToken: Token,
        mainValue: TransactionValue,
        timestamp: Long,
        toAddress: String,
        type: TransactionRecordType,
    ): TransactionRecord = mockk {
        every { uid } returns recordUid
        every { transactionHash } returns recordHash
        every { this@mockk.source } returns source
        every { blockchainType } returns source.blockchain.type
        every { token } returns recordToken
        every { this@mockk.mainValue } returns mainValue
        every { this@mockk.timestamp } returns timestamp
        every { to } returns listOf(toAddress)
        every { from } returns null
        every { transactionRecordType } returns type
    }

    private fun createMockEvmSwapRecord(
        recordUid: String,
        recordHash: String,
        source: TransactionSource,
        recordToken: Token,
        valueIn: TransactionValue,
        timestamp: Long,
        toAddress: String,
    ): TransactionRecord = mockk<EvmTransactionRecord> {
        every { uid } returns recordUid
        every { transactionHash } returns recordHash
        every { this@mockk.source } returns source
        every { blockchainType } returns source.blockchain.type
        every { token } returns recordToken
        every { this@mockk.mainValue } returns null
        every { this@mockk.valueIn } returns valueIn
        every { this@mockk.timestamp } returns timestamp
        every { to } returns listOf(toAddress)
        every { from } returns null
        every { valueOut } returns null
        every { fee } returns null
        every { foreignTransaction } returns false
        every { transactionRecordType } returns TransactionRecordType.EVM_SWAP
    }

    private fun createToken(): Token {
        val coin = Coin(uid = "bitcoin", name = "Bitcoin", code = "BTC")
        val blockchain = Blockchain(BlockchainType.Bitcoin, "Bitcoin", null)
        return Token(
            coin = coin,
            blockchain = blockchain,
            type = TokenType.Derived(TokenType.Derivation.Bip86),
            decimals = 8,
        )
    }

    private fun createEvmToken(
        coinUid: String,
        coinName: String,
        coinCode: String,
        blockchain: Blockchain,
        type: TokenType,
        decimals: Int,
    ) = Token(
        coin = Coin(uid = coinUid, name = coinName, code = coinCode),
        blockchain = blockchain,
        type = type,
        decimals = decimals,
    )

    private companion object {
        val DELIVERY_HASH = "a".repeat(64)
    }

    private fun createSource(blockchain: Blockchain): TransactionSource {
        val account = Account(
            id = "account-1",
            name = "Main",
            type = mockk(relaxed = true),
            origin = AccountOrigin.Created,
            level = 0,
        )
        return TransactionSource(blockchain = blockchain, account = account, meta = null)
    }
}
