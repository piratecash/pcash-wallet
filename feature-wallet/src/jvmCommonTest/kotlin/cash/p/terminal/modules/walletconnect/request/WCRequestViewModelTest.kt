package cash.p.terminal.modules.walletconnect.request

import androidx.lifecycle.ViewModelStore
import cash.p.terminal.core.HSCaution
import cash.p.terminal.core.ServiceStateFlow
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.TransactionMaybeSentException
import cash.p.terminal.ledger.domain.LedgerBlindSigningRequiredException
import cash.p.terminal.ledger.domain.LedgerRejectedException
import cash.p.terminal.modules.send.register
import cash.p.terminal.modules.walletconnect.WCDelegate
import cash.p.terminal.modules.walletconnect.WCManager
import cash.p.terminal.modules.walletconnect.WCSessionManager
import cash.p.terminal.modules.walletconnect.WCSessionManager.RequestDataError
import cash.p.terminal.modules.walletconnect.WCVerifyAlert
import cash.p.terminal.modules.walletconnect.wcRequest
import cash.p.terminal.strings.helpers.TranslatableString
import io.horizontalsystems.core.Translator
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.runs
import io.mockk.unmockkObject
import io.mockk.verify
import io.mockk.verifyOrder
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.jetbrains.compose.resources.StringResource
import org.junit.After
import org.junit.Before
import org.junit.Test

class WCRequestViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val wcAction = mockk<AbstractWCAction>(relaxed = true)
    private val wcManager = mockk<WCManager>()
    private val sessionManager = mockk<WCSessionManager>(relaxed = true)
    private val viewModelStore = ViewModelStore()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        every { wcAction.stateFlow } returns
            ServiceStateFlow(MutableStateFlow(WCActionState(runnable = true, items = emptyList())))
        every { wcAction.getTitle() } returns TranslatableString.PlainString("Sign")
        every { wcAction.getApproveButtonTitle() } returns TranslatableString.PlainString("Sign")
        coEvery { wcManager.getRequestVerifyAlert(any()) } returns null
        mockkObject(Translator, WCDelegate)
        every { WCDelegate.respondPendingRequest(any(), any(), any(), any(), any()) } just runs
        every { Translator.getString(any()) } answers { firstArg<StringResource>().key }
        every { Translator.getString(any(), any()) } answers { firstArg<StringResource>().key }
    }

    @After
    fun tearDown() {
        viewModelStore.clear()
        unmockkObject(Translator, WCDelegate)
        Dispatchers.resetMain()
    }

    @Test
    fun approve_rejectedOnLedger_resetsWithoutMessage() = runTest {
        val viewModel = approveFailingWith(LedgerRejectedException())

        assertNull(viewModel.uiState.errorText)
        assertTrue(viewModel.uiState.runnable)
    }

    @Test
    fun approve_blindSigningOffOnLedger_showsInstruction() = runTest {
        val viewModel = approveFailingWith(LedgerBlindSigningRequiredException("Stellar"))

        assertEquals("ledger_blind_signing_required", viewModel.uiState.errorText)
        assertTrue(viewModel.uiState.runnable)
    }

    @Test
    fun approve_submittingActionFails_showsItsMessageAndAnswersNothing() = runTest {
        every { wcAction.submitsTransaction } returns true

        val viewModel = approveFailingWith(IllegalStateException("Network down"))

        assertEquals("Network down", viewModel.uiState.errorText)
        assertTrue(viewModel.uiState.runnable)
        verify(exactly = 0) { sessionManager.onSubmitted(any()) }
        verify(exactly = 0) { WCDelegate.respondPendingRequest(any(), any(), any(), any(), any()) }
    }

    @Test
    fun uiState_verifyAlertNotLoaded_approveDisabledUntilAlertShown() = runTest {
        val alert = CompletableDeferred<WCVerifyAlert?>()
        coEvery { wcManager.getRequestVerifyAlert(any()) } coAnswers { alert.await() }
        val viewModel = createViewModel()

        assertFalse(viewModel.uiState.runnable)

        alert.complete(WCVerifyAlert.Scam)

        assertEquals(WCVerifyAlert.Scam, viewModel.uiState.verifyAlert)
        assertTrue(viewModel.uiState.runnable)
    }

    private fun createViewModel() = WCRequestViewModel(
        request = wcRequest(),
        wcAction = wcAction,
        wcManager = wcManager,
        sessionManager = sessionManager,
        dispatcherProvider = TestDispatcherProvider(dispatcher, TestScope(dispatcher)),
    ).also { viewModelStore.register(it) }

    @Test
    fun reject_storageCannotBeRead_showsErrorAndStaysOpen() = runTest {
        every { sessionManager.startHandling(any()) } throws IllegalStateException("closed")
        val viewModel = createViewModel()

        viewModel.reject()

        assertEquals("closed", viewModel.uiState.errorText)
        assertFalse(viewModel.uiState.finish)
    }

    @Test
    fun approve_requestExpired_performsNothingAndShowsWhy() = runTest {
        every { sessionManager.startHandling(any()) } throws RequestDataError.RequestExpired
        val viewModel = createViewModel()

        viewModel.approve().join()

        assertEquals("wallet_connect_request_expired", viewModel.uiState.errorText)
        coVerify(exactly = 0) { wcAction.performAction() }
    }

    @Test
    fun approve_requestExpiresDuringSigning_sendsNoSignature() = runTest {
        every { sessionManager.ensureRequestValid(any()) } throws RequestDataError.RequestExpired
        coEvery { wcAction.performAction() } returns "signed"
        val viewModel = createViewModel()

        viewModel.approve().join()

        assertEquals("wallet_connect_request_expired", viewModel.uiState.errorText)
        verify(exactly = 0) { WCDelegate.respondPendingRequest(any(), any(), any(), any(), any()) }
    }

    @Test
    fun approve_transactionSubmittedThenRequestExpires_stillReportsIt() = runTest {
        every { sessionManager.ensureRequestValid(any()) } throws RequestDataError.RequestExpired
        every { wcAction.submitsTransaction } returns true
        coEvery { wcAction.performAction() } returns "success"
        val viewModel = createViewModel()

        viewModel.approve().join()

        verify(exactly = 1) { WCDelegate.respondPendingRequest(1L, "topic", "success", any(), any()) }
    }

    @Test
    fun approve_transactionSubmittedButAnswerFails_finishesAsDone() = runTest {
        every { wcAction.submitsTransaction } returns true
        coEvery { wcAction.performAction() } returns "success"
        every { WCDelegate.respondPendingRequest(any(), any(), any(), any(), any()) } answers {
            arg<(Throwable) -> Unit>(4).invoke(IllegalStateException("expired"))
        }
        val viewModel = createViewModel()

        viewModel.approve().join()

        verify(exactly = 1) { sessionManager.onSubmitted(any()) }
        assertTrue(viewModel.uiState.finish)
        assertFalse(viewModel.uiState.runnable)
        assertNull(viewModel.uiState.errorText)
    }

    @Test
    fun approve_unknownOutcome_warnsWithoutAnsweringAndOffersNoRepeat() = runTest {
        val viewModel = approveFailingWith(TransactionMaybeSentException("hash", nodeAnswer = null, cause = null))

        assertEquals(HSCaution.Type.Warning, viewModel.uiState.caution?.type)
        assertFalse(viewModel.uiState.runnable)
        assertFalse(viewModel.uiState.rejectEnabled)
        assertFalse(viewModel.uiState.finish)
        assertNull(viewModel.uiState.errorText)
        verifyOrder {
            sessionManager.onSubmitted(any())
            sessionManager.finishHandling(any())
        }
        verify(exactly = 0) { WCDelegate.respondPendingRequest(any(), any(), any(), any(), any()) }
    }

    @Test
    fun approve_answered_cannotBeConfirmedAgain() = runTest {
        coEvery { wcAction.performAction() } returns "signed"
        every { WCDelegate.respondPendingRequest(any(), any(), any(), any(), any()) } answers {
            arg<() -> Unit>(3).invoke()
        }
        val viewModel = createViewModel()

        viewModel.approve().join()

        assertTrue(viewModel.uiState.finish)
        assertFalse(viewModel.uiState.runnable)
    }

    @Test
    fun preViewModelCleared_createdAction_isReleasedOnce() = runTest {
        every { wcManager.getActionForRequest(any()) } returns wcAction
        viewModelStore.register(
            WCRequestPreViewModel(wcRequest(), wcManager, TestDispatcherProvider(dispatcher, TestScope(dispatcher)))
        )
        coVerify(exactly = 0) { wcAction.release() }

        viewModelStore.clear()

        coVerify(exactly = 1) { wcAction.release() }
    }

    private suspend fun approveFailingWith(error: Exception): WCRequestViewModel {
        coEvery { wcAction.performAction() } throws error
        val viewModel = createViewModel()
        viewModel.approve().join()
        return viewModel
    }
}
