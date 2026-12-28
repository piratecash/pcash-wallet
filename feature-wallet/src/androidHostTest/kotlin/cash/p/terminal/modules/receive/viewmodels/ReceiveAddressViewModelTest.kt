package cash.p.terminal.modules.receive.viewmodels

import cash.p.terminal.core.adapters.zcash.ZcashAdapter
import androidx.lifecycle.ViewModelStore
import cash.p.beam.BeamAddress
import cash.p.beam.BeamAddressType
import cash.p.beam.BeamNetwork
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.modules.receive.ReceiveModule
import io.horizontalsystems.core.Translator
import cash.p.terminal.ui_compose.entities.ViewState
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAdapter
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.IReceiveAdapter
import cash.p.terminal.wallet.ReceiveAccountStatus
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.entities.TonWalletVersion
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.reactivex.processors.PublishProcessor
import junit.framework.TestCase.assertEquals
import junit.framework.TestCase.assertFalse
import junit.framework.TestCase.assertNull
import junit.framework.TestCase.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.seconds
import java.math.BigDecimal
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.beam_receive_regular_alert
import cash.p.terminal.resources.tron_controlled_by_others_warning
import cash.p.terminal.resources.zcash_receive_post_quantum_server_unsupported
import cash.p.terminal.resources.zcash_receive_shielded_sapling_only
import cash.p.terminal.wallet.MnemonicScheme

