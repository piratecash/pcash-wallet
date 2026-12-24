package cash.p.terminal.modules.walletconnect.request

import androidx.lifecycle.ViewModelStore
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.modules.send.register
import cash.p.terminal.modules.walletconnect.WCDelegate
import cash.p.terminal.modules.walletconnect.WCSessionManager
import cash.p.terminal.modules.walletconnect.WCSessionManager.RequestDataError
import cash.p.terminal.modules.walletconnect.wcRequest
import cash.p.terminal.modules.walletconnect.wcSessionRequest
import com.reown.walletkit.client.Wallet
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import io.mockk.verify
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class WCRequestRouterViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val viewModelStore = ViewModelStore()
    private val ownSessions = MutableStateFlow<List<Wallet.Model.Session>>(emptyList())
    private val busy = MutableStateFlow(false)
    private var otherError: RequestDataError? = null
    private val sessionManager = mockk<WCSessionManager>(relaxed = true) {
        every { sessionsFlow } returns ownSessions
        every { busyFlow(any()) } returns busy
        every { hasSentTransaction(any()) } returns false
        every { findRequestError(any()) } answers {
            otherError ?: RequestDataError.RequestExpired.takeIf { firstArg<WCRequest>().sessionRequest.isExpired }
        }
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        mockkObject(Clock.System)
        every { Clock.System.now() } answers { Instant.fromEpochMilliseconds(dispatcher.scheduler.currentTime) }
        WCDelegate.sessionRequestEvent = wcRequest(wcSessionRequest(expiry = EXPIRY_SECONDS))
    }

    @After
    fun tearDown() {
        viewModelStore.clear()
        WCDelegate.sessionRequestEvent = null
        Dispatchers.resetMain()
        unmockkAll()
    }

    private fun TestScope.createViewModel() = WCRequestRouterViewModel(
        evmBlockchainManager = mockk(relaxed = true),
        sessionManager = sessionManager,
        dispatcherProvider = TestDispatcherProvider(dispatcher, backgroundScope),
    ).also { viewModelStore.register(it) }

    @Test
    fun open_request_isRememberedAsShown() = runTest(dispatcher) {
        val request = requireNotNull(WCDelegate.sessionRequestEvent)

        createViewModel()

        verify(exactly = 1) { sessionManager.onShown(request) }
    }

    @Test
    fun uiState_requestExpiresWhileOpen_closesWithExpired() = runTest(dispatcher) {
        val viewModel = createViewModel()

        advanceTimeBy(EXPIRY_SECONDS * 1_000 - 1)
        assertNull(viewModel.uiState.closeError)

        advanceTimeBy(2)
        assertEquals(RequestDataError.RequestExpired, viewModel.uiState.closeError)
    }

    @Test
    fun uiState_requestAlreadyExpired_closesAtOnce() = runTest(dispatcher) {
        advanceTimeBy(EXPIRY_SECONDS * 1_000 + 1)

        val viewModel = createViewModel()
        assertFalse(viewModel.uiState.checked)
        verify(exactly = 0) { sessionManager.findRequestError(any()) }

        runCurrent()
        assertEquals(RequestDataError.RequestExpired, viewModel.uiState.closeError)
    }

    @Test
    fun uiState_alreadyAnsweredWhenOpened_closes() = runTest(dispatcher) {
        otherError = RequestDataError.RequestAlreadyAnswered

        val viewModel = createViewModel()
        runCurrent()

        assertEquals(RequestDataError.RequestAlreadyAnswered, viewModel.uiState.closeError)
    }

    @Test
    fun uiState_expiresWhileDecisionIsCarriedOut_staysOpenUntilItEnds() = runTest(dispatcher) {
        busy.value = true
        val viewModel = createViewModel()

        advanceTimeBy(EXPIRY_SECONDS * 1_000 + 1)
        assertNull(viewModel.uiState.closeError)

        busy.value = false
        runCurrent()
        assertEquals(RequestDataError.RequestExpired, viewModel.uiState.closeError)
    }

    @Test
    fun uiState_expiresAfterTransactionMayBeSent_staysOpenEvenWhenTheRecordIsGone() = runTest(dispatcher) {
        every { sessionManager.hasSentTransaction(any()) } returnsMany listOf(false, true, false)
        val viewModel = createViewModel()

        advanceTimeBy(EXPIRY_SECONDS * 1_000 + 1)
        assertNull(viewModel.uiState.closeError)

        ownSessions.value = listOf(mockk())
        runCurrent()
        assertNull(viewModel.uiState.closeError)
    }

    @Test
    fun uiState_recordRemovedBeforeExpiryIsNoticed_stillStaysOpen() = runTest(dispatcher) {
        val viewModel = createViewModel()
        runCurrent()
        busy.value = true
        runCurrent()
        every { sessionManager.hasSentTransaction(any()) } returns true
        busy.value = false
        runCurrent()
        every { sessionManager.hasSentTransaction(any()) } returns false

        advanceTimeBy(EXPIRY_SECONDS * 1_000 + 1)

        assertNull(viewModel.uiState.closeError)
    }

    @Test
    fun uiState_storageCannotBeRead_keepsThePage() = runTest(dispatcher) {
        every { sessionManager.findRequestError(any()) } throws IllegalStateException("closed")

        val viewModel = createViewModel()
        runCurrent()

        assertEquals(true, viewModel.uiState.checked)
        assertNull(viewModel.uiState.closeError)
    }

    @Test
    fun uiState_sessionNoLongerOwned_closes() = runTest(dispatcher) {
        val viewModel = createViewModel()
        runCurrent()

        otherError = RequestDataError.RequestNotFoundError
        ownSessions.value = listOf(mockk())
        runCurrent()

        assertEquals(RequestDataError.RequestNotFoundError, viewModel.uiState.closeError)
    }

    @Test
    fun uiState_answeredByThisPage_isLeftToThePage() = runTest(dispatcher) {
        val viewModel = createViewModel()
        runCurrent()
        otherError = RequestDataError.RequestAlreadyAnswered

        advanceTimeBy(EXPIRY_SECONDS * 1_000 + 1)

        assertNull(viewModel.uiState.closeError)
    }

    private companion object {
        const val EXPIRY_SECONDS = 300L
    }
}
