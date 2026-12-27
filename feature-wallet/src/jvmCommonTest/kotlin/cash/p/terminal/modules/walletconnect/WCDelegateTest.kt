package cash.p.terminal.modules.walletconnect

import cash.p.terminal.modules.walletconnect.WCSessionManager.RequestDataError
import cash.p.terminal.modules.walletconnect.request.WCRequestKey
import cash.p.terminal.modules.walletconnect.request.WCRequestTracker
import com.reown.walletkit.client.Wallet
import com.reown.walletkit.client.WalletKit
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.runs
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module

class WCDelegateTest {

    private val sessionManager = mockk<WCSessionManager>()
    private val tracker = WCRequestTracker()
    private val responses = mutableListOf<Wallet.Params.SessionRequestResponse>()

    @Before
    fun setUp() {
        startKoin {
            modules(module {
                single { sessionManager }
                single { tracker }
            })
        }
        mockkObject(WalletKit)
        // WalletKit methods may be @JvmStatic, which mockkObject does not intercept.
        mockkStatic(WalletKit::class)
        every { WalletKit.respondSessionRequest(capture(responses), any(), any()) } just runs
        every { WalletKit.rejectSession(any(), any(), any()) } just runs
    }

    @After
    fun tearDown() {
        stopKoin()
        unmockkAll()
        WCDelegate.sessionRequestEvent = null
        WCDelegate.sessionProposalEvent = null
    }

    @Test
    fun onSessionAuthenticate_notSupported_leavesOrdinaryProposal() {
        assertNull(WCDelegate.onSessionAuthenticate)
    }

    @Test
    fun onSessionRequest_newRequest_opensIt() {
        val request = wcRequest()
        every { sessionManager.takeNewRequest(any()) } returns request

        WCDelegate.onSessionRequest(request.sessionRequest, mockk(relaxed = true))

        assertSame(request, WCDelegate.sessionRequestEvent)
    }

    @Test
    fun onSessionRequest_knownRequest_keepsThePresentedOneAndAnnouncesTheCheck() = runBlocking {
        val presented = wcRequest()
        WCDelegate.sessionRequestEvent = presented
        every { sessionManager.takeNewRequest(any()) } returns null
        val announced = async(start = CoroutineStart.UNDISPATCHED) { WCDelegate.pendingRequestEvents.first() }

        WCDelegate.onSessionRequest(presented.sessionRequest, mockk(relaxed = true))

        withTimeout(5_000) { announced.await() }
        assertSame(presented, WCDelegate.sessionRequestEvent)
    }

    @Test
    fun respondPendingRequest_answerNotPublishedYet_secondAnswerIsRefused() {
        val errors = mutableListOf<Throwable>()

        WCDelegate.respondPendingRequest(1L, "topic", "first", onErrorResult = errors::add)
        WCDelegate.respondPendingRequest(1L, "topic", "second", onErrorResult = errors::add)

        assertEquals(1, responses.size)
        assertEquals(listOf<Throwable>(RequestDataError.RequestAlreadyAnswered), errors)
        assertTrue(tracker.isClosed(WCRequestKey("topic", 1L)))
    }

    @Test
    fun respondPendingRequest_answerFails_requestCanBeAnsweredAgain() {
        respondFails()
        WCDelegate.respondPendingRequest(1L, "topic", "first")

        assertFalse(tracker.isClosed(WCRequestKey("topic", 1L)))
    }

    @Test
    fun respondPendingRequest_answerForSentTransactionFails_onlyTheAnswerCanBeRepeated() {
        val key = WCRequestKey("topic", 1L)
        tracker.startHandling(key)
        tracker.onSubmitted(key)
        tracker.finishHandling(key)

        respondFails()
        WCDelegate.respondPendingRequest(1L, "topic", "hash")
        assertFalse(tracker.startHandling(key))
        assertTrue(tracker.isClosed(key))

        val errors = mutableListOf<Throwable>()
        respondSucceeds()
        WCDelegate.respondPendingRequest(1L, "topic", "hash", onErrorResult = errors::add)
        assertTrue(errors.isEmpty())
    }

