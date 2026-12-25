package cash.p.terminal.modules.walletconnect.request

import cash.p.terminal.core.managers.EvmMessageSigning
import cash.p.terminal.modules.walletconnect.WCDelegate
import cash.p.terminal.modules.walletconnect.WCSessionManager
import io.mockk.coEvery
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

class WCRequestEvmViewModelRejectTest : WCRequestEvmViewModelTestBase() {

    @Test
    fun reject_rejectRequestFails_showsInitialAndNextRejectReturnsWithoutHanging() {
        mockkObject(WCDelegate)
        val rejectError = IllegalStateException("relay unavailable")
        every { WCDelegate.rejectRequest(any(), any(), any(), any()) } answers {
            arg<(Throwable) -> Unit>(3).invoke(rejectError)
        }
        val viewModel = viewModelReadyToSign(mockk(relaxed = true))

        val thrown = assertThrows(IllegalStateException::class.java) {
            runBlocking { viewModel.reject() }
        }
        val rejectCompleted = viewModel.rejectCompletesWithoutSuspending()

        assertEquals(rejectError, thrown)
        assertEquals(SessionRequestUI.Initial, viewModel.sessionRequestUi)
        assertTrue(rejectCompleted)
        verify(exactly = 1) { WCDelegate.rejectRequest(any(), any(), any(), any()) }
    }

    @Test
    fun reject_noPendingRequest_returnsImmediately() {
        mockkObject(WCDelegate)
        val viewModel = viewModelWithKitManager(
            accountManagerWithActiveAccount(),
            suspendedKitManager(CompletableDeferred()),
        )

        val rejectCompleted = viewModel.rejectCompletesWithoutSuspending()

        assertTrue(rejectCompleted)
        verify(exactly = 0) { WCDelegate.rejectRequest(any(), any(), any(), any()) }
    }

    @Test
    fun reject_duringSigning_isIgnoredAndOnlyAllowResponseIsSent() {
        mockkObject(WCDelegate)
        mockkObject(EvmMessageSigning)
        val signature = CompletableDeferred<ByteArray>()
        coEvery { EvmMessageSigning.signPersonalMessage(any(), any()) } coAnswers { signature.await() }
        val respondSuccess = deferRespondPendingRequest()
        val viewModel = viewModelReadyToSign(mockk(relaxed = true))

        launchUnconfined { viewModel.allow() }
        val rejectCompleted = viewModel.rejectCompletesWithoutSuspending()
        signature.complete(byteArrayOf(0x01, 0x02, 0x03))
        respondSuccess.single().invoke()

        assertTrue(rejectCompleted)
        assertEquals(RequestStatus.Responded, viewModel.status)
        verify(exactly = 0) { WCDelegate.rejectRequest(any(), any(), any(), any()) }
        verify(exactly = 1) { WCDelegate.respondPendingRequest(any(), any(), any(), any(), any()) }
    }

    @Test
    fun reject_tappedTwiceBeforeResponseArrives_rejectsOnceAndClosesOnce() {
        mockkObject(WCDelegate)
        val rejectSuccess = deferRejectRequest()
        val viewModel = viewModelReadyToSign(mockk(relaxed = true))

        val first = launchUnconfined { viewModel.reject() }
        val second = launchUnconfined { viewModel.reject() }
        rejectSuccess.single().invoke()

        assertTrue(first.isCompleted && second.isCompleted)
        assertEquals(RequestStatus.Responded, viewModel.status)
        verify(exactly = 1) { WCDelegate.rejectRequest(any(), any(), any(), any()) }
    }

    @Test
    fun allowAndReject_whileLoading_sendNothingAndStayLoading() {
        mockkObject(WCDelegate)
        mockkObject(EvmMessageSigning)
        val viewModel = viewModelWithKitManager(
            accountManagerWithActiveAccount(),
            suspendedKitManager(CompletableDeferred()),
        )

        val rejectCompleted = viewModel.rejectCompletesWithoutSuspending()
        assertThrows(WCSessionManager.RequestDataError.NoSuitableEvmKit::class.java) {
            runBlocking { viewModel.allow() }
        }

        assertTrue(rejectCompleted)
        assertEquals(SessionRequestUI.Loading, viewModel.sessionRequestUi)
        verify(exactly = 0) { WCDelegate.rejectRequest(any(), any(), any(), any()) }
        verify(exactly = 0) { WCDelegate.respondPendingRequest(any(), any(), any(), any(), any()) }
        verify(exactly = 0) { WCDelegate.respondError(any(), any(), any(), any(), any()) }
    }
}
