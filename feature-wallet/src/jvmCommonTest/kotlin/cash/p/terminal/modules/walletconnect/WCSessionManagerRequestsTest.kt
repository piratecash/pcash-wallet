package cash.p.terminal.modules.walletconnect

import cash.p.terminal.core.StorageLockedException
import cash.p.terminal.modules.walletconnect.request.WCRequestKey
import cash.p.terminal.wallet.ActiveAccountState
import com.reown.walletkit.client.Wallet
import com.reown.walletkit.client.WalletKit
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class WCSessionManagerRequestsTest : WCSessionManagerRequestsTestBase() {

    @Test
    fun sessions_severalOwners_listsOnlyActiveAccounts() {
        assertEquals(listOf("own"), manager.sessions.map { it.topic })

        activeAccountState.value = active(null)
        assertTrue(manager.sessions.isEmpty())
    }

    @Test
    fun pendingRequests_foreignOrOwnerlessSession_returnsNothing() {
        pending += listOf(request(topic = "own"), request(topic = "foreign"), request(topic = "ownerless"))

        assertEquals(1, manager.pendingRequests("own").size)
        assertTrue(manager.pendingRequests("foreign").isEmpty())
        assertTrue(manager.pendingRequests("ownerless").isEmpty())
    }

    @Test
    fun pendingRequests_expiredRequest_isHidden() {
        pending += listOf(request(id = 1, expiry = NOW), request(id = 2, expiry = NOW + 1), request(id = 3))

        assertEquals(listOf(2L, 3L), manager.pendingRequests("own").map { it.id })
    }

    @Test
    fun pendingRequests_answerOnItsWay_isHidden() {
        pending += request()
        tracker.startAnswering(manager.pendingRequests("own").single().key)

        assertTrue(manager.pendingRequests("own").isEmpty())
    }

    @Test
    fun pendingRequests_outsideNamespaces_isRejectedAndHidden() {
        pending += request(chainId = "eip155:abc")

        assertTrue(manager.pendingRequests("own").isEmpty())
        assertEquals(4100, (rejected.single() as Wallet.Model.JsonRpcResponse.JsonRpcError).code)
    }

    @Test
    fun takeNewRequest_foreignSession_opensNothingAndKeepsItPending() {
        pending += request(topic = "foreign")

        assertNull(manager.takeNewRequest(pending.single()))
        assertTrue(rejected.isEmpty())
    }

    @Test
    fun takeNewRequest_foreignMalformedRequest_isStillRejected() {
        pending += request(topic = "foreign", params = "[]")

        assertNull(manager.takeNewRequest(pending.single()))
        assertEquals(-32602, (rejected.single() as Wallet.Model.JsonRpcResponse.JsonRpcError).code)
    }

    @Test
    fun takeNewRequest_deliveredTwice_isReturnedOnce() {
        pending += request()

        assertEquals(1L, manager.takeNewRequest(pending.single())?.id)
        assertNull(manager.takeNewRequest(pending.single()))
    }

    @Test
    fun takeNewRequest_sameIdInAnotherSession_isReturned() {
        every { WCDelegate.getActiveSessions() } returns listOf(wcSession("own", OWNER), wcSession("own-2", OWNER))
        pending += request(topic = "own")
        manager.takeNewRequest(pending.single())
        pending += request(topic = "own-2")

        assertEquals("own-2", manager.takeNewRequest(pending.last())?.topic)
    }

    @Test
    fun activeAccountChanged_pendingProposal_isDropped() = runTest(dispatcher) {
        createManager(backgroundScope).start()
        runCurrent()
        verify(exactly = 0) { WCDelegate.dropPendingProposal() }

        activeAccountState.value = active(OTHER)
        runCurrent()

        verify(exactly = 1) { WCDelegate.dropPendingProposal() }
    }

    @Test
    fun activeAccountChanged_requestsOfPreviousAccount_leaveCounter() = runTest(dispatcher) {
        pending += request()
        val manager = createManager(backgroundScope)
        manager.start()
        runCurrent()
        assertEquals(1, manager.pendingRequestCountFlow.value)

        activeAccountState.value = active(null)
        runCurrent()

        assertEquals(0, manager.pendingRequestCountFlow.value)
        assertTrue(manager.sessionsFlow.value.isEmpty())
    }

    @Test
    fun onSubmitted_pendingRequest_leavesCounterAtOnce() = runTest(dispatcher) {
        val events = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        every { WCDelegate.pendingRequestEvents } returns events
        every { WCDelegate.refreshPendingRequests() } answers { events.tryEmit(Unit) }
        pending += request()
        val manager = createManager(backgroundScope)
        manager.start()
        runCurrent()
        assertEquals(1, manager.pendingRequestCountFlow.value)

        manager.onSubmitted(ownRequest())
        runCurrent()

        assertEquals(0, manager.pendingRequestCountFlow.value)
    }

    @Test
    fun sync_recordedTransactions_onlySettledOnesOfTheAccountAreForgotten() = runTest(dispatcher) {
        val stillPending = wcSentTransaction("own", requestId = 1, accountId = OWNER)
        val beingHandled = wcSentTransaction("own", requestId = 2, accountId = OWNER)
        val foreign = wcSentTransaction("foreign", requestId = 3, accountId = OTHER)
        recorded += listOf(stillPending, beingHandled, foreign, wcSentTransaction("own", 4, OWNER))
        // Expired by the clock but still in the SDK: a clock moved back would make it answerable again.
        pending += request(id = 1, expiry = NOW)
        tracker.startHandling(WCRequestKey("own", 2))

        createManager(backgroundScope).start()
        runCurrent()

        assertEquals(listOf(stillPending, beingHandled, foreign), recorded)
    }

    @Test
    fun sync_sdkFails_keepsRecordedTransactions() = runTest(dispatcher) {
        recorded += wcSentTransaction("own", accountId = OWNER)
        val manager = createManager(backgroundScope)
        manager.start()
        recorded += wcSentTransaction("own", accountId = OWNER)
        every { WCDelegate.getActiveSessions() } returns emptyList()
        every { WalletKit.getPendingListOfSessionRequests(any()) } throws IllegalStateException("not initialized")

        activeAccountState.value = active(OWNER)
        runCurrent()

        assertEquals(1, recorded.size)
    }
}