    @Test
    fun respondPendingRequest_newerRequestPresented_keepsIt() {
        respondSucceeds()
        val newer = wcRequest(wcSessionRequest(id = 2L))
        WCDelegate.sessionRequestEvent = newer

        WCDelegate.respondPendingRequest(1L, "topic", "answer")

        assertSame(newer, WCDelegate.sessionRequestEvent)
    }

    @Test
    fun respondAutomatically_fails_isNotRepeatedUntilReconnected() {
        respondFails()
        val error = Wallet.Model.JsonRpcResponse.JsonRpcError(1L, 4200, "Method not supported")

        WCDelegate.respondAutomatically("topic", error)
        assertTrue(tracker.isClosed(WCRequestKey("topic", 1L)))

        WCDelegate.onConnectionStateChange(Wallet.Model.ConnectionState(isAvailable = true))
        assertFalse(tracker.isClosed(WCRequestKey("topic", 1L)))
    }

    @Test
    fun respondAutomatically_succeeds_notifiesPendingRequestsChanged() = runBlocking {
        respondSucceeds()
        val notified = async(start = CoroutineStart.UNDISPATCHED) { WCDelegate.pendingRequestEvents.first() }

        WCDelegate.respondAutomatically("topic", Wallet.Model.JsonRpcResponse.JsonRpcResult(1L, "null"))

        withTimeout(5_000) { notified.await() }
    }

    @Test
    fun dropPendingProposal_retainedProposal_rejectsItAndClosesItsPage() = runBlocking {
        WCDelegate.sessionProposalEvent = proposal() to mockk(relaxed = true)
        val event = async(start = CoroutineStart.UNDISPATCHED) { WCDelegate.walletEvents.first() }

        WCDelegate.dropPendingProposal()

        assertNull(WCDelegate.sessionProposalEvent)
        verify(exactly = 1) { WalletKit.rejectSession(match { it.proposerPublicKey == KEY }, any(), any()) }
        assertEquals(Wallet.Model.ExpiredProposal("pairing", KEY), withTimeout(5_000) { event.await() })
    }

    @Test
    fun dropPendingProposal_nothingRetained_rejectsNothing() {
        WCDelegate.dropPendingProposal()

        verify(exactly = 0) { WalletKit.rejectSession(any(), any(), any()) }
    }

    @Test
    fun onProposalExpired_anotherProposal_keepsRetainedOne() {
        val retained = proposal() to mockk<Wallet.Model.VerifyContext>(relaxed = true)
        WCDelegate.sessionProposalEvent = retained

        WCDelegate.onProposalExpired(Wallet.Model.ExpiredProposal("pairing", "other-key"))
        assertSame(retained, WCDelegate.sessionProposalEvent)

        WCDelegate.onProposalExpired(Wallet.Model.ExpiredProposal("pairing", KEY))
        assertNull(WCDelegate.sessionProposalEvent)
    }

    private fun respondSucceeds() {
        every { WalletKit.respondSessionRequest(any(), any(), any()) } answers {
            secondArg<(Wallet.Params.SessionRequestResponse) -> Unit>().invoke(firstArg())
        }
    }

    private fun respondFails() {
        every { WalletKit.respondSessionRequest(any(), any(), any()) } answers {
            thirdArg<(Wallet.Model.Error) -> Unit>().invoke(Wallet.Model.Error(IllegalStateException("offline")))
        }
    }

    private fun proposal() = mockk<Wallet.Model.SessionProposal>(relaxed = true) {
        every { proposerPublicKey } returns KEY
        every { pairingTopic } returns "pairing"
    }

    private companion object {
        const val KEY = "proposal-key"
    }
}
