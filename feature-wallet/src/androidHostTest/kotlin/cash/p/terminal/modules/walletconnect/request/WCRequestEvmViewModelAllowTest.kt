package cash.p.terminal.modules.walletconnect.request

import cash.p.terminal.core.managers.EvmMessageSigning
import cash.p.terminal.modules.walletconnect.WCDelegate
import cash.p.terminal.modules.walletconnect.WCSessionManager
import cash.p.terminal.modules.walletconnect.wcRequest
import cash.p.terminal.trezor.domain.TrezorSigningException
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class WCRequestEvmViewModelAllowTest : WCRequestEvmViewModelTestBase() {

    @Test(timeout = TEST_TIMEOUT_MS)
    fun allow_beforeKitResolved_throwsNoSuitableEvmKitWithoutSigning() {
        mockkObject(WCDelegate)
        mockkObject(EvmMessageSigning)
        val viewModel = viewModelWithKitManager(
            accountManagerWithActiveAccount(),
            suspendedKitManager(CompletableDeferred()),
        )

        assertThrows(WCSessionManager.RequestDataError.NoSuitableEvmKit::class.java) {
            runBlocking { viewModel.allow() }
        }

        coVerify(exactly = 0) { EvmMessageSigning.signPersonalMessage(any(), any()) }
        verify(exactly = 0) { WCDelegate.respondPendingRequest(any(), any(), any(), any(), any()) }
        verify(exactly = 0) { WCDelegate.respondError(any(), any(), any(), any(), any()) }
    }

    @Test
    fun allow_signingThrows_respondsWithErrorAndPropagatesException() {
        mockkObject(WCDelegate)
        mockkObject(EvmMessageSigning)

        val signingError = TrezorSigningException("Trezor operation cancelled by user")
        coEvery { EvmMessageSigning.signPersonalMessage(any(), any()) } throws signingError
        every {
            WCDelegate.respondError(any(), any(), any(), captureLambda(), any())
        } answers {
            lambda<() -> Unit>().captured.invoke()
        }

        val viewModel = viewModelReadyToSign(mockk(relaxed = true))

        val thrown = assertThrows(TrezorSigningException::class.java) {
            runBlocking { viewModel.allow() }
        }

        assertEquals(signingError, thrown)
        verify { WCDelegate.respondError(any(), any(), any(), any(), any()) }
        verify(exactly = 0) { WCDelegate.respondPendingRequest(any(), any(), any(), any(), any()) }
    }

    @Test
    fun allow_notASigningRequest_respondsErrorWithoutSigning() {
        mockkObject(WCDelegate)
        mockkObject(EvmMessageSigning)
        every {
            WCDelegate.respondError(any(), any(), any(), captureLambda(), any())
        } answers {
            lambda<() -> Unit>().captured.invoke()
        }
        val viewModel = viewModelReadyToSign(
            signerMock = mockk(relaxed = true),
            request = wcRequest(payload = WCRequestPayload.SelectChain(1)),
        )

        assertThrows(Exception::class.java) {
            runBlocking { viewModel.allow() }
        }

        verify { WCDelegate.respondError("topic", 1L, any(), any(), any()) }
        verify(exactly = 0) { WCDelegate.respondPendingRequest(any(), any(), any(), any(), any()) }
        coVerify(exactly = 0) { EvmMessageSigning.signPersonalMessage(any(), any()) }
        coVerify(exactly = 0) { EvmMessageSigning.signTypedData(any(), any(), any()) }
    }

    @Test
    fun allow_signingSucceeds_respondsWithPendingRequestResult() {
        mockkObject(WCDelegate)
        mockkObject(EvmMessageSigning)

        coEvery { EvmMessageSigning.signPersonalMessage(any(), any()) } returns byteArrayOf(0x01, 0x02, 0x03)
        every {
            WCDelegate.respondPendingRequest(any(), any(), any(), captureLambda(), any())
        } answers {
            lambda<() -> Unit>().captured.invoke()
        }

        val viewModel = viewModelReadyToSign(mockk(relaxed = true))

        runBlocking { viewModel.allow() }

        verify { WCDelegate.respondPendingRequest(any(), any(), any(), any(), any()) }
        verify(exactly = 0) { WCDelegate.respondError(any(), any(), any(), any(), any()) }
    }

    @Test
    fun allow_afterSuccessfulResponse_keepsContentAndDoesNotRespondAgain() {
        mockkObject(WCDelegate)
        mockkObject(EvmMessageSigning)

        coEvery { EvmMessageSigning.signPersonalMessage(any(), any()) } returns byteArrayOf(0x01, 0x02, 0x03)
        every {
            WCDelegate.respondPendingRequest(any(), any(), any(), captureLambda(), any())
        } answers {
            lambda<() -> Unit>().captured.invoke()
        }
        val viewModel = viewModelReadyToSign(mockk(relaxed = true))

        runBlocking {
            viewModel.allow()
            viewModel.allow()
        }

        // The closing screen must not recompose into the error state shown for Initial.
        assertTrue(viewModel.sessionRequestUi is SessionRequestUI.Content)
        verify(exactly = 1) { WCDelegate.respondPendingRequest(any(), any(), any(), any(), any()) }
    }

    @Test
    fun allow_signingFailsThenRespondErrorSucceeds_showsInitialAndRejectReturnsWithoutHanging() {
        mockkObject(WCDelegate)
        mockkObject(EvmMessageSigning)
        val signingError = TrezorSigningException("Trezor operation cancelled by user")
        coEvery { EvmMessageSigning.signPersonalMessage(any(), any()) } throws signingError
        every { WCDelegate.respondError(any(), any(), any(), any(), any()) } answers {
            arg<() -> Unit>(3).invoke()
        }
        val viewModel = viewModelReadyToSign(mockk(relaxed = true))

        val thrown = assertThrows(TrezorSigningException::class.java) {
            runBlocking { viewModel.allow() }
        }
        val rejectCompleted = viewModel.rejectCompletesWithoutSuspending()

        assertEquals(signingError, thrown)
        assertEquals(SessionRequestUI.Initial, viewModel.sessionRequestUi)
        assertTrue(rejectCompleted)
        verify(exactly = 0) { WCDelegate.rejectRequest(any(), any(), any(), any()) }
    }

    @Test
    fun allow_signingFailsThenRespondErrorFails_showsInitialAndRejectReturnsWithoutHanging() {
        mockkObject(WCDelegate)
        mockkObject(EvmMessageSigning)
        val respondError = IllegalStateException("relay unavailable")
        coEvery { EvmMessageSigning.signPersonalMessage(any(), any()) } throws
            TrezorSigningException("Trezor operation cancelled by user")
        every { WCDelegate.respondError(any(), any(), any(), any(), any()) } answers {
            arg<(Throwable) -> Unit>(4).invoke(respondError)
        }
        val viewModel = viewModelReadyToSign(mockk(relaxed = true))

        val thrown = assertThrows(IllegalStateException::class.java) {
            runBlocking { viewModel.allow() }
        }
        val rejectCompleted = viewModel.rejectCompletesWithoutSuspending()

        assertEquals(respondError, thrown)
        assertEquals(SessionRequestUI.Initial, viewModel.sessionRequestUi)
        assertTrue(rejectCompleted)
        verify(exactly = 0) { WCDelegate.rejectRequest(any(), any(), any(), any()) }
    }

    @Test
    fun allow_respondPendingRequestFails_showsInitialAndRejectReturnsWithoutHanging() {
        mockkObject(WCDelegate)
        mockkObject(EvmMessageSigning)
        val respondError = IllegalStateException("relay unavailable")
        coEvery { EvmMessageSigning.signPersonalMessage(any(), any()) } returns byteArrayOf(0x01, 0x02, 0x03)
        every { WCDelegate.respondPendingRequest(any(), any(), any(), any(), any()) } answers {
            arg<(Throwable) -> Unit>(4).invoke(respondError)
        }
        val viewModel = viewModelReadyToSign(mockk(relaxed = true))

        val thrown = assertThrows(IllegalStateException::class.java) {
            runBlocking { viewModel.allow() }
        }
        val rejectCompleted = viewModel.rejectCompletesWithoutSuspending()

        assertEquals(respondError, thrown)
        assertEquals(SessionRequestUI.Initial, viewModel.sessionRequestUi)
        assertTrue(rejectCompleted)
        verify(exactly = 0) { WCDelegate.rejectRequest(any(), any(), any(), any()) }
    }

    @Test
    fun allow_tappedTwiceBeforeResponseArrives_respondsOnceAndClosesOnce() {
        mockkObject(WCDelegate)
        mockkObject(EvmMessageSigning)
        signingSucceeds()
        val respondSuccess = deferRespondPendingRequest()
        val viewModel = viewModelReadyToSign(mockk(relaxed = true))

        val first = launchUnconfined { viewModel.allow() }
        val second = launchUnconfined { viewModel.allow() }
        val statusWhileResponding = viewModel.status
        respondSuccess.single().invoke()

        assertEquals(RequestStatus.Responding, statusWhileResponding)
        assertTrue(first.isCompleted && second.isCompleted)
        assertEquals(RequestStatus.Responded, viewModel.status)
        coVerify(exactly = 1) { EvmMessageSigning.signPersonalMessage(any(), any()) }
        verify(exactly = 1) { WCDelegate.respondPendingRequest(any(), any(), any(), any(), any()) }
    }

    @Test
    fun allow_duringReject_isIgnored() {
        mockkObject(WCDelegate)
        mockkObject(EvmMessageSigning)
        val rejectSuccess = deferRejectRequest()
        val viewModel = viewModelReadyToSign(mockk(relaxed = true))

        launchUnconfined { viewModel.reject() }
        val allow = launchUnconfined { viewModel.allow() }
        rejectSuccess.single().invoke()

        assertTrue(allow.isCompleted)
        assertEquals(RequestStatus.Responded, viewModel.status)
        coVerify(exactly = 0) { EvmMessageSigning.signPersonalMessage(any(), any()) }
        verify(exactly = 0) { WCDelegate.respondPendingRequest(any(), any(), any(), any(), any()) }
    }

    @Test
    fun allow_responseDelivered_closesWithoutPassingThroughErrorState() {
        mockkObject(WCDelegate)
        mockkObject(EvmMessageSigning)
        signingSucceeds()
        val respondSuccess = deferRespondPendingRequest()
        val viewModel = viewModelReadyToSign(mockk(relaxed = true))

        launchUnconfined { viewModel.allow() }
        val beforeDelivery = viewModel.sessionRequestUi
        respondSuccess.single().invoke()

        assertEquals(RequestStatus.Responding, (beforeDelivery as SessionRequestUI.Content).status)
        assertEquals(RequestStatus.Responded, viewModel.status)
    }

    @Test
    fun allow_signingFails_respondsErrorOnceAndIgnoresFurtherActions() {
        mockkObject(WCDelegate)
        mockkObject(EvmMessageSigning)
        coEvery { EvmMessageSigning.signPersonalMessage(any(), any()) } throws
            TrezorSigningException("Trezor operation cancelled by user")
        every { WCDelegate.respondError(any(), any(), any(), any(), any()) } answers {
            arg<() -> Unit>(3).invoke()
        }
        val viewModel = viewModelReadyToSign(mockk(relaxed = true))

        assertThrows(TrezorSigningException::class.java) {
            runBlocking { viewModel.allow() }
        }
        runBlocking { viewModel.allow() }
        val rejectCompleted = viewModel.rejectCompletesWithoutSuspending()

        assertTrue(rejectCompleted)
        assertEquals(SessionRequestUI.Initial, viewModel.sessionRequestUi)
        coVerify(exactly = 1) { EvmMessageSigning.signPersonalMessage(any(), any()) }
        verify(exactly = 1) { WCDelegate.respondError(any(), any(), any(), any(), any()) }
        verify(exactly = 0) { WCDelegate.rejectRequest(any(), any(), any(), any()) }
        verify(exactly = 0) { WCDelegate.respondPendingRequest(any(), any(), any(), any(), any()) }
    }
}