@OptIn(ExperimentalCoroutinesApi::class)
class ReceiveAddressViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val testScope = TestScope(dispatcher)
    private val testDispatcherProvider = TestDispatcherProvider(dispatcher, testScope)
    private val viewModelStore = ViewModelStore()

    private val adapterManager = mockk<IAdapterManager>(relaxed = true)
    private val adapter = mockk<IReceiveAdapter>(relaxed = true)
    private val initializationInProgress = MutableStateFlow(false)
    private val adaptersReady = PublishProcessor.create<Map<Wallet, IAdapter>>()

    private val account = mockk<Account> {
        every { isWatchAccount } returns false
    }
    private val coin = mockk<Coin> {
        every { code } returns "ZEC"
    }
    private val blockchain = mockk<Blockchain> {
        every { name } returns "Zcash"
    }
    private val token = mockk<Token>(relaxed = true) {
        every { this@mockk.blockchain } returns this@ReceiveAddressViewModelTest.blockchain
        every { blockchainType } returns BlockchainType.Zcash
        every { type } returns TokenType.Native
    }
    private val wallet = mockk<Wallet>(relaxed = true) {
        every { this@mockk.account } returns this@ReceiveAddressViewModelTest.account
        every { this@mockk.coin } returns this@ReceiveAddressViewModelTest.coin
        every { this@mockk.token } returns this@ReceiveAddressViewModelTest.token
    }

    @Before
    fun setup() {
        Dispatchers.setMain(dispatcher)
        every { adapterManager.adaptersReadyObservable } returns adaptersReady
        every { adapterManager.initializationInProgressFlow } returns initializationInProgress
        every { adapterManager.getReceiveAdapterForWallet(wallet) } returns null
        coEvery { adapterManager.getReceiveAddressForWallet(wallet) } returns null
        every { adapter.receiveAddress } returns ADAPTER_ADDRESS
        every { adapter.isMainNet } returns true
        every { adapter.isAddressHistorySupported } returns false
        every { adapter.usedAddresses(any()) } returns emptyList()
        coEvery { adapter.accountStatus(any()) } returns ReceiveAccountStatus.Active
        // The default IReceiveAdapter behaviour every non-Zcash adapter keeps.
        every { adapter.freshReceiveAddressChanges } returns flowOf(Unit)
        coEvery { adapter.freshReceiveAddress() } returns ADAPTER_ADDRESS
    }

    @After
    fun tearDown() {
        viewModelStore.clear()
        Dispatchers.resetMain()
    }

    private fun createViewModel(
        wallet: Wallet = this.wallet,
        beamAddressProvider: BeamReceiveAddressProvider? = null,
    ): ReceiveAddressViewModel {
        val viewModel = ReceiveAddressViewModel(
            wallet = wallet,
            adapterManager = adapterManager,
            dispatcherProvider = testDispatcherProvider,
            beamAddressProvider = beamAddressProvider,
        )
        viewModelStore.put("receive-address-${viewModelStore.keys().size}", viewModel)
        return viewModel
    }

    @Test
    fun setData_adapterMissingWhileInitializing_showsLoading() = runTest(dispatcher) {
        initializationInProgress.value = true

        val viewModel = createViewModel()
        advanceUntilIdle()

        assertEquals(ViewState.Loading, viewModel.uiState.viewState)
    }

    @Test
    fun setData_adapterMissingAfterInitFinished_showsError() = runTest(dispatcher) {
        val viewModel = createViewModel()
        advanceUntilIdle()

        assertTrue(viewModel.uiState.viewState is ViewState.Error)
    }

    @Test
    fun init_watchAccount_leavesAlertTextToTheScreen() = runTest(dispatcher) {
        every { account.isWatchAccount } returns true

        val viewModel = createViewModel()
        advanceUntilIdle()

        assertEquals(true, viewModel.uiState.watchAccount)
        assertEquals(null, viewModel.uiState.alertText)
    }

    @Test
    fun setData_adapterMissingButFallbackAddressAvailable_showsSuccessWithAddress() =
        runTest(dispatcher) {
            coEvery { adapterManager.getReceiveAddressForWallet(wallet) } returns FALLBACK_ADDRESS

            val viewModel = createViewModel()
            advanceUntilIdle()

            assertEquals(ViewState.Success, viewModel.uiState.viewState)
            assertEquals(FALLBACK_ADDRESS, viewModel.uiState.address)
            assertEquals(null, viewModel.uiState.beamReceiveType)
        }

    @Test
    fun setData_accountStatusThrows_keepsSuccessAndAssumesActive() = runTest(dispatcher) {
        every { adapterManager.getReceiveAdapterForWallet(wallet) } returns adapter
        coEvery { adapter.accountStatus(any()) } throws IllegalStateException("no network")

        val viewModel = createViewModel()
        advanceUntilIdle()

        assertEquals(ViewState.Success, viewModel.uiState.viewState)
        assertEquals(ADAPTER_ADDRESS, viewModel.uiState.address)
        assertEquals(false, viewModel.uiState.showTronAlert)
    }

    @Test
    fun setData_accountNotActive_keepsSuccessAndShowsNotActive() = runTest(dispatcher) {
        every { adapterManager.getReceiveAdapterForWallet(wallet) } returns adapter
        coEvery { adapter.accountStatus(any()) } returns ReceiveAccountStatus.NotActive

        val viewModel = createViewModel()
        advanceUntilIdle()

        assertEquals(ViewState.Success, viewModel.uiState.viewState)
        assertEquals(true, viewModel.uiState.showTronAlert)
        assertEquals(listOf(ReceiveModule.AdditionalData.AccountNotActive), viewModel.uiState.additionalItems)
        assertEquals(null, viewModel.uiState.alertText)
    }

    @Test
    fun setData_zcashShieldedWallet_warnsThatOnlySaplingTransfersArrive() = runTest(dispatcher) {
        every { token.type } returns TokenType.AddressSpecTyped(TokenType.AddressSpecType.Shielded)
        coEvery { adapterManager.getReceiveAddressForWallet(wallet) } returns FALLBACK_ADDRESS

        val viewModel = createViewModel()
        advanceUntilIdle()

        val alertText = viewModel.uiState.alertText as? ReceiveModule.AlertText.Normal
        assertEquals(Translator.getString(Res.string.zcash_receive_shielded_sapling_only), alertText?.content)
    }

    @Test
    fun setData_zcashPostQuantumOnServerWithoutPostQuantum_warnsThatPaymentsStayUnseen() =
        postQuantumTest({ false }) { viewModel ->
            assertEquals(postQuantumUnsupportedText, viewModel.normalAlert)
        }

    @Test
    fun setData_zcashPostQuantumOnServerWithPostQuantum_showsNoAlert() = postQuantumTest({ true }) { viewModel ->
        assertNull(viewModel.uiState.alertText)
    }

    @Test
    fun pollPostQuantumHistory_serverRefusesAfterOpen_warningAppears() {
        var historyAvailable = true
        postQuantumTest({ historyAvailable }) { viewModel ->
            assertNull(viewModel.uiState.alertText)

            historyAvailable = false
            advanceTimeBy(10.seconds)
            runCurrent()

            assertEquals(postQuantumUnsupportedText, viewModel.normalAlert)
        }
    }

    @Test
    fun pollPostQuantumHistory_sessionReleasedAfterWarning_warningStays() {
        var historyAvailable = false
        postQuantumTest({ historyAvailable }) { viewModel ->
            historyAvailable = true
            advanceTimeBy(10.seconds)
            runCurrent()

            assertEquals(postQuantumUnsupportedText, viewModel.normalAlert)
        }
    }

    private val ReceiveAddressViewModel.normalAlert: String?
        get() = (uiState.alertText as? ReceiveModule.AlertText.Normal)?.content

    private val postQuantumUnsupportedText: String
        get() = Translator.getString(Res.string.zcash_receive_post_quantum_server_unsupported)

    // The history check polls forever: the view model is cleared inside runTest, or its cleanup never ends.
    private fun postQuantumTest(
        historyAvailable: () -> Boolean,
        block: suspend TestScope.(ReceiveAddressViewModel) -> Unit,
    ) = runTest(dispatcher) {
        every { token.type } returns TokenType.AddressSpecTyped(TokenType.AddressSpecType.PostQuantum)
        val zcashAdapter = mockk<ZcashAdapter>(relaxed = true) {
            every { receiveAddress } returns ADAPTER_ADDRESS
            every { freshReceiveAddressChanges } returns flowOf(Unit)
            coEvery { freshReceiveAddress() } returns ADAPTER_ADDRESS
            coEvery { accountStatus(any()) } returns ReceiveAccountStatus.Active
            coEvery { postQuantumHistoryAvailable() } answers { historyAvailable() }
        }
        every { adapterManager.getReceiveAdapterForWallet(wallet) } returns zcashAdapter
        try {
            val viewModel = createViewModel()
            runCurrent()
            block(viewModel)
        } finally {
            viewModelStore.clear()
        }
    }

    @Test
    fun setData_accountControlledByOthers_showsWarningAlertWithoutNotActive() = runTest(dispatcher) {
        every { adapterManager.getReceiveAdapterForWallet(wallet) } returns adapter
        coEvery { adapter.accountStatus(any()) } returns ReceiveAccountStatus.ControlledByOthers

        val viewModel = createViewModel()
        advanceUntilIdle()

        val alertText = viewModel.uiState.alertText as? ReceiveModule.AlertText.Normal
        assertEquals(Translator.getString(Res.string.tron_controlled_by_others_warning), alertText?.content)
        assertFalse(viewModel.uiState.showTronAlert)
        assertEquals(emptyList<ReceiveModule.AdditionalData>(), viewModel.uiState.additionalItems)
    }

    @Test
    fun setData_checkFailsAfterControlledByOthers_keepsAlert() = runTest(dispatcher) {
        every { adapterManager.getReceiveAdapterForWallet(wallet) } returns adapter
        coEvery { adapter.accountStatus(any()) } returns
            ReceiveAccountStatus.ControlledByOthers andThenThrows IllegalStateException("no network")
        val viewModel = createViewModel()
        advanceUntilIdle()

        adaptersReady.onNext(emptyMap())
        advanceUntilIdle()

        coVerify(exactly = 2) { adapter.accountStatus(any()) }
        val alertText = viewModel.uiState.alertText as? ReceiveModule.AlertText.Normal
        assertEquals(Translator.getString(Res.string.tron_controlled_by_others_warning), alertText?.content)
    }

    @Test
    fun setData_checkFailsAfterNotActive_dropsInactiveAlert() = runTest(dispatcher) {
        every { adapterManager.getReceiveAdapterForWallet(wallet) } returns adapter
        coEvery { adapter.accountStatus(any()) } returns
            ReceiveAccountStatus.NotActive andThenThrows IllegalStateException("no network")
        val viewModel = createViewModel()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.showTronAlert)

        adaptersReady.onNext(emptyMap())
        advanceUntilIdle()

        assertFalse(viewModel.uiState.showTronAlert)
    }

    @Test
    fun setData_accountActive_showsNoAccountWarnings() = runTest(dispatcher) {
        every { adapterManager.getReceiveAdapterForWallet(wallet) } returns adapter

        val viewModel = createViewModel()
        advanceUntilIdle()

        assertEquals(null, viewModel.uiState.alertText)
        assertFalse(viewModel.uiState.showTronAlert)
        assertEquals(emptyList<ReceiveModule.AdditionalData>(), viewModel.uiState.additionalItems)
    }

    @Test
    fun initializationFinished_adapterAppears_replacesFallbackWithAdapterAddress() =
        runTest(dispatcher) {
            initializationInProgress.value = true
            coEvery { adapterManager.getReceiveAddressForWallet(wallet) } returns FALLBACK_ADDRESS

            val viewModel = createViewModel()
            advanceUntilIdle()
            assertEquals(FALLBACK_ADDRESS, viewModel.uiState.address)

            every { adapterManager.getReceiveAdapterForWallet(wallet) } returns adapter
            initializationInProgress.value = false
            advanceUntilIdle()

            assertEquals(ViewState.Success, viewModel.uiState.viewState)
            assertEquals(ADAPTER_ADDRESS, viewModel.uiState.address)
        }

    @Test
    fun setData_beforeTheFreshAddressArrives_showsTheStaticAddressWithoutSuspendingOnTheSdk() = runTest(dispatcher) {
        every { adapterManager.getReceiveAdapterForWallet(wallet) } returns adapter
        coEvery { adapter.freshReceiveAddress() } coAnswers { CompletableDeferred<String>().await() }

        val viewModel = createViewModel()
        advanceUntilIdle()

        assertEquals(ViewState.Success, viewModel.uiState.viewState)
        assertEquals(ADAPTER_ADDRESS, viewModel.uiState.address)
    }

    @Test
    fun setData_freshAddressArrivesLater_replacesTheAddress() = runTest(dispatcher) {
        every { adapterManager.getReceiveAdapterForWallet(wallet) } returns adapter
        val fresh = CompletableDeferred<String>()
        coEvery { adapter.freshReceiveAddress() } coAnswers { fresh.await() }

        val viewModel = createViewModel()
        advanceUntilIdle()
        assertEquals(ADAPTER_ADDRESS, viewModel.uiState.address)

        fresh.complete(VERIFIED_ADDRESS)
        advanceUntilIdle()

        assertEquals(VERIFIED_ADDRESS, viewModel.uiState.address)
        assertEquals(VERIFIED_ADDRESS, viewModel.uiState.uri)
    }

    @Test
    fun setData_freshAddressJobFails_keepsTheShownAddress() = runTest(dispatcher) {
        every { adapterManager.getReceiveAdapterForWallet(wallet) } returns adapter
        coEvery { adapter.freshReceiveAddress() } throws IllegalStateException("boom")

        val viewModel = createViewModel()
        advanceUntilIdle()

        assertEquals(ViewState.Success, viewModel.uiState.viewState)
        assertEquals(ADAPTER_ADDRESS, viewModel.uiState.address)
    }

    @Test
    fun setData_discoveryCompletesWhileTheScreenIsOpen_replacesTheFallbackWithTheDerivedAddress() =
        runTest(dispatcher) {
            every { adapterManager.getReceiveAdapterForWallet(wallet) } returns adapter
            val changes = MutableSharedFlow<Unit>(replay = 1)
            changes.tryEmit(Unit)
            every { adapter.freshReceiveAddressChanges } returns changes
            var callCount = 0
            coEvery { adapter.freshReceiveAddress() } coAnswers {
                callCount++
                if (callCount == 1) ADAPTER_ADDRESS else VERIFIED_ADDRESS
            }

            val viewModel = createViewModel()
            advanceUntilIdle()
            assertEquals(ADAPTER_ADDRESS, viewModel.uiState.address)

            changes.emit(Unit)
            advanceUntilIdle()

            assertEquals(VERIFIED_ADDRESS, viewModel.uiState.address)
        }

    @Test
    fun setData_sessionAcquiredAfterAFailedOpen_replacesTheFallbackWhenTheWalkCompletes() = runTest(dispatcher) {
        every { adapterManager.getReceiveAdapterForWallet(wallet) } returns adapter
        val changes = MutableSharedFlow<Unit>(replay = 1)
        changes.tryEmit(Unit)
        every { adapter.freshReceiveAddressChanges } returns changes
        var callCount = 0
        coEvery { adapter.freshReceiveAddress() } coAnswers {
            callCount++
            if (callCount == 1) throw IllegalStateException("Zcash wallet session is unavailable")
            else VERIFIED_ADDRESS
        }

        val viewModel = createViewModel()
        advanceUntilIdle()
        assertEquals(ADAPTER_ADDRESS, viewModel.uiState.address)

        changes.emit(Unit)
        advanceUntilIdle()

        assertEquals(VERIFIED_ADDRESS, viewModel.uiState.address)
    }

    @Test
    fun setData_onErrorClick_startsTheFreshAddressJob() = runTest(dispatcher) {
        every { adapterManager.getReceiveAdapterForWallet(wallet) } returns adapter
        every { adapter.usedAddresses(false) } throws IllegalStateException("boom")

        val viewModel = createViewModel()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.viewState is ViewState.Error)

        every { adapter.usedAddresses(false) } returns emptyList()
        viewModel.onErrorClick()
        advanceUntilIdle()

        assertEquals(ViewState.Success, viewModel.uiState.viewState)
        coVerify(atLeast = 1) { adapter.freshReceiveAddress() }
    }

    @Test
    fun setData_freshAddressDiffersFromTheStaticOne_showsTheSelectorAnswer() = runTest(dispatcher) {
        every { adapterManager.getReceiveAdapterForWallet(wallet) } returns adapter
        coEvery { adapter.freshReceiveAddress() } returns DERIVED_ADDRESS

        val viewModel = createViewModel()
        advanceUntilIdle()

        assertEquals(DERIVED_ADDRESS, viewModel.uiState.address)
    }

    @Test
    fun setData_freshAddressEqualsTheStaticOne_showsTheStaticAddress() = runTest(dispatcher) {
        every { adapterManager.getReceiveAdapterForWallet(wallet) } returns adapter
        coEvery { adapter.freshReceiveAddress() } returns ADAPTER_ADDRESS

        val viewModel = createViewModel()
        advanceUntilIdle()

        assertEquals(ADAPTER_ADDRESS, viewModel.uiState.address)
    }

    @Test
    fun setData_calledAgain_cancelsTheEarlierFreshAddressJob() = runTest(dispatcher) {
        every { adapterManager.getReceiveAdapterForWallet(wallet) } returns adapter
        var callCount = 0
        coEvery { adapter.freshReceiveAddress() } coAnswers {
            callCount++
            if (callCount == 1) awaitCancellation() else VERIFIED_ADDRESS
        }

        val viewModel = createViewModel()
        advanceUntilIdle()

        adaptersReady.onNext(emptyMap())
        advanceUntilIdle()

        assertEquals(2, callCount)
        assertEquals(VERIFIED_ADDRESS, viewModel.uiState.address)
    }

    @Test
    fun setData_calledAgainWhileTheFreshAddressIsBeingApplied_showsTheLaterRendersAddress() = runTest(dispatcher) {
        every { adapterManager.getReceiveAdapterForWallet(wallet) } returns adapter
        val activation = CompletableDeferred<ReceiveAccountStatus>()
        coEvery { adapter.accountStatus(VERIFIED_ADDRESS) } coAnswers { activation.await() }
        var callCount = 0
        coEvery { adapter.freshReceiveAddress() } coAnswers {
            if (++callCount == 1) VERIFIED_ADDRESS else awaitCancellation()
        }
        val viewModel = createViewModel()
        advanceUntilIdle()

        adaptersReady.onNext(emptyMap())
        activation.complete(ReceiveAccountStatus.Active)
        advanceUntilIdle()

        assertEquals(ADAPTER_ADDRESS, viewModel.uiState.address)
    }

    @Test
    fun setData_adapterVanishesAfterAVerifiedAnswer_keepsTheVerifiedAddressInsteadOfTheFallback() = runTest(dispatcher) {
        every { adapterManager.getReceiveAdapterForWallet(wallet) } returns adapter
        coEvery { adapter.freshReceiveAddress() } returns VERIFIED_ADDRESS
        val viewModel = createViewModel()
        advanceUntilIdle()
        assertEquals(VERIFIED_ADDRESS, viewModel.uiState.address)

        every { adapterManager.getReceiveAdapterForWallet(wallet) } returns null
        coEvery { adapterManager.getReceiveAddressForWallet(wallet) } returns ADAPTER_ADDRESS
        adaptersReady.onNext(emptyMap())
        advanceUntilIdle()

        val published = viewModel.uiState
        assertEquals(ViewState.Success, published.viewState)
        assertEquals(VERIFIED_ADDRESS, published.address)
    }

    @Test
    fun setData_activationCheckStillPending_publishesSuccessWithTheAddressAlreadyShown() = runTest(dispatcher) {
        Dispatchers.setMain(StandardTestDispatcher(dispatcher.scheduler))
        every { adapterManager.getReceiveAdapterForWallet(wallet) } returns adapter
        val probe = CompletableDeferred<ReceiveAccountStatus>()
        coEvery { adapter.accountStatus(any()) } coAnswers { probe.await() }
        val viewModel = createViewModel()

        runCurrent()
        assertEquals(ViewState.Success, viewModel.uiState.viewState)
        assertEquals(ADAPTER_ADDRESS, viewModel.uiState.address)

        probe.complete(ReceiveAccountStatus.NotActive)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.showTronAlert)
    }

    @Test
    fun setData_publishedWhileTheAdapterIsStillBeingRead_neverPairsSuccessWithAnEmptyAddress() = runTest(dispatcher) {
        // The collector runs on a real worker so it can be held inside the adapter read while Main publishes.
        Dispatchers.setMain(StandardTestDispatcher(dispatcher.scheduler))
        val worker = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        every { adapterManager.getReceiveAdapterForWallet(wallet) } returns adapter
        val readingAddress = CountDownLatch(1)
        val releaseRead = CountDownLatch(1)
        val childStarted = CountDownLatch(1)
        every { adapter.receiveAddress } answers {
            readingAddress.countDown()
            releaseRead.await(5, TimeUnit.SECONDS)
            ADAPTER_ADDRESS
        }
        coEvery { adapter.freshReceiveAddress() } coAnswers {
            childStarted.countDown()
            ADAPTER_ADDRESS
        }
        val viewModel = ReceiveAddressViewModel(
            wallet = wallet,
            adapterManager = adapterManager,
            dispatcherProvider = TestDispatcherProvider(worker, testScope),
        )
        viewModelStore.put("receive-address", viewModel)

        try {
            assertTrue(readingAddress.await(5, TimeUnit.SECONDS))
            runCurrent()
            val published = viewModel.uiState
            assertFalse(
                "success published with an empty address",
                published.viewState == ViewState.Success && published.address.isEmpty(),
            )

            releaseRead.countDown()
            assertTrue(childStarted.await(5, TimeUnit.SECONDS))
            runCurrent()
            assertEquals(ViewState.Success, viewModel.uiState.viewState)
            assertEquals(ADAPTER_ADDRESS, viewModel.uiState.address)
        } finally {
            // Work left on the worker would reach Main after tearDown resets it and fail the next test.
            viewModelStore.clear()
            withContext(worker) {}
            worker.close()
        }
    }

    @Test
    fun setData_calledAgainAfterAFailedActivationCheck_probesTheUnchangedAddressAgain() = runTest(dispatcher) {
        every { adapterManager.getReceiveAdapterForWallet(wallet) } returns adapter
        coEvery { adapter.accountStatus(any()) } throws IllegalStateException("no network") andThen ReceiveAccountStatus.NotActive
        val viewModel = createViewModel()
        advanceUntilIdle()
        assertFalse(viewModel.uiState.showTronAlert)

        adaptersReady.onNext(emptyMap())
        advanceUntilIdle()

        assertTrue(viewModel.uiState.showTronAlert)
    }

    @Test
    fun setData_usedAddressesThrows_showsTheErrorStateAndKeepsCollecting() = runTest(dispatcher) {
        every { adapterManager.getReceiveAdapterForWallet(wallet) } returns adapter
        every { adapter.usedAddresses(false) } throws IllegalStateException("boom")

        val viewModel = createViewModel()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.viewState is ViewState.Error)

        every { adapter.usedAddresses(false) } returns emptyList()
        adaptersReady.onNext(emptyMap())
        advanceUntilIdle()

        assertEquals(ViewState.Success, viewModel.uiState.viewState)
    }

    @Test
    fun setData_cancelledWhileAwaitingTheReceiveAddress_propagatesTheCancellation() = runTest(dispatcher) {
        every { adapterManager.getReceiveAdapterForWallet(wallet) } returns null
        coEvery { adapterManager.getReceiveAddressForWallet(wallet) } coAnswers {
            CompletableDeferred<String?>().await()
        }

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModelStore.clear()
        advanceUntilIdle()

        assertEquals(ViewState.Loading, viewModel.uiState.viewState)
    }

    @Test
    fun setAmount_fiftySats_uriAmountWithoutExponent() = runTest(dispatcher) {
        every { adapterManager.getReceiveAdapterForWallet(wallet) } returns adapter
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.setAmount(BigDecimal("5E-7"))

        val uri = viewModel.uiState.uri
        assertTrue(uri, uri.contains("amount=0.0000005&"))
    }

    @Test
    fun beamReceiveToken_neverBecomesGenericAmountUri() = runTest(dispatcher) {
        every { token.blockchainType } returns BlockchainType.Beam
        every { adapterManager.getReceiveAdapterForWallet(wallet) } returns adapter
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.setAmount(BigDecimal.ONE)

        assertEquals(ADAPTER_ADDRESS, viewModel.uiState.uri)
        assertEquals(null, viewModel.uiState.amount)
    }

    @Test
    fun init_beamBeforeSync_requestsRegularAddress() = runTest(dispatcher) {
        every { token.blockchainType } returns BlockchainType.Beam
        val provider = beamProvider()
        coEvery {
            provider.receiveAddress(account, BeamAddressType.Regular)
        } returns beamAddress(REGULAR_ADDRESS, BeamAddressType.Regular)

        val viewModel = createViewModel(beamAddressProvider = provider)
        advanceUntilIdle()

        assertEquals(ReceiveModule.BeamReceiveType.Regular, viewModel.uiState.beamReceiveType)
        assertEquals(REGULAR_ADDRESS, viewModel.uiState.address)
        assertEquals(ViewState.Success, viewModel.uiState.viewState)
        val alertText = viewModel.uiState.alertText as? ReceiveModule.AlertText.Normal
        assertEquals(
            Translator.getString(Res.string.beam_receive_regular_alert),
            alertText?.content,
        )
    }

    @Test
    fun init_beamSessionInvalidatedBeforePublication_doesNotExposeToken() = runTest(dispatcher) {
        every { token.blockchainType } returns BlockchainType.Beam
        val provider = beamProvider()
        coEvery { provider.receiveAddress(account, BeamAddressType.Regular) } returns
            BeamReceiveAddress(
                BeamAddress(REGULAR_ADDRESS, BeamAddressType.Regular, BeamNetwork.Mainnet)
            ) { false }

        val viewModel = createViewModel(beamAddressProvider = provider)
        advanceUntilIdle()

        assertEquals("", viewModel.uiState.address)
        assertEquals("", viewModel.uiState.uri)
        assertTrue(viewModel.uiState.viewState is ViewState.Error)
    }

    @Test
    fun onBeamReceiveTypeSelect_staleCompletion_keepsSelectedTypeAddress() = runTest(dispatcher) {
        every { token.blockchainType } returns BlockchainType.Beam
        val regularResult = CompletableDeferred<BeamReceiveAddress>()
        val offlineResult = CompletableDeferred<BeamReceiveAddress>()
        val provider = beamProvider()
        coEvery {
            provider.receiveAddress(account, BeamAddressType.Regular)
        } coAnswers { regularResult.await() }
        coEvery {
            provider.receiveAddress(account, BeamAddressType.Offline)
        } coAnswers { offlineResult.await() }
        val viewModel = createViewModel(beamAddressProvider = provider)

        viewModel.onBeamReceiveTypeSelect(ReceiveModule.BeamReceiveType.Offline)
        assertEquals(ReceiveModule.BeamReceiveType.Offline, viewModel.uiState.beamReceiveType)
        assertEquals("", viewModel.uiState.address)
        assertEquals(ViewState.Loading, viewModel.uiState.viewState)

        offlineResult.complete(beamAddress(OFFLINE_ADDRESS, BeamAddressType.Offline))
        advanceUntilIdle()
        regularResult.complete(beamAddress(REGULAR_ADDRESS, BeamAddressType.Regular))
        advanceUntilIdle()

        assertEquals(ReceiveModule.BeamReceiveType.Offline, viewModel.uiState.beamReceiveType)
        assertEquals(OFFLINE_ADDRESS, viewModel.uiState.address)
        assertEquals(OFFLINE_ADDRESS, viewModel.uiState.uri)
    }

    @Test
    fun onBeamReceiveTypeSelect_ownerChanged_retryKeepsSelectedType() = runTest(dispatcher) {
        every { token.blockchainType } returns BlockchainType.Beam
        val provider = beamProvider()
        coEvery {
            provider.receiveAddress(account, BeamAddressType.Regular)
        } returns beamAddress(REGULAR_ADDRESS, BeamAddressType.Regular)
        coEvery {
            provider.receiveAddress(account, BeamAddressType.MaxPrivacy)
        } throws CancellationException("BEAM account request was superseded")
        val viewModel = createViewModel(beamAddressProvider = provider)
        advanceUntilIdle()

        viewModel.onBeamReceiveTypeSelect(ReceiveModule.BeamReceiveType.MaxPrivacy)
        advanceUntilIdle()
        assertEquals(ReceiveModule.BeamReceiveType.MaxPrivacy, viewModel.uiState.beamReceiveType)
        assertEquals("", viewModel.uiState.address)
        assertTrue(viewModel.uiState.viewState is ViewState.Error)

        coEvery {
            provider.receiveAddress(account, BeamAddressType.MaxPrivacy)
        } returns beamAddress(MAX_PRIVACY_ADDRESS, BeamAddressType.MaxPrivacy)
        viewModel.onErrorClick()
        advanceUntilIdle()

        assertEquals(MAX_PRIVACY_ADDRESS, viewModel.uiState.address)
        assertEquals(ViewState.Success, viewModel.uiState.viewState)
        coVerify(exactly = 2) {
            provider.receiveAddress(account, BeamAddressType.MaxPrivacy)
        }
    }

    @Test
    fun init_sameMnemonicDifferentAccounts_keepsAddressRequestsIsolated() = runTest(dispatcher) {
        every { token.blockchainType } returns BlockchainType.Beam
        val mnemonic = AccountType.Mnemonic(List(12) { "word$it" }, "", MnemonicScheme.Standard)
        val firstAccount = account("first-account", mnemonic)
        val secondAccount = account("second-account", mnemonic)
        val provider = beamProvider()
        coEvery {
            provider.receiveAddress(any(), BeamAddressType.Regular)
        } coAnswers {
            beamAddress("${firstArg<Account>().id}-address", BeamAddressType.Regular)
        }

        val first = createViewModel(walletFor(firstAccount), provider)
        val second = createViewModel(walletFor(secondAccount), provider)
        advanceUntilIdle()

        assertEquals("first-account-address", first.uiState.address)
        assertEquals("second-account-address", second.uiState.address)
        coVerify(exactly = 1) {
            provider.receiveAddress(firstAccount, BeamAddressType.Regular)
        }
        coVerify(exactly = 1) {
            provider.receiveAddress(secondAccount, BeamAddressType.Regular)
        }
    }

    @Test
    fun clear_beamRequestCompletesLate_doesNotExposeAddress() = runTest(dispatcher) {
        every { token.blockchainType } returns BlockchainType.Beam
        val result = CompletableDeferred<BeamReceiveAddress>()
        val provider = beamProvider()
        coEvery {
            provider.receiveAddress(account, BeamAddressType.Regular)
        } coAnswers { result.await() }
        val viewModel = createViewModel(beamAddressProvider = provider)
        val store = ViewModelStore().also { it.put("beam-receive", viewModel) }

        store.clear()
        result.complete(beamAddress(REGULAR_ADDRESS, BeamAddressType.Regular))
        advanceUntilIdle()

        assertEquals("", viewModel.uiState.address)
        assertEquals("", viewModel.uiState.uri)
    }

    @Test
    fun init_tonSeedAccount_showsWalletVersion() = runTest(dispatcher) {
        val viewModel = createViewModel(
            tonNativeWallet(AccountType.Mnemonic(List(12) { "word$it" }, "", MnemonicScheme.Standard))
        )

        assertEquals(TonWalletVersion.V4R2.title, viewModel.uiState.addressFormat)
    }

    @Test
    fun init_tonWatchAddressAccount_showsNoWalletVersion() = runTest(dispatcher) {
        val viewModel = createViewModel(tonNativeWallet(AccountType.TonAddress(TON_ADDRESS)))

        assertNull(viewModel.uiState.addressFormat)
    }

    private fun tonNativeWallet(accountType: AccountType): Wallet {
        every { token.blockchainType } returns BlockchainType.Ton
        every { token.tokenQuery } returns TokenQuery(BlockchainType.Ton, TokenType.Native)
        return walletFor(account("ton-account", accountType))
    }

    private fun walletFor(account: Account) = mockk<Wallet>(relaxed = true) {
        every { this@mockk.account } returns account
        every { this@mockk.coin } returns this@ReceiveAddressViewModelTest.coin
        every { this@mockk.token } returns this@ReceiveAddressViewModelTest.token
    }

    private fun account(id: String, type: AccountType) = Account(
        id = id,
        name = id,
        type = type,
        origin = AccountOrigin.Created,
        level = 0,
    )

    private fun beamAddress(token: String, type: BeamAddressType, sbbsAddress: String? = null) =
        BeamReceiveAddress(BeamAddress(token, type, BeamNetwork.Mainnet, sbbsAddress)) { true }

    private fun beamProvider() = mockk<BeamReceiveAddressProvider> {
        every { changes(any()) } returns flowOf(Unit)
    }

    private companion object {
        const val ADAPTER_ADDRESS = "u1adapteraddress"
        const val TON_ADDRESS = "UQAzWZa6nM5mJev91wGc7VCSfBoIsYRqKJpV78N8Add9-RKY"
        const val FALLBACK_ADDRESS = "u1fallbackaddress"
        const val VERIFIED_ADDRESS = "t1verified"
        const val DERIVED_ADDRESS = "t1derived"
        const val REGULAR_ADDRESS = "regular-address"
        const val OFFLINE_ADDRESS = "offline-address"
        const val MAX_PRIVACY_ADDRESS = "max-privacy-address"
        const val SBBS_ADDRESS = "e17cc06481d9ae88e1e0181efee407fa8c36a861b9df723845eddc8fb1ba552048"
    }

    @Test
    fun onBeamReceiveTypeSelect_sbbs_showsSbbsAddressOfRegularAnswer() = runTest(dispatcher) {
        every { token.blockchainType } returns BlockchainType.Beam
        val provider = beamProvider()
        coEvery {
            provider.receiveAddress(account, BeamAddressType.Regular)
        } returns beamAddress(REGULAR_ADDRESS, BeamAddressType.Regular, SBBS_ADDRESS)

        val viewModel = createViewModel(beamAddressProvider = provider)
        viewModel.onBeamReceiveTypeSelect(ReceiveModule.BeamReceiveType.Sbbs)
        advanceUntilIdle()

        coVerify { provider.receiveAddress(account, BeamAddressType.Regular) }
        assertEquals(ReceiveModule.BeamReceiveType.Sbbs, viewModel.uiState.beamReceiveType)
        assertEquals(SBBS_ADDRESS, viewModel.uiState.address)
        assertEquals(ViewState.Success, viewModel.uiState.viewState)
        assertTrue(viewModel.uiState.additionalItems.isEmpty())
        val alertText = viewModel.uiState.alertText as? ReceiveModule.AlertText.Normal
        assertEquals(
            Translator.getString(Res.string.beam_receive_regular_alert),
            alertText?.content,
        )
    }

    @Test
    fun onBeamReceiveTypeSelect_sbbsAnswerWithoutSbbs_showsError() = runTest(dispatcher) {
        every { token.blockchainType } returns BlockchainType.Beam
        val provider = beamProvider()
        coEvery {
            provider.receiveAddress(account, BeamAddressType.Regular)
        } returns beamAddress(REGULAR_ADDRESS, BeamAddressType.Regular)

        val viewModel = createViewModel(beamAddressProvider = provider)
        viewModel.onBeamReceiveTypeSelect(ReceiveModule.BeamReceiveType.Sbbs)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.viewState is ViewState.Error)
        assertEquals("", viewModel.uiState.address)
    }

    @Test
    fun requestBeamAddress_regularWithSbbs_showsTokenOnly() = runTest(dispatcher) {
        every { token.blockchainType } returns BlockchainType.Beam
        val provider = beamProvider()
        coEvery {
            provider.receiveAddress(account, BeamAddressType.Regular)
        } returns beamAddress(REGULAR_ADDRESS, BeamAddressType.Regular, SBBS_ADDRESS)

        val viewModel = createViewModel(beamAddressProvider = provider)
        advanceUntilIdle()

        assertEquals(REGULAR_ADDRESS, viewModel.uiState.address)
        assertTrue(viewModel.uiState.additionalItems.isEmpty())
    }

    @Test
    fun setData_freshAddressEqualsTheStaticOne_checksActivationOnce() = runTest(dispatcher) {
        every { adapterManager.getReceiveAdapterForWallet(wallet) } returns adapter

        createViewModel()
        advanceUntilIdle()

        coVerify(exactly = 1) { adapter.accountStatus(ADAPTER_ADDRESS) }
    }
}
