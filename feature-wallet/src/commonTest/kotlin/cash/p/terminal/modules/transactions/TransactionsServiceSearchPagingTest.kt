package cash.p.terminal.modules.transactions

import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.managers.SpamManager
import cash.p.terminal.entities.transactionrecords.TransactionRecord
import cash.p.terminal.modules.balance.token.RecordValueScenario
import cash.p.terminal.modules.balance.token.mockRecord
import cash.p.terminal.wallet.transaction.TransactionSource
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.koin.test.KoinTest
import org.koin.test.KoinTestRule
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class TransactionsServiceSearchPagingTest : KoinTest {

    private val repository = mockk<ITransactionRecordRepository>(relaxed = true)
    private val rateRepository = mockk<TransactionsRateRepository>(relaxed = true)
    private val syncStateRepository = mockk<TransactionSyncStateRepository>(relaxed = true)
    private val spamManager = mockk<SpamManager>(relaxed = true)
    private val source = mockk<TransactionSource>(relaxed = true)
    private val loadNextCount = AtomicInteger(0)
    private val dispatcher = StandardTestDispatcher()
    private val dispatcherProvider = TestDispatcherProvider(dispatcher, TestScope(dispatcher))
    private lateinit var repositoryItemsFlow: MutableSharedFlow<RecordsBatch>

    @get:Rule
    val koinRule = KoinTestRule.create {
        modules(module { single { repository } })
    }

    @Before
    fun setUp() {
        repositoryItemsFlow = MutableSharedFlow(replay = 0, extraBufferCapacity = 8)
        every { repository.itemsFlow } returns repositoryItemsFlow
        every { repository.set(any(), any(), any(), any(), any(), any()) } returns true
        every { repository.loadNext() } answers { loadNextCount.incrementAndGet(); Unit }
        every { rateRepository.dataExpiredFlow } returns MutableSharedFlow()
        every { rateRepository.historicalRateFlow } returns MutableSharedFlow()
        every { syncStateRepository.lastBlockInfoFlow } returns MutableSharedFlow()
        every { syncStateRepository.syncingFlow } returns MutableStateFlow(false)
        every { spamManager.shouldHide(any()) } returns false
    }

    @After
    fun tearDown() {
        stopKoin()
        unmockkAll()
    }

    @Test
    fun handleUpdatedRecords_emptySearchBatchNotExhausted_loadsNextAndKeepsScanning() = runTest(dispatcher) {
        val service = searchingService()

        repositoryItemsFlow.emit(RecordsBatch(emptyList(), searchCompleted = true, searchExhausted = false))
        advanceUntilIdle()

        assertEquals(1, loadNextCount.get())
        assertEquals(SearchScanState.Scanning, service.searchScanStateFlow.value)
        assertTrue(service.transactionItemsFlow.value.isEmpty())
        service.clear()
    }

    @Test
    fun handleUpdatedRecords_emptySearchBatchExhausted_finishesEmpty() = runTest(dispatcher) {
        val service = searchingService()

        repositoryItemsFlow.emit(RecordsBatch(emptyList(), searchCompleted = true, searchExhausted = true))
        advanceUntilIdle()

        assertEquals(SearchScanState.Finished, service.searchScanStateFlow.value)
        assertTrue(service.transactionItemsFlow.value.isEmpty())
        verify(exactly = 0) { repository.loadNext() }
        service.clear()
    }

    @Test
    fun handleUpdatedRecords_repeatedEmptySearchBatches_eachLoadsNext() = runTest(dispatcher) {
        val service = searchingService()

        repeat(3) {
            repositoryItemsFlow.emit(RecordsBatch(emptyList(), searchCompleted = true, searchExhausted = false))
            advanceUntilIdle()
        }

        assertEquals(3, loadNextCount.get())
        assertEquals(SearchScanState.Scanning, service.searchScanStateFlow.value)
        service.clear()
    }

    @Test
    fun handleUpdatedRecords_searchBatchWithoutNewRecord_loadsNextAndKeepsShownRecords() = runTest(dispatcher) {
        val service = searchingService()
        val match = mockRecord("match-1", mockk<TransactionSource>(relaxed = true))

        repositoryItemsFlow.emit(RecordsBatch(listOf(match), searchCompleted = true, searchExhausted = false))
        advanceUntilIdle()
        repositoryItemsFlow.emit(RecordsBatch(listOf(match), searchCompleted = true, searchExhausted = false))
        advanceUntilIdle()

        assertEquals(1, loadNextCount.get())
        assertEquals(listOf("match-1"), service.transactionItemsFlow.value.map { it.record.uid })
        service.clear()
    }

    @Test
    fun handleUpdatedRecords_noResultPastAutoScanLimit_pausesAndStopsReading() = runTest(dispatcher) {
        val service = searchingService()

        repositoryItemsFlow.emit(searchPage(scannedCount = WINDOW / 2))
        advanceUntilIdle()
        repositoryItemsFlow.emit(searchPage(scannedCount = WINDOW))
        advanceUntilIdle()
        service.loadNext()
        advanceUntilIdle()

        assertEquals(SearchScanState.Paused(WINDOW), service.searchScanStateFlow.value)
        assertEquals(1, loadNextCount.get())
        service.clear()
    }

    @Test
    fun handleUpdatedRecords_firstFullPageWithoutResult_pauses() = runTest(dispatcher) {
        val service = searchingService()

        repositoryItemsFlow.emit(searchPage(scannedCount = 5_000))
        advanceUntilIdle()

        assertEquals(SearchScanState.Paused(5_000), service.searchScanStateFlow.value)
        assertEquals(0, loadNextCount.get())
        service.clear()
    }

    @Test
    fun searchFurther_afterPause_scansNextWindow() = runTest(dispatcher) {
        val service = searchingService()
        repositoryItemsFlow.emit(searchPage(scannedCount = WINDOW))
        advanceUntilIdle()

        service.searchFurther()
        assertEquals(SearchScanState.Scanning, service.searchScanStateFlow.value)
        advanceUntilIdle()
        repositoryItemsFlow.emit(searchPage(scannedCount = WINDOW + WINDOW / 2))
        advanceUntilIdle()
        repositoryItemsFlow.emit(searchPage(scannedCount = 2 * WINDOW))
        advanceUntilIdle()

        assertEquals(SearchScanState.Paused(2 * WINDOW), service.searchScanStateFlow.value)
        assertEquals(2, loadNextCount.get())
        service.clear()
    }

    @Test
    fun handleUpdatedRecords_resultInsideWindow_restartsWindow() = runTest(dispatcher) {
        val service = searchingService()
        val match = listOf(mockRecord("match-1", mockk<TransactionSource>(relaxed = true)))

        repositoryItemsFlow.emit(searchPage(scannedCount = FOUND_AT, records = match))
        advanceUntilIdle()
        repositoryItemsFlow.emit(searchPage(scannedCount = FOUND_AT + WINDOW / 2, records = match))
        advanceUntilIdle()
        repositoryItemsFlow.emit(searchPage(scannedCount = FOUND_AT + WINDOW, records = match))
        advanceUntilIdle()

        val paused = service.searchScanStateFlow.value as SearchScanState.Paused
        assertEquals(FOUND_AT + WINDOW, paused.scannedCount)
        assertEquals(listOf("match-1"), service.transactionItemsFlow.value.map { it.record.uid })
        service.clear()
    }

    @Test
    fun handleUpdatedRecords_exhaustedBeforeAutoScanLimit_finishes() = runTest(dispatcher) {
        val service = searchingService()

        repositoryItemsFlow.emit(searchPage(scannedCount = WINDOW / 2, exhausted = true))
        advanceUntilIdle()

        assertEquals(SearchScanState.Finished, service.searchScanStateFlow.value)
        assertEquals(0, loadNextCount.get())
        service.clear()
    }

    @Test
    fun handleUpdatedRecords_refreshedBatchDropsMatch_removesRowAndPauses() = runTest(dispatcher) {
        val service = searchingService()
        repositoryItemsFlow.emit(searchPage(scannedCount = WINDOW / 2, records = listOf(mockRecord("match-1", source))))
        advanceUntilIdle()

        repositoryItemsFlow.emit(searchPage(scannedCount = WINDOW / 2 + WINDOW))
        advanceUntilIdle()

        assertEquals(SearchScanState.Paused(WINDOW / 2 + WINDOW), service.searchScanStateFlow.value)
        assertTrue(service.transactionItemsFlow.value.isEmpty())
        assertEquals(0, loadNextCount.get())
        service.clear()
    }

    @Test
    fun handleUpdatedRecords_refreshedBatchDropsMatchInsideWindow_removesRowAndScansOn() = runTest(dispatcher) {
        val service = searchingService()
        repositoryItemsFlow.emit(searchPage(scannedCount = WINDOW / 2, records = listOf(mockRecord("match-1", source))))
        advanceUntilIdle()

        repositoryItemsFlow.emit(searchPage(scannedCount = WINDOW))
        advanceUntilIdle()

        assertEquals(SearchScanState.Scanning, service.searchScanStateFlow.value)
        assertTrue(service.transactionItemsFlow.value.isEmpty())
        service.clear()
    }

    @Test
    fun reload_whilePaused_scansFreshWindow() = runTest(dispatcher) {
        val service = searchingService()
        repositoryItemsFlow.emit(searchPage(scannedCount = WINDOW))
        advanceUntilIdle()
        service.searchFurther()
        repositoryItemsFlow.emit(searchPage(scannedCount = 2 * WINDOW))
        advanceUntilIdle()

        service.reload()
        repositoryItemsFlow.emit(searchPage(scannedCount = WINDOW / 2, sessionId = 2))
        advanceUntilIdle()
        repositoryItemsFlow.emit(searchPage(scannedCount = WINDOW, sessionId = 2))
        advanceUntilIdle()

        assertEquals(2, loadNextCount.get())
        assertEquals(SearchScanState.Paused(WINDOW), service.searchScanStateFlow.value)
        service.clear()
    }

    @Test
    fun handleUpdatedRecords_pageAddsOnlyHiddenRows_keepsRowsMissingFromIt() = runTest(dispatcher) {
        val shownRecord = mockRecord("shown", mockk(relaxed = true))
        val hiddenRecord = mockRecord("hidden", mockk(relaxed = true))
        every { spamManager.shouldHide(hiddenRecord) } returns true
        val service = TransactionsService(rateRepository, syncStateRepository, spamManager, dispatcherProvider)
        service.start()
        advanceUntilIdle()

        repositoryItemsFlow.emit(RecordsBatch(listOf(shownRecord)))
        repositoryItemsFlow.emit(RecordsBatch(listOf(hiddenRecord)))
        advanceUntilIdle()
        verify { repository.loadNext() }

        assertEquals(listOf("shown"), service.transactionItemsFlow.value.map { it.record.uid })
        service.clear()
    }

    @Test
    fun publishRecords_coinOrAmountChanged_recalculatesCurrencyValue() = runTest(dispatcher) {
        val scenario = RecordValueScenario(rateRepository)
        // A hidden row in the page must not keep the corrected one from being shown.
        val hiddenRecord = mockRecord("hidden", mockk(relaxed = true))
        every { spamManager.shouldHide(hiddenRecord) } returns true
        val service = TransactionsService(rateRepository, syncStateRepository, spamManager, dispatcherProvider)
        service.start()
        advanceUntilIdle()

        scenario.verify(this, service.transactionItemsFlow) {
            repositoryItemsFlow.emit(RecordsBatch(listOf(it, hiddenRecord)))
        }

        service.clear()
    }

    private fun searchPage(
        scannedCount: Int,
        records: List<TransactionRecord> = emptyList(),
        exhausted: Boolean = false,
        sessionId: Long = 1,
    ) = RecordsBatch(records, true, exhausted, searchScannedCount = scannedCount, searchSessionId = sessionId)

    @Test
    fun set_period_passesDayBoundsOfSystemZoneAndReloads() = runTest(dispatcher) {
        every { repository.set(any(), any(), any(), any(), any(), any(), any()) } returns true
        val period = TransactionPeriod(LocalDate.of(2024, 3, 10), LocalDate.of(2024, 3, 12))
        val service = TransactionsService(rateRepository, syncStateRepository, spamManager, dispatcherProvider)

        service.set(emptyList(), null, FilterTransactionType.All, null, null, period = period)

        verify { repository.set(any(), any(), any(), any(), any(), null, period.timestampRange(ZoneId.systemDefault())) }
        verify { repository.reloadItems() }
        service.clear()
    }

    @Test
    fun handleUpdatedRecords_historyExhaustedBatch_exposesFlagUntilNextReload() = runTest(dispatcher) {
        val service = TransactionsService(rateRepository, syncStateRepository, spamManager, dispatcherProvider)
        service.start()
        advanceUntilIdle()

        repositoryItemsFlow.emit(RecordsBatch(listOf(mockRecord("r1", source)), historyExhausted = true))
        advanceUntilIdle()
        val exhaustedAfterBatch = service.historyExhaustedFlow.value
        service.set(emptyList(), null, FilterTransactionType.Incoming, null, null)

        assertTrue(exhaustedAfterBatch)
        assertFalse(service.historyExhaustedFlow.value)
        service.clear()
    }

    private fun TestScope.searchingService(): TransactionsService {
        val service = TransactionsService(rateRepository, syncStateRepository, spamManager, dispatcherProvider)
        service.start()
        advanceUntilIdle()
        service.set(emptyList(), null, FilterTransactionType.All, null, null, searchQuery = "needle")
        assertEquals(SearchScanState.Scanning, service.searchScanStateFlow.value)
        return service
    }
}

private const val WINDOW = SearchPaging.AUTO_SCAN_LIMIT

// Scanned count of the batch that finds the match, inside the first window.
private const val FOUND_AT = WINDOW - 1_000
