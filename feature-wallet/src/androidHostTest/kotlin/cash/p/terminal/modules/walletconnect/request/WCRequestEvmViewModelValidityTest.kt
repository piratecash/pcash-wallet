package cash.p.terminal.modules.walletconnect.request

import cash.p.terminal.core.managers.EvmMessageSigning
import cash.p.terminal.modules.walletconnect.WCDelegate
import cash.p.terminal.modules.walletconnect.WCSessionManager
import cash.p.terminal.modules.walletconnect.wcRequest
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class WCRequestEvmViewModelValidityTest : WCRequestEvmViewModelTestBase() {

    @Test
    fun allow_personalMessage_signsItsBytesUnchanged() {
        mockkObject(WCDelegate)
        mockkObject(EvmMessageSigning)
        signingSucceeds()
        val responses = deferRespondPendingRequest()
        val bytes = byteArrayOf(0xFF.toByte(), 0x00)
        val viewModel = viewModelReadyToSign(
            mockk(relaxed = true),
            wcRequest(payload = WCRequestPayload.PersonalMessage(bytes)),
        )

        val signing = launchUnconfined { viewModel.allow() }
        responses.single()()

        assertTrue(signing.isCompleted)
        coVerify(exactly = 1) { EvmMessageSigning.signPersonalMessage(any(), bytes) }
    }

    @Test
    fun allow_requestExpired_signsAndAnswersNothing() {
        mockkObject(WCDelegate)
        mockkObject(EvmMessageSigning)
        val sessionManager = mockk<WCSessionManager>(relaxed = true) {
            every { startHandling(any()) } throws WCSessionManager.RequestDataError.RequestExpired
        }
        val viewModel = viewModelReadyToSign(mockk(relaxed = true), sessionManager = sessionManager)

        assertThrows(WCSessionManager.RequestDataError.RequestExpired::class.java) {
            runBlocking { viewModel.allow() }
        }

        assertEquals(SessionRequestUI.Initial, viewModel.sessionRequestUi)
        coVerify(exactly = 0) { EvmMessageSigning.signPersonalMessage(any(), any()) }
        verify(exactly = 0) { WCDelegate.respondPendingRequest(any(), any(), any(), any(), any()) }
    }

    @Test
    fun allow_requestExpiresDuringSigning_sendsNoSignature() {
        mockkObject(WCDelegate)
        mockkObject(EvmMessageSigning)
        signingSucceeds()
        every { WCDelegate.respondPendingRequest(any(), any(), any(), any(), any()) } answers { arg<() -> Unit>(3)() }
        val sessionManager = mockk<WCSessionManager>(relaxed = true) {
            every { ensureRequestValid(any()) } throws WCSessionManager.RequestDataError.RequestExpired
        }
        val viewModel = viewModelReadyToSign(mockk(relaxed = true), sessionManager = sessionManager)

        assertThrows(WCSessionManager.RequestDataError.RequestExpired::class.java) {
            runBlocking { viewModel.allow() }
        }

        verify(exactly = 0) { WCDelegate.respondPendingRequest(any(), any(), any(), any(), any()) }
        verify(exactly = 1) { sessionManager.finishHandling(any()) }
    }
}