/** What reaches the screen when the SDK, the account or the request itself is not ready for it. */
class WCSessionManagerVisibilityTest : WCSessionManagerRequestsTestBase() {
    @Test
    fun accountsUnloaded_sessionsAndCounter_areHidden() = runTest(dispatcher) {
        pending += request()
        val manager = createManager(backgroundScope)
        manager.start()
        runCurrent()

        activeAccountState.value = ActiveAccountState.NotLoaded
        runCurrent()

        assertTrue(manager.sessionsFlow.value.isEmpty())
        assertEquals(0, manager.pendingRequestCountFlow.value)
    }

    @Test
    fun activeAccountChanged_previousSyncFailed_isStillSynced() = runTest(dispatcher) {
        val manager = createManager(backgroundScope)
        manager.start()
        runCurrent()

        every { WCDelegate.getActiveSessions() } throws StorageLockedException()
        activeAccountState.value = active(OTHER)
        runCurrent()
        every { WCDelegate.getActiveSessions() } returns listOf(wcSession("own", OWNER))
        activeAccountState.value = active(null)
        runCurrent()
        assertTrue(manager.sessionsFlow.value.isEmpty())
        activeAccountState.value = active(OWNER)
        runCurrent()

        assertEquals(listOf("own"), manager.sessionsFlow.value.map { it.topic })
    }

    @Test
    fun sdkUnavailable_sessionsAndRequests_areEmptyAndTheSdkIsNotAsked() {
        availability = WalletConnectAvailability(available = false)
        val manager = createManager(TestScope(dispatcher))
        pending += request()

        assertTrue(manager.sessions.isEmpty())
        assertNull(manager.nextRequestToShow())
        assertTrue(manager.pendingRequests("own").isEmpty())
        verify(exactly = 0) { WCDelegate.getActiveSessions() }
    }

    @Test
    fun onAccountDeleted_sdkUnavailable_failsSoThatTheAccountStaysRecorded() {
        availability = WalletConnectAvailability(available = false)
        val manager = createManager(TestScope(dispatcher))

        assertThrows(IllegalStateException::class.java) { manager.onAccountDeleted(OWNER) }

        verify(exactly = 0) { WalletKit.deleteSessionsLocally(any()) }
    }

    @Test
    fun nextRequestToShow_siteNotCheckedYet_waitsForTheCheck() {
        pending += request()
        every { WalletKit.getVerifyContext(1L) } returns null
        assertNull(manager.nextRequestToShow())

        every { WalletKit.getVerifyContext(1L) } returns mockk()
        assertEquals(1L, manager.nextRequestToShow()?.id)
    }

    @Test
    fun activeAccountChanged_newSessions_areNeverPublishedWithTheOldCounter() = runTest(dispatcher) {
        pending += request()
        val manager = createManager(backgroundScope)
        manager.start()
        runCurrent()
        val published = mutableListOf<Pair<List<String>, Int>>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            manager.sessionsFlow.collect { sessions ->
                published += sessions.map { it.topic } to manager.pendingRequestCountFlow.value
            }
        }

        activeAccountState.value = active(OTHER)
        runCurrent()

        assertEquals(listOf(listOf("own") to 1, listOf("foreign") to 0), published)
    }

    @Test
    fun nextRequestToShow_shownSentExpiredAndForeign_areSkipped() {
        pending += request(id = 1)
        pending += request(id = 2)
        pending += request(id = 3, expiry = NOW - 1)
        pending += request(id = 4, topic = "foreign")
        pending += request(id = 5)
        recorded += wcSentTransaction("own", requestId = 2, accountId = OWNER)

        val first = requireNotNull(manager.nextRequestToShow())
        assertEquals(1L, first.id)
        assertEquals("Not shown yet, so it is still the next one", 1L, manager.nextRequestToShow()?.id)

        manager.onShown(first)
        val second = requireNotNull(manager.nextRequestToShow())
        assertEquals(5L, second.id)

        manager.onShown(second)
        assertNull(manager.nextRequestToShow())
    }
}
