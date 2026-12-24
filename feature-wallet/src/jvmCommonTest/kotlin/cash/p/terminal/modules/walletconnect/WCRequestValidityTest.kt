package cash.p.terminal.modules.walletconnect

import cash.p.terminal.modules.walletconnect.WCSessionManager.RequestDataError
import com.reown.walletkit.client.WalletKit
import io.mockk.every
import io.mockk.just
import io.mockk.runs
import io.mockk.verify
import kotlin.time.Clock
import kotlin.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class WCRequestValidityTest : WCSessionManagerRequestsTestBase() {

    @Test
    fun ensureRequestValid_requestOfPendingOwnSession_passes() {
        pending += request(expiry = NOW + 1)

        manager.ensureRequestValid(ownRequest())
    }

    @Test
    fun ensureRequestValid_expired_throwsExpired() {
        pending += request(expiry = NOW)

        assertThrows(RequestDataError.RequestExpired::class.java) { manager.ensureRequestValid(ownRequest()) }
    }

    @Test
    fun ensureRequestValid_anotherAccountActive_throwsNotFound() {
        pending += request()
        activeAccountState.value = active(OTHER)

        assertThrows(RequestDataError.RequestNotFoundError::class.java) { manager.ensureRequestValid(ownRequest()) }
    }

    @Test
    fun ensureRequestValid_sessionOwnerDiffersFromRequestOwner_throwsNotFound() {
        pending += request()
        val request = wcRequest(pending.single(), ownerAccountId = OTHER)

        assertThrows(RequestDataError.RequestNotFoundError::class.java) { manager.ensureRequestValid(request) }
    }

    @Test
    fun ensureRequestValid_notPendingAnyMore_throwsAlreadyAnswered() {
        val request = wcRequest(request(), ownerAccountId = OWNER)

        assertThrows(RequestDataError.RequestAlreadyAnswered::class.java) { manager.ensureRequestValid(request) }
    }

    @Test
    fun handling_expiredRequest_isRefusedBeforeAnyAction() {
        pending += request(expiry = NOW)
        var performed = false

        assertThrows(RequestDataError.RequestExpired::class.java) {
            manager.handling(ownRequest()) { performed = true }
        }

        assertFalse(performed)
    }

    @Test
    fun reject_pendingRequest_readsAndAnswersOffTheCallerThread() {
        every { WCDelegate.rejectRequest(any(), any(), any(), any()) } just runs
        pending += request()

        manager.reject(ownRequest())
        verify(exactly = 0) { WalletKit.getPendingListOfSessionRequests(any()) }

        dispatcher.scheduler.runCurrent()
        verify(exactly = 1) { WCDelegate.rejectRequest("own", 1L, any(), any()) }
    }

    @Test
    fun reject_transactionMayBeSent_answersNothing() {
        every { WCDelegate.rejectRequest(any(), any(), any(), any()) } just runs
        pending += request()
        recorded += wcSentTransaction("own", accountId = OWNER)

        manager.reject(ownRequest())
        dispatcher.scheduler.runCurrent()

        verify(exactly = 0) { WCDelegate.rejectRequest(any(), any(), any(), any()) }
        assertEquals("the request stays available", 1, manager.pendingRequests("own").size)
    }

    @Test
    fun reject_recordCannotBeRead_answersNothing() {
        every { WCDelegate.rejectRequest(any(), any(), any(), any()) } just runs
        every { sentTransactions.find(any()) } throws IllegalStateException("locked")
        pending += request()

        manager.reject(ownRequest())
        dispatcher.scheduler.runCurrent()

        verify(exactly = 0) { WCDelegate.rejectRequest(any(), any(), any(), any()) }
    }

    @Test
    fun handling_transactionSentButAnswerFailed_isNeverOfferedAgain() {
        pending += request(expiry = NOW + 1)
        val request = ownRequest()
        manager.handling(request) { manager.onSubmitted(request) }
        tracker.startAnswering(request.key)
        tracker.onAnswerFailed(request.key)

        assertTrue(manager.pendingRequests("own").isEmpty())
        assertThrows(RequestDataError.RequestAlreadyAnswered::class.java) { manager.handling(request) {} }

        every { Clock.System.now() } returns Instant.fromEpochSeconds(NOW + 1)
        assertEquals(RequestDataError.RequestAlreadyAnswered, manager.findRequestError(request))
    }

    @Test
    fun handling_secondDecisionWhileFirstRuns_isRefused() {
        pending += request()
        val request = ownRequest()

        manager.handling(request) {
            assertThrows(RequestDataError.RequestAlreadyAnswered::class.java) { manager.handling(request) {} }
        }

        assertEquals("done", manager.handling(request) { "done" })
    }
}
