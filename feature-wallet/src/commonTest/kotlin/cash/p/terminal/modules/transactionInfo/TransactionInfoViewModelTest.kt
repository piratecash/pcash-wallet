package cash.p.terminal.modules.transactionInfo

import cash.p.terminal.core.RebroadcastOutcome
import cash.p.terminal.core.TransactionSettingsStorage
import cash.p.terminal.core.managers.AddressLabelManager
import cash.p.terminal.core.managers.BeamSendCoordinator.Reason
import cash.p.terminal.core.managers.BeamSendCoordinator.SendException
import cash.p.terminal.core.managers.PendingTransactionRepository
import cash.p.terminal.core.managers.PoisonAddressManager
import cash.p.terminal.entities.transactionrecords.TransactionRecord
import cash.p.terminal.modules.contacts.ContactsRepository
import cash.p.terminal.modules.offline.OfflineOperationGate
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.managers.IBalanceHiddenManager
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.beam_cancel_too_late
import cash.p.terminal.resources.beam_send_not_ready
import cash.p.terminal.resources.beam_wallet_operation_failed

@OptIn(ExperimentalCoroutinesApi::class)
class TransactionInfoViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val record = mockk<TransactionRecord>(relaxed = true)
    private val service = mockk<TransactionInfoService>(relaxed = true)
    private val factory = mockk<TransactionInfoViewItemFactory>(relaxed = true)
    private val contactsRepository = mockk<ContactsRepository>(relaxed = true)
    private val balanceHiddenManager = mockk<IBalanceHiddenManager>(relaxed = true)
    private val pendingTransactionRepository = mockk<PendingTransactionRepository>(relaxed = true)
    private val poisonAddressManager = mockk<PoisonAddressManager>(relaxed = true)
    private val addressLabelManager = mockk<AddressLabelManager>(relaxed = true)
    private val offlineOperationGate = mockk<OfflineOperationGate>(relaxed = true)
    private val transactionSettings = mockk<TransactionSettingsStorage>(relaxed = true)
    private val wallet = mockk<Wallet>(relaxed = true)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        every { service.transactionRecord } returns record
        every { service.transactionInfoItemFlow } returns emptyFlow()
        every { contactsRepository.contactsFlow } returns MutableStateFlow(emptyList())
        every { poisonAddressManager.poisonDbChangedFlow } returns emptyFlow()
        every { addressLabelManager.labelsChangedFlow } returns emptyFlow()
        every { offlineOperationGate.blockedFlow(wallet) } returns flowOf(false)
        every { transactionSettings.smartMiddleEnabledFlow } returns MutableStateFlow(true)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkAll()
    }

    @Test
    fun cancelBeamTransaction_coreRefuses_reportsThatItIsTooLate() = runTest(dispatcher) {
        coEvery { service.cancelBeam(TRANSACTION_ID) } returns false
        val viewModel = createViewModel()

        viewModel.cancelBeamTransaction(TRANSACTION_ID)
        advanceUntilIdle()

        assertEquals(Res.string.beam_cancel_too_late, viewModel.beamCancelMessage)
    }

    @Test
    fun cancelBeamTransaction_sessionNotReady_reportsThatTheWalletIsNotReady() = runTest(dispatcher) {
        coEvery { service.cancelBeam(TRANSACTION_ID) } throws SendException(Reason.NotReady)
        val viewModel = createViewModel()

        viewModel.cancelBeamTransaction(TRANSACTION_ID)
        advanceUntilIdle()

        assertEquals(Res.string.beam_send_not_ready, viewModel.beamCancelMessage)
    }

    @Test
    fun cancelBeamTransaction_networkUnavailable_reportsThatTheWalletIsNotReady() = runTest(dispatcher) {
        coEvery { service.cancelBeam(TRANSACTION_ID) } throws IllegalStateException("BEAM network unavailable")
        val viewModel = createViewModel()

        viewModel.cancelBeamTransaction(TRANSACTION_ID)
        advanceUntilIdle()

        assertEquals(Res.string.beam_send_not_ready, viewModel.beamCancelMessage)
    }

    @Test
    fun cancelBeamTransaction_walletFailure_reportsTheGenericFailure() = runTest(dispatcher) {
        coEvery { service.cancelBeam(TRANSACTION_ID) } throws SendException(Reason.ExternalFailure)
        val viewModel = createViewModel()

        viewModel.cancelBeamTransaction(TRANSACTION_ID)
        advanceUntilIdle()

        assertEquals(Res.string.beam_wallet_operation_failed, viewModel.beamCancelMessage)
    }

    @Test
    fun cancelBeamTransaction_cancelled_reportsNothingAndClearsAPreviousMessage() = runTest(dispatcher) {
        coEvery { service.cancelBeam(TRANSACTION_ID) } returns false
        val viewModel = createViewModel()
        viewModel.cancelBeamTransaction(TRANSACTION_ID)
        advanceUntilIdle()
        viewModel.onBeamCancelMessageShown()
        assertNull(viewModel.beamCancelMessage)

        coEvery { service.cancelBeam(TRANSACTION_ID) } returns true
        viewModel.cancelBeamTransaction(TRANSACTION_ID)
        advanceUntilIdle()

        assertNull(viewModel.beamCancelMessage)
    }

    @Test
    fun rescan_eachOutcome_isReportedOnceWithoutWaitingForRates() = runTest(dispatcher) {
        coEvery { service.fetchRates() } coAnswers { awaitCancellation() }
        val viewModel = createViewModel()

        TransactionRescanResult.entries.forEach { result ->
            coEvery { service.rescan() } returns result
            viewModel.rescan()
            advanceUntilIdle()
            assertEquals(result, viewModel.rescanResult)
            assertEquals(false, viewModel.rescanning.value)

            viewModel.onRescanResultShown()
            assertNull(viewModel.rescanResult)
        }
    }

    @Test
    fun rescan_running_rowShowsProgressAndSecondTapIsIgnored() = runTest(dispatcher) {
        val shownStates = mutableListOf<TransactionRescanState?>()
        every { service.transactionInfoItemFlow } returns flowOf(infoItem(TransactionRescanState.Available))
        coEvery { factory.getViewItemSections(any()) } answers {
            shownStates += firstArg<TransactionInfoItem>().rescanState
            emptyList()
        }
        val outcome = CompletableDeferred<TransactionRescanResult>()
        coEvery { service.rescan() } coAnswers { outcome.await() }
        val viewModel = createViewModel()

        viewModel.rescan()
        viewModel.rescan()
        advanceUntilIdle()
        assertEquals(TransactionRescanState.Running, shownStates.last())
        coVerify(exactly = 1) { service.rescan() }

        outcome.complete(TransactionRescanResult.Updated)
        advanceUntilIdle()
        assertEquals(TransactionRescanState.Available, shownStates.last())
    }

    private fun infoItem(rescanState: TransactionRescanState?) = TransactionInfoItem(
        record = record,
        externalStatus = null,
        lastBlockInfo = null,
        explorerData = emptyList(),
        rates = emptyMap(),
        hideAmount = false,
        rescanState = rescanState,
    )

    @Test
    fun rebroadcast_eachKitOutcome_storedAndReported() = runTest(dispatcher) {
        val viewModel = createViewModel()
        val outcomes = listOf(
            RebroadcastOutcome.Submitted(3),
            RebroadcastOutcome.Submitted(null),
            RebroadcastOutcome.NoRecipients,
            RebroadcastOutcome.InNetwork,
            RebroadcastOutcome.NotPending,
        )

        outcomes.forEach { outcome ->
            coEvery { service.rebroadcast() } returns outcome
            viewModel.rebroadcast()
            advanceUntilIdle()

            assertEquals(outcome, viewModel.lastRebroadcastOutcome)
            assertEquals(TransactionDeliveryMessage.Rebroadcast(outcome), viewModel.deliveryMessage)
        }
    }

    @Test
    fun rebroadcast_serviceFails_reportsFailureWithError() = runTest(dispatcher) {
        val error = IllegalStateException("kit stopped")
        coEvery { service.rebroadcast() } throws error
        val viewModel = createViewModel()

        viewModel.rebroadcast()
        advanceUntilIdle()

        assertEquals(RebroadcastOutcome.Failed(error), viewModel.lastRebroadcastOutcome)
        assertFalse(viewModel.rebroadcastInProgress)
    }

    @Test
    fun rebroadcast_offlineMode_doesNotReachTheKit() = runTest(dispatcher) {
        every { offlineOperationGate.isBlocked(wallet) } returns true
        val viewModel = createViewModel()

        viewModel.rebroadcast()
        advanceUntilIdle()

        coVerify(exactly = 0) { service.rebroadcast() }
        assertNull(viewModel.lastRebroadcastOutcome)
        assertNull(viewModel.deliveryMessage)
    }

    @Test
    fun init_offlineModeToggled_rebuildsSections() = runTest(dispatcher) {
        val blocked = MutableStateFlow(false)
        every { offlineOperationGate.blockedFlow(wallet) } returns blocked
        every { service.transactionInfoItemFlow } returns MutableStateFlow(mockk<TransactionInfoItem>(relaxed = true))
        createViewModel()
        advanceUntilIdle()

        blocked.value = true
        advanceUntilIdle()

        verify(exactly = 2) { factory.getViewItemSections(any()) }
    }

    @Test
    fun rebroadcast_tappedAgainWhileInFlight_resendsOnce() = runTest(dispatcher) {
        val result = CompletableDeferred<RebroadcastOutcome>()
        coEvery { service.rebroadcast() } coAnswers { result.await() }
        val viewModel = createViewModel()

        viewModel.rebroadcast()
        viewModel.rebroadcast()
        result.complete(RebroadcastOutcome.NoRecipients)
        advanceUntilIdle()

        coVerify(exactly = 1) { service.rebroadcast() }
        assertFalse(viewModel.rebroadcastInProgress)
    }

    @Test
    fun loadDetailsPublicly_tappedAgainWhileInFlight_asksOnceAndReportsNoFailure() = runTest(dispatcher) {
        val answer = CompletableDeferred<Unit>()
        coEvery { service.fetchDetailsPublicly("eu.zec.rocks") } coAnswers { answer.await() }
        val viewModel = createViewModel()

        viewModel.loadDetailsPublicly("eu.zec.rocks")
        viewModel.loadDetailsPublicly("eu.zec.rocks")
        assertTrue(viewModel.detailsLoading)
        answer.complete(Unit)
        advanceUntilIdle()

        coVerify(exactly = 1) { service.fetchDetailsPublicly("eu.zec.rocks") }
        assertFalse(viewModel.detailsLoading)
        assertFalse(viewModel.detailsFailed)
    }

    @Test
    fun loadDetailsPublicly_requestFails_reportsItOnceAndCanBeRepeated() = runTest(dispatcher) {
        coEvery { service.fetchDetailsPublicly("eu.zec.rocks") } throws IllegalStateException("not scanned yet")
        val viewModel = createViewModel()

        viewModel.loadDetailsPublicly("eu.zec.rocks")
        advanceUntilIdle()

        assertTrue(viewModel.detailsFailed)
        assertFalse(viewModel.detailsLoading)
        viewModel.onDetailsFailedShown()
        assertFalse(viewModel.detailsFailed)
    }

    @Test
    fun loadDetailsPublicly_offlineMode_asksNothing() = runTest(dispatcher) {
        every { offlineOperationGate.isBlocked(wallet) } returns true
        val viewModel = createViewModel()

        viewModel.loadDetailsPublicly("eu.zec.rocks")
        advanceUntilIdle()

        coVerify(exactly = 0) { service.fetchDetailsPublicly("eu.zec.rocks") }
    }

    @Test
    fun getRawTransaction_transactionGone_refreshesDeliveryAndReportsIt() = runTest(dispatcher) {
        every { service.getRawTransaction() } returns null
        val viewModel = createViewModel()

        val rawTransaction = viewModel.getRawTransaction()
        advanceUntilIdle()

        assertNull(rawTransaction)
        coVerify(exactly = 1) { service.refreshDelivery() }
        assertEquals(TransactionDeliveryMessage.RawTransactionUnavailable, viewModel.deliveryMessage)
    }

    @Test
    fun onDeliverySheetShown_sheetOpen_refreshesEveryTwoSecondsUntilHidden() = runTest(dispatcher) {
        val viewModel = createViewModel()

        viewModel.onDeliverySheetShown()
        advanceTimeBy(4_001)
        coVerify(exactly = 3) { service.refreshDelivery() }

        viewModel.onDeliverySheetHidden()
        advanceTimeBy(10_000)
        coVerify(exactly = 3) { service.refreshDelivery() }
    }

    private fun createViewModel() = TransactionInfoViewModel(
        service = service,
        factory = factory,
        contactsRepository = contactsRepository,
        balanceHiddenManager = balanceHiddenManager,
        pendingTransactionRepository = pendingTransactionRepository,
        poisonAddressManager = poisonAddressManager,
        addressLabelManager = addressLabelManager,
        offlineOperationGate = offlineOperationGate,
        transactionSettings = transactionSettings,
        wallet = wallet,
    )

    private companion object {
        const val TRANSACTION_ID = "11111111111111111111111111111111"
    }
}
