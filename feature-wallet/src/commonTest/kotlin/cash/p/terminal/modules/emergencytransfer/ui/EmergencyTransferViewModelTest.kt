package cash.p.terminal.modules.emergencytransfer.ui

import cash.p.terminal.core.tryOrNull
import cash.p.terminal.entities.EmergencyTransferAsset
import cash.p.terminal.modules.balance.BalanceViewItemFactory
import cash.p.terminal.modules.emergencytransfer.AssetState
import cash.p.terminal.modules.emergencytransfer.EmergencyDestinationFilter
import cash.p.terminal.modules.emergencytransfer.EmergencyDestinationPreparer
import cash.p.terminal.modules.emergencytransfer.EmergencyTransferEngine
import cash.p.terminal.modules.emergencytransfer.EmergencyTransferPlan
import cash.p.terminal.modules.emergencytransfer.EmergencyTransferPlanner
import cash.p.terminal.modules.emergencytransfer.EmergencyTransferState
import cash.p.terminal.modules.emergencytransfer.FeeLevel
import cash.p.terminal.modules.emergencytransfer.PlanProgress
import cash.p.terminal.modules.emergencytransfer.PlannedAsset
import cash.p.terminal.modules.emergencytransfer.SkipReason
import cash.p.terminal.modules.emergencytransfer.testAccount
import cash.p.terminal.modules.emergencytransfer.testToken
import cash.p.terminal.modules.emergencytransfer.testWallet
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.tokenQueryId
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.entities.Currency
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.math.BigDecimal
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class EmergencyTransferViewModelTest {
    private val source = testAccount("source")
    private val newAccount = testAccount("new")
    private val backedUp = testAccount("backedUp").copy(isBackedUp = true)
    private val notBackedUp = testAccount("notBackedUp")
    private val btc = testWallet(testToken(BlockchainType.Bitcoin), source)
    private val trx = testWallet(testToken(BlockchainType.Tron), source)

    private val accountManager = mockk<IAccountManager>(relaxed = true) {
        every { account(any()) } answers { listOf(source, backedUp, notBackedUp).find { it.id == firstArg() } }
        every { activeAccount } returns source
    }
    private val adapterManager = mockk<IAdapterManager>(relaxed = true)
    private val destinationFilter = mockk<EmergencyDestinationFilter> {
        coEvery { destinations(source) } returns listOf(backedUp, notBackedUp)
    }
    private val preparer = mockk<EmergencyDestinationPreparer> {
        coEvery { newAccount(source) } returns newAccount
    }
    private val sourceChanges = MutableSharedFlow<Set<Wallet>>(extraBufferCapacity = 1)
    private val syncProgress = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val planner = mockk<EmergencyTransferPlanner> {
        every { changes(source) } returns sourceChanges
        every { syncProgress(source) } returns syncProgress
    }
    private val engineState = MutableStateFlow(EmergencyTransferState())
    private val engine = mockk<EmergencyTransferEngine> {
        every { state } returns engineState
        coEvery { activateSource(any()) } just Runs
        every { reconcile(any()) } returns Job()
        every { start(any()) } answers {
            val plan = firstArg<EmergencyTransferPlan>()
            engineState.value = EmergencyTransferState(
                transferId = plan.transferId ?: "transfer",
                assets = plan.assets.associate { it.wallet.tokenQueryId to it.state },
                running = true,
            )
            Job()
        }
    }
    private val balanceViewItemFactory = mockk<BalanceViewItemFactory>(relaxed = true)
    private val itemFactory = EmergencyTransferItemFactory(
        marketKit = mockk { every { coinPrice(any(), any()) } returns null },
        currencyManager = mockk { every { baseCurrency } returns Currency("USD", "$", 2) },
        adapterManager = adapterManager,
        balanceViewItemFactory = balanceViewItemFactory,
    )

    private val main = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(main)
        every { planner.plan(any(), any(), any(), any(), any(), any(), any(), any()) } returns
            answered(listOf(planned(btc), skipped(trx)))
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun init_newWalletPreselected_requiresTermsInFiveSteps() {
        val viewModel = createViewModel()

        assertNull(viewModel.uiState.selectedDestinationId)
        assertTrue(viewModel.uiState.termsRequired)
        assertEquals(5, viewModel.uiState.stepsTotal)
        assertEquals(listOf("backedUp", "notBackedUp"), viewModel.uiState.destinations.map { it.id })
    }

    @Test
    fun selectDestination_walletWithBackup_skipsTerms() {
        val viewModel = createViewModel()

        viewModel.selectDestination(backedUp.id)

        assertFalse(viewModel.uiState.termsRequired)
        assertEquals(4, viewModel.uiState.stepsTotal)
    }

    @Test
    fun selectDestination_walletWithoutBackup_requiresTermsAndClearsChecks() {
        val viewModel = createViewModel()
        viewModel.toggleTerm(0)

        viewModel.selectDestination(notBackedUp.id)

        assertTrue(viewModel.uiState.termsRequired)
        assertTrue(viewModel.uiState.checkedTerms.isEmpty())
    }

    @Test
    fun toggleTerm_allChecked_acceptsUntilOneIsUnchecked() {
        val viewModel = createViewModel()

        repeat(EmergencyTransferUiState.TERMS_COUNT, viewModel::toggleTerm)
        assertTrue(viewModel.uiState.termsAccepted)

        viewModel.toggleTerm(3)
        assertFalse(viewModel.uiState.termsAccepted)
    }

    @Test
    fun loadPlan_newWallet_plansToPreparedAccountAndSplitsSections() {
        val viewModel = createViewModel()

        viewModel.loadPlan()

        verify {
            planner.plan(source, newAccount, FeeLevel.Normal, emptyMap(), true, emptyMap(), emptySet(), emptySet())
        }
        assertEquals(listOf(btc.token), viewModel.uiState.planned.map { it.token })
        assertEquals(listOf(trx.token), viewModel.uiState.skipped.map { it.token })
        assertEquals(newAccount.name, viewModel.uiState.destinationName)
        assertTrue(viewModel.uiState.canStart)
    }

    @Test
    fun loadPlan_sourceNotActive_activatesSourceFirst() {
        every { accountManager.activeAccount } returns backedUp
        val viewModel = createViewModel()

        viewModel.loadPlan()

        coVerifyOrder {
            engine.activateSource(source)
            planner.plan(any(), any(), any(), any(), any(), any(), any(), any())
        }
    }

    @Test
    fun loadPlan_sourceBalanceChangesBeforeStart_replansAfterItSettles() {
        val viewModel = createViewModel()
        viewModel.loadPlan()

        sourceChanges.tryEmit(setOf(btc))
        main.scheduler.advanceUntilIdle()

        verify(exactly = 2) { planner.plan(any(), any(), any(), any(), any(), any(), any(), any()) }
        assertTrue(viewModel.uiState.canStart)
    }

    @Test
    fun loadPlan_sourceBalanceChangesAfterStart_keepsTheStartedPlan() {
        val viewModel = createViewModel()
        viewModel.loadPlan()
        viewModel.start()

        sourceChanges.tryEmit(setOf(btc))
        main.scheduler.advanceUntilIdle()

        verify(exactly = 1) { planner.plan(any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun loadPlan_skippedWalletSyncs_showsItsProgressWithoutReplanning() {
        val syncing = skipped(trx, AssetState.Skipped(SkipReason.Syncing, null))
        every { planner.plan(any(), any(), any(), any(), any(), any(), any(), any()) } returns
            answered(listOf(planned(btc), syncing))
        every { balanceViewItemFactory.syncingText(any()) } returns "100 blocks left"
        val viewModel = createViewModel()
        viewModel.loadPlan()

        every { balanceViewItemFactory.syncingText(any()) } returns "10 blocks left"
        syncProgress.tryEmit(Unit)
        main.scheduler.advanceUntilIdle()

        val status = viewModel.uiState.skipped.single().status
        assertEquals(AssetStatus.Skipped(SkipReason.Syncing, "10 blocks left"), status)
        verify(exactly = 1) { planner.plan(any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun init_sourceAccountGone_closesWithoutPlanning() {
        val viewModel = tryOrNull { createViewModel(EmergencyTransferInput("gone", retry())) }

        assertTrue(viewModel?.uiState?.closed == true)
        verify(exactly = 0) { planner.plan(any(), any(), any(), any(), any(), any(), any(), any()) }
        coVerify(exactly = 0) { engine.activateSource(any()) }
    }

    @Test
    fun engineState_preparationFailed_staysOnConfirmWithErrorAndCanStartAgain() {
        val viewModel = createViewModel()
        viewModel.loadPlan()
        viewModel.start()

        engineState.value = engineState.value.copy(running = false, preparationFailed = true)

        assertNull(viewModel.uiState.report)
        assertTrue(viewModel.uiState.preparationFailed)
        assertTrue(viewModel.uiState.canStart)
    }

    @Test
    fun engineState_sendTimeAmountKnown_progressShowsIt() {
        val viewModel = createViewModel()
        viewModel.loadPlan()
        viewModel.start()

        engineState.value = engineState.value.copy(amounts = mapOf(btc.tokenQueryId to BigDecimal("0.5")))

        assertEquals(listOf(BigDecimal("0.5")), viewModel.uiState.progress.map { it.amount })
    }

    @Test
    fun finishEmpty_retryWithNothingPlanned_reconcilesTheStoredTransfer() {
        every { planner.plan(any(), any(), any(), any(), any(), any(), any(), any()) } returns
            answered(listOf(skipped(trx)))
        val viewModel = createViewModel(EmergencyTransferInput(source.id, retry()))

        viewModel.finishEmpty()

        verify { engine.reconcile(match { it.transferId == "old" && it.assets == listOf(skipped(trx)) }) }
    }

    @Test
    fun setHighFee_enabled_replansWithHighFee() {
        val viewModel = createViewModel()
        viewModel.selectDestination(backedUp.id)
        viewModel.loadPlan()

        viewModel.setHighFee(true)

        verify { planner.plan(source, backedUp, FeeLevel.High, emptyMap(), false, emptyMap(), emptySet(), emptySet()) }
        assertTrue(viewModel.uiState.highFee)
    }

    @Test
    fun canStart_nothingPlanned_false() {
        every { planner.plan(any(), any(), any(), any(), any(), any(), any(), any()) } returns
            answered(listOf(skipped(trx)))
        val viewModel = createViewModel()

        viewModel.loadPlan()

        assertFalse(viewModel.uiState.canStart)
        assertFalse(viewModel.start())
        verify(exactly = 0) { engine.start(any()) }
    }

    @Test
    fun loadPlan_anotherTransferRunning_switchesTheWalletOnlyAfterItEnds() {
        engineState.value = EmergencyTransferState(transferId = "other", running = true)
        val viewModel = createViewModel()

        viewModel.loadPlan()
        coVerify(exactly = 0) { engine.activateSource(any()) }
        engineState.value = engineState.value.copy(running = false)

        coVerify { engine.activateSource(source) }
    }

    @Test
    fun canStart_anotherTransferRunning_false() {
        engineState.value = EmergencyTransferState(transferId = "other", running = true)
        val viewModel = createViewModel()

        viewModel.loadPlan()

        assertFalse(viewModel.uiState.canStart)
    }

    @Test
    fun start_calledTwice_startsEngineOnce() {
        val viewModel = createViewModel()
        viewModel.loadPlan()

        assertTrue(viewModel.start())
        assertFalse(viewModel.start())

        verify(exactly = 1) { engine.start(any()) }
    }

    @Test
    fun engineState_ownTransferProgresses_mapsStatusesAndOpensReportWhenDone() {
        val viewModel = createViewModel()
        viewModel.loadPlan()
        viewModel.start()
        assertEquals(listOf<AssetStatus>(AssetStatus.Pending), viewModel.uiState.progress.map { it.status })
        assertTrue(viewModel.uiState.sending)

        engineState.value = engineState.value.copy(assets = mapOf(btc.tokenQueryId to AssetState.Sending))
        assertEquals(listOf<AssetStatus>(AssetStatus.Sending), viewModel.uiState.progress.map { it.status })
        assertNull(viewModel.uiState.report)

        engineState.value = engineState.value.copy(
            assets = mapOf(btc.tokenQueryId to AssetState.Unacknowledged(listOf("hash"))),
            running = false,
        )
        assertEquals(listOf<AssetStatus>(AssetStatus.Unacknowledged), viewModel.uiState.progress.map { it.status })
        assertFalse(viewModel.uiState.sending)
        assertEquals(EmergencyReportInput(newAccount.id, "transfer", 5), viewModel.uiState.report)
    }

    @Test
    fun init_retry_plansRestToStoredDestinationWithoutTerms() {
        val retry = retry()
        val plan = slot<EmergencyTransferPlan>()
        every { engine.start(capture(plan)) } returns Job()

        val viewModel = createViewModel(EmergencyTransferInput(source.id, retry))
        viewModel.start()

        verify {
            planner.plan(source, backedUp, FeeLevel.High, retry.storedAssets, false, emptyMap(), emptySet(), emptySet())
        }
        assertFalse(viewModel.uiState.termsRequired)
        assertEquals("old", plan.captured.transferId)
    }

    @Test
    fun init_retryDestinationNoLongerOffered_nothingPlannedAndDestinationUnavailable() {
        coEvery { destinationFilter.destinations(source) } returns listOf(notBackedUp)

        val viewModel = createViewModel(EmergencyTransferInput(source.id, retry()))

        assertTrue(viewModel.uiState.destinationUnavailable)
        assertTrue(viewModel.uiState.planned.isEmpty())
        verify(exactly = 0) { planner.plan(any(), any(), any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun loadPlan_tonWalletBusy_replansWhenTheWaitEnds() {
        val busy = skipped(trx, AssetState.Skipped(SkipReason.Busy, "120"))
        every { planner.plan(any(), any(), any(), any(), any(), any(), any(), any()) } returnsMany
            listOf(answered(listOf(busy)), answered(listOf(planned(trx))))
        val viewModel = createViewModel()
        viewModel.loadPlan()

        main.scheduler.advanceTimeBy(120.seconds)
        main.scheduler.runCurrent()

        verify(exactly = 2) { planner.plan(any(), any(), any(), any(), any(), any(), any(), any()) }
        assertTrue(viewModel.uiState.canStart)
    }

    @Test
    fun loadPlan_oneNetworkNotAnswering_listsItAndStartsWithTheRest() {
        val waiting = skipped(trx, AssetState.Skipped(SkipReason.NoResponse))
        every { planner.plan(any(), any(), any(), any(), any(), any(), any(), any()) } returns flow {
            emit(PlanProgress(listOf(planned(btc), waiting), mapOf(trx to true)))
            awaitCancellation()
        }
        val started = slot<EmergencyTransferPlan>()
        every { engine.start(capture(started)) } returns Job()
        val viewModel = createViewModel()
        viewModel.loadPlan()

        assertEquals(listOf(AssetStatus.Quoting(retrying = true)), viewModel.uiState.quoting.map { it.status })
        assertEquals(1, viewModel.uiState.planned.size)
        assertTrue(viewModel.uiState.skipped.isEmpty())
        assertTrue(viewModel.start())
        assertEquals(waiting.state, started.captured.assets.single { it.wallet == trx }.state)
    }

    @Test
    fun loadPlan_oneWalletChanges_requotesOnlyItOverTheLastQuotes() {
        val viewModel = createViewModel()
        viewModel.loadPlan()

        sourceChanges.tryEmit(setOf(btc))
        main.scheduler.advanceTimeBy(3.seconds)

        val earlier = mapOf(btc to planned(btc), trx to skipped(trx))
        verify { planner.plan(any(), any(), any(), any(), any(), earlier, setOf(trx), emptySet()) }
    }

    @Test
    fun loadPlan_roundCutShort_takesOverWhatItHadNotAnswered() {
        val cutShort = flow {
            emit(PlanProgress(listOf(planned(btc), skipped(trx)), mapOf(trx to false), setOf(btc)))
            awaitCancellation()
        }
        every { planner.plan(any(), any(), any(), any(), any(), any(), any(), any()) } returnsMany
            listOf(cutShort, answered(listOf(planned(btc), skipped(trx))))
        val viewModel = createViewModel()
        viewModel.loadPlan()

        sourceChanges.tryEmit(setOf(testWallet(testToken(BlockchainType.Ethereum), source)))
        main.scheduler.advanceTimeBy(3.seconds)

        verify {
            planner.plan(any(), any(), any(), any(), any(), mapOf(btc to planned(btc)), setOf(btc), setOf(trx))
        }
    }

    @Test
    fun loadPlan_unansweredWalletChanges_asksItAnew() {
        val cutShort = flow {
            emit(PlanProgress(listOf(planned(btc), skipped(trx)), mapOf(trx to false), setOf(btc)))
            awaitCancellation()
        }
        every { planner.plan(any(), any(), any(), any(), any(), any(), any(), any()) } returnsMany
            listOf(cutShort, answered(listOf(planned(btc), skipped(trx))))
        val viewModel = createViewModel()
        viewModel.loadPlan()

        sourceChanges.tryEmit(setOf(trx))
        main.scheduler.advanceTimeBy(3.seconds)

        verify { planner.plan(any(), any(), any(), any(), any(), any(), setOf(btc), emptySet()) }
    }

    @Test
    fun loadPlan_walletChangesWhileItsQuoteIsOut_asksItAgain() {
        val quoteOut = CompletableDeferred<Unit>()
        val assets = listOf(planned(btc), skipped(trx))
        val first = flow {
            emit(PlanProgress(assets, mapOf(trx to false), setOf(btc)))
            quoteOut.await()
            emit(PlanProgress(assets, emptyMap(), setOf(btc, trx)))
        }
        every { planner.plan(any(), any(), any(), any(), any(), any(), any(), any()) } returnsMany
            listOf(first, answered(assets))
        val viewModel = createViewModel()
        viewModel.loadPlan()

        sourceChanges.tryEmit(setOf(trx))
        quoteOut.complete(Unit)
        main.scheduler.advanceTimeBy(3.seconds)

        verify { planner.plan(any(), any(), any(), any(), any(), any(), setOf(btc), emptySet()) }
    }

    private fun answered(assets: List<PlannedAsset>) =
        flowOf(PlanProgress(assets, emptyMap(), assets.map { it.wallet }.toSet()))

    private fun createViewModel(input: EmergencyTransferInput = EmergencyTransferInput(source.id)) =
        EmergencyTransferViewModel(input, accountManager, destinationFilter, preparer, planner, engine, itemFactory)

    private fun retry() = EmergencyTransferRetry(
        transferId = "old",
        destinationAccountId = backedUp.id,
        storedAssets = mapOf(
            btc.tokenQueryId to EmergencyTransferAsset("old", btc.tokenQueryId, "address", null, null),
        ),
        feeLevel = FeeLevel.High,
    )

    private fun planned(wallet: Wallet) = PlannedAsset(
        wallet = wallet,
        destinationAddress = "address",
        destinationTokenQueryId = wallet.tokenQueryId,
        destinationToken = wallet.token,
        sourceAddress = "source",
        state = AssetState.Planned(BigDecimal.ONE, BigDecimal("0.0001"), wallet.token, null),
        lockedAmount = BigDecimal.ZERO,
    )

    private fun skipped(
        wallet: Wallet,
        state: AssetState.Skipped = AssetState.Skipped(SkipReason.NotEnoughForFee, "TRX"),
    ) = PlannedAsset(
        wallet = wallet,
        destinationAddress = null,
        destinationTokenQueryId = null,
        destinationToken = null,
        sourceAddress = null,
        state = state,
        lockedAmount = BigDecimal.ZERO,
    )
}
