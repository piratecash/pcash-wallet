package cash.p.terminal.core.adapters.zcash.session

import cash.p.terminal.core.NetworkSettingsStorage
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.managers.OfflineKey
import cash.p.terminal.core.managers.OfflineModeManager
import cash.p.terminal.core.managers.ZcashPrivateLookupManager
import cash.p.terminal.core.managers.ZcashServerManager
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.Wallet
import cash.p.zcash.MempoolEvent
import cash.p.zcash.PoolBalance
import cash.p.zcash.PrivateLookupConfig
import cash.p.zcash.PrivateLookupMode
import cash.p.zcash.ServerConfig
import cash.p.zcash.Transaction
import cash.p.zcash.ZcashWallet
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.horizontalsystems.core.entities.BlockchainType
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

private const val ACCOUNT_ID = "account"
private const val DRAIN_TIMEOUT_MS = 30_000L
private const val SERVER_URL = "https://zec.rocks:443"
private const val NEW_SERVER_URL = "https://eu.zec.rocks:443"

private fun ZcashSessionManager.privateMutex(name: String): Mutex =
    ZcashSessionManager::class.java.getDeclaredField(name)
        .apply { isAccessible = true }
        .get(this) as Mutex

@OptIn(ExperimentalCoroutinesApi::class)
class ZcashSessionManagerTest {

    private val discoveryCoverage = FakeCoverage()

    private val zcashWallet = mockk<ZcashWallet>(relaxed = true) {
        every { mempool() } returns flow<MempoolEvent> { awaitCancellation() }
        coEvery { balance(any(), any()) } returns PoolBalance(emptyMap())
        coEvery { transactions(any()) } returns emptyList<Transaction>()
        coEvery { latestHeight() } returns 0
    }.also { stubDiscovery(it, discoveryCoverage) }

    private val accountType = mockk<AccountType.Mnemonic>(relaxed = true)
    private val account = mockk<Account> {
        every { id } returns ACCOUNT_ID
        every { type } returns accountType
    }
    private val wallet = mockk<Wallet> { every { this@mockk.account } returns this@ZcashSessionManagerTest.account }

    /** What the opener connects to, like the real one reading the server manager at open time. */
    private var currentServerUrl = SERVER_URL

    private val walletOpener = mockk<ZcashWalletOpener> {
        coEvery { open(any()) } answers {
            OpenedZcashWallet(zcashWallet, 0, deepSweepRequired = true, serverUrl = currentServerUrl)
        }
        coEvery { releaseDatabase(any()) } returns true
    }

    private val serverSelected = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    private val serverManager = mockk<ZcashServerManager> {
        every { serverSelectedFlow } returns serverSelected
        every { serverConfig(any()) } answers { ServerConfig(currentServerUrl) }
    }

    private val privateLookupChanged = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val privateLookupManager = mockk<ZcashPrivateLookupManager> {
        every { changedFlow } returns privateLookupChanged
        every { config } returns PrivateLookupConfig(PrivateLookupMode.ON)
    }

    private val scheduler = mockk<ZcashSyncScheduler>(relaxed = true)

    private val offlineModeManager = mockk<OfflineModeManager> {
        every { isNetworkPaused(any<OfflineKey>()) } returns false
    }

    private fun TestScope.manager() = ZcashSessionManager(
        walletOpener = walletOpener,
        scheduler = scheduler,
        offlineModeManager = offlineModeManager,
        dispatcherProvider = TestDispatcherProvider(
            dispatcher = StandardTestDispatcher(testScheduler),
            applicationScope = backgroundScope,
        ),
        networkErrorTracker = mockk(relaxed = true),
        serverManager = serverManager,
        privateLookupManager = privateLookupManager,
        failureReporter = mockk<ZcashDatabaseFailureReporter>(relaxed = true),
        localStorage = mockk<NetworkSettingsStorage>(relaxed = true),
    )

    @Test
    fun acquire_twiceForOneAccount_opensTheWalletOnce() = runTest {
        val manager = manager()

        val first = manager.acquire(wallet)
        val second = manager.acquire(wallet)

        assertSame(first, second)
        coVerify(exactly = 1) { walletOpener.open(wallet) }
    }

    @Test
    fun release_withRemainingReference_keepsTheWalletOpen() = runTest {
        val manager = manager()
        val session = manager.acquire(wallet)
        manager.acquire(wallet)

        manager.release(session)
        advanceUntilIdle()

        coVerify(exactly = 0) { zcashWallet.close() }
    }

    @Test
    fun release_lastReference_closesTheWallet() = runTest {
        val manager = manager()
        val session = manager.acquire(wallet)

        manager.release(session)

        coVerify(exactly = 1) { zcashWallet.close() }
    }

    @Test
    fun acquire_networkPaused_doesNotSubscribeToMempool() = runTest {
        every { offlineModeManager.isNetworkPaused(OfflineKey(ACCOUNT_ID, BlockchainType.Zcash)) } returns true
        val manager = manager()

        manager.acquire(wallet)
        advanceUntilIdle()

        verify(exactly = 0) { zcashWallet.mempool() }
    }

    @Test
    fun release_drainTimesOut_reusesTheSameSession() = runTest {
        val manager = manager()
        val session = manager.acquire(wallet)
        val started = CompletableDeferred<Unit>()
        backgroundScope.launch {
            session.withOperation {
                started.complete(Unit)
                awaitCancellation()
            }
        }
        started.await()

        manager.release(session)
        runCurrent()

        coVerify(exactly = 0) { zcashWallet.close() }
        coVerify(exactly = 1) { scheduler.enqueue(session) }
        verify(exactly = 1) { zcashWallet.mempool() }
        assertSame(session, manager.acquire(wallet))
        runCurrent()
        coVerify(exactly = 2) { scheduler.enqueue(session) }
        verify(exactly = 2) { zcashWallet.mempool() }
        coVerify(exactly = 1) { walletOpener.open(wallet) }
    }

    @Test
    fun closeForErase_lastOwnerReleasesDuringTimeout_keepsTheSessionDormant() = runTest {
        val manager = manager()
        val session = manager.acquire(wallet)
        val started = CompletableDeferred<Unit>()
        val busy = CompletableDeferred<Unit>()
        backgroundScope.launch {
            session.withOperation {
                started.complete(Unit)
                busy.await()
            }
        }
        started.await()
        val erasing = async { manager.closeForErase(ACCOUNT_ID) }
        runCurrent()
        val releasing = async { manager.release(session) }
        runCurrent()

        advanceTimeBy(DRAIN_TIMEOUT_MS + 1)
        runCurrent()

        assertFalse(erasing.await())
        coVerify(exactly = 1) { scheduler.enqueue(session) }
        verify(exactly = 1) { zcashWallet.mempool() }

        busy.complete(Unit)
        advanceUntilIdle()
        releasing.await()

        coVerify(exactly = 1) { zcashWallet.close() }
    }

    @Test
    fun acquire_enqueueInProgress_closeForEraseWaitsForAcquisition() = runTest {
        val enqueueStarted = CompletableDeferred<Unit>()
        val allowEnqueue = CompletableDeferred<Unit>()
        coEvery { scheduler.enqueue(any()) } coAnswers {
            enqueueStarted.complete(Unit)
            allowEnqueue.await()
        }
        val manager = manager()
        val acquiring = async { manager.acquire(wallet) }
        enqueueStarted.await()

        val erasing = async { manager.closeForErase(ACCOUNT_ID) }
        runCurrent()

        assertFalse(acquiring.isCompleted)
        assertFalse(erasing.isCompleted)
        coVerify(exactly = 0) { zcashWallet.close() }

        allowEnqueue.complete(Unit)
        acquiring.await()
        assertTrue(erasing.await())
        coVerify(exactly = 1) { zcashWallet.close() }
    }

    @Test
    fun release_cancelledDuringDrain_restoresTheSameSession() = runTest {
        val manager = manager()
        val session = manager.acquire(wallet)
        val started = CompletableDeferred<Unit>()
        backgroundScope.launch {
            session.withOperation {
                started.complete(Unit)
                awaitCancellation()
            }
        }
        started.await()
        val releasing = launch { manager.release(session) }
        runCurrent()

        releasing.cancel()
        advanceTimeBy(DRAIN_TIMEOUT_MS + 1)
        runCurrent()

        assertSame(session, manager.acquire(wallet))
        coVerify(exactly = 1) { walletOpener.open(wallet) }
    }

    @Test
    fun release_cancelledWhileWaitingForCloseGate_closesTheWallet() = runTest {
        val manager = manager()
        val session = manager.acquire(wallet)
        val closeGate = manager.privateMutex("closeGate")
        closeGate.lock()
        val releasing = launch { manager.release(session) }
        runCurrent()

        releasing.cancel()
        closeGate.unlock()
        advanceUntilIdle()

        coVerify(exactly = 1) { zcashWallet.close() }
    }

    @Test
    fun closeForErase_sessionStillHeldByAdapters_closesTheWallet() = runTest {
        val manager = manager()
        manager.acquire(wallet)
        manager.acquire(wallet)

        val closed = manager.closeForErase(ACCOUNT_ID)

        assertTrue(closed)
        coVerify(exactly = 1) { zcashWallet.close() }
    }

    @Test
    fun closeForErase_unknownAccount_reportsClosed() = runTest {
        assertTrue(manager().closeForErase(ACCOUNT_ID))
    }

    @Test
    fun closeForErase_sessionClosed_releasesTheDatabaseAfterClosingTheWallet() = runTest {
        val manager = manager()
        manager.acquire(wallet)

        manager.closeForErase(ACCOUNT_ID)

        coVerifyOrder {
            zcashWallet.close()
            walletOpener.releaseDatabase(ACCOUNT_ID)
        }
    }

    @Test
    fun closeForErase_unknownAccount_stillReleasesTheDatabase() = runTest {
        manager().closeForErase(ACCOUNT_ID)

        coVerify(exactly = 1) { walletOpener.releaseDatabase(ACCOUNT_ID) }
    }

    @Test
    fun closeForErase_releaseFails_stillReportsClosed() = runTest {
        coEvery { walletOpener.releaseDatabase(ACCOUNT_ID) } throws IllegalStateException("held")
        val manager = manager()
        manager.acquire(wallet)

        assertTrue(manager.closeForErase(ACCOUNT_ID))
    }

    @Test
    fun closeForErase_duringActiveSync_cancelsItAndCloses() = runTest {
        val syncing = CompletableDeferred<Unit>()
        every { zcashWallet.sync(any()) } returns flow { syncing.await() }
        coEvery { zcashWallet.cancelSync() } answers { syncing.complete(Unit) }
        val manager = manager()
        val session = manager.acquire(wallet)
        backgroundScope.launch { session.sync() }
        advanceUntilIdle()

        val closed = manager.closeForErase(ACCOUNT_ID)

        assertTrue(closed)
        coVerify(exactly = 1) { zcashWallet.cancelSync() }
        coVerify(exactly = 1) { zcashWallet.close() }
    }

    @Test
    fun closeForErase_drainTimesOut_returnsTheSessionToService() = runTest {
        val manager = manager()
        val session = manager.acquire(wallet)
        val started = CompletableDeferred<Unit>()
        backgroundScope.launch {
            session.withOperation {
                started.complete(Unit)
                awaitCancellation()
            }
        }
        started.await()

        val closed = manager.closeForErase(ACCOUNT_ID)

        assertFalse(closed)
        coVerify(exactly = 0) { zcashWallet.close() }
        coVerify(exactly = 0) { walletOpener.releaseDatabase(any()) }
        assertSame(session, manager.acquire(wallet))
        coVerify(exactly = 1) { walletOpener.open(wallet) }
    }

    @Test
    fun closeForErase_whileAReleaseIsDraining_doesNotReportTheSessionClosed() = runTest {
        val manager = manager()
        val session = manager.acquire(wallet)
        val started = CompletableDeferred<Unit>()
        backgroundScope.launch {
            session.withOperation {
                started.complete(Unit)
                awaitCancellation()
            }
        }
        started.await()
        backgroundScope.launch { manager.release(session) }
        runCurrent()

        val closed = manager.closeForErase(ACCOUNT_ID)

        assertFalse(closed)
        coVerify(exactly = 0) { zcashWallet.close() }
    }

    @Test
    fun closeForErase_drainTimesOut_keepsTheReferencesAdaptersStillHold() = runTest {
        val manager = manager()
        val session = manager.acquire(wallet)
        manager.acquire(wallet)
        val started = CompletableDeferred<Unit>()
        val busy = CompletableDeferred<Unit>()
        backgroundScope.launch {
            session.withOperation {
                started.complete(Unit)
                busy.await()
            }
        }
        started.await()
        assertFalse(manager.closeForErase(ACCOUNT_ID))
        busy.complete(Unit)
        advanceUntilIdle()

        manager.release(session)
        advanceUntilIdle()

        coVerify(exactly = 0) { zcashWallet.close() }
        assertSame(session, manager.acquire(wallet))
    }

    @Test
    fun release_duringADrainThatTimesOut_stillDropsItsReference() = runTest {
        val manager = manager()
        val session = manager.acquire(wallet)
        manager.acquire(wallet)
        val started = CompletableDeferred<Unit>()
        val busy = CompletableDeferred<Unit>()
        backgroundScope.launch {
            session.withOperation {
                started.complete(Unit)
                busy.await()
            }
        }
        started.await()
        backgroundScope.launch { manager.closeForErase(ACCOUNT_ID) }
        runCurrent()
        backgroundScope.launch { manager.release(session) }
        runCurrent()
        advanceUntilIdle()
        busy.complete(Unit)
        advanceUntilIdle()

        manager.release(session)
        advanceUntilIdle()

        coVerify(exactly = 1) { zcashWallet.close() }
    }

    @Test
    fun release_ofAnErasedSession_keepsItsReplacementOpen() = runTest {
        val replacement = mockk<ZcashWallet>(relaxed = true) {
            every { mempool() } returns flow<MempoolEvent> { awaitCancellation() }
            coEvery { balance(any(), any()) } returns PoolBalance(emptyMap())
            coEvery { transactions(any()) } returns emptyList<Transaction>()
            coEvery { latestHeight() } returns 0
        }
        coEvery { walletOpener.open(any()) } returnsMany listOf(
            OpenedZcashWallet(zcashWallet, 0, deepSweepRequired = true, serverUrl = SERVER_URL),
            OpenedZcashWallet(replacement, 0, deepSweepRequired = true, serverUrl = SERVER_URL),
        )
        val manager = manager()
        val erased = manager.acquire(wallet)
        manager.closeForErase(ACCOUNT_ID)
        manager.acquire(wallet)

        manager.release(erased)

        coVerify(exactly = 0) { replacement.close() }
    }

    @Test
    fun acquire_whileACloseIsDraining_reusesTheSessionInsteadOfOpeningASecondWallet() = runTest {
        val manager = manager()
        val session = manager.acquire(wallet)
        val started = CompletableDeferred<Unit>()
        val busy = CompletableDeferred<Unit>()
        backgroundScope.launch {
            session.withOperation { started.complete(Unit); busy.await() }
        }
        started.await()
        val erase = async { manager.closeForErase(ACCOUNT_ID) }
        runCurrent()

        val acquired = async { manager.acquire(wallet) }
        runCurrent()
        assertFalse(acquired.isCompleted)

        advanceUntilIdle()
        busy.complete(Unit)
        advanceUntilIdle()

        assertFalse(erase.await())
        assertSame(session, acquired.await())
        coVerify(exactly = 1) { walletOpener.open(wallet) }
    }

    @Test
    fun release_whileACloseTakesTheEntry_stillDropsItsReference() = runTest {
        val manager = manager()
        val session = manager.acquire(wallet)
        manager.acquire(wallet)
        val started = CompletableDeferred<Unit>()
        val busy = CompletableDeferred<Unit>()
        backgroundScope.launch {
            session.withOperation { started.complete(Unit); busy.await() }
        }
        started.await()

        // Queueing both on the manager's own lock puts the release exactly inside the handoff of
        // the entry from the registry to the close — the only window where it can be lost.
        val mutex = manager.privateMutex("mutex")
        mutex.lock()
        val erase = async { manager.closeForErase(ACCOUNT_ID) }
        runCurrent()
        val released = async { manager.release(session) }
        runCurrent()
        mutex.unlock()
        advanceUntilIdle()
        released.await()
        assertFalse(erase.await())

        busy.complete(Unit)
        manager.release(session)
        advanceUntilIdle()

        coVerify(exactly = 1) { zcashWallet.close() }
    }

    // --- discovery memo lifetime ---

    @Test
    fun discoveryState_beforeAnySessionIsOpened_isTheHolderTheOpenedSessionUses() = runTest {
        val manager = manager()
        val holder = manager.discoveryState(wallet)

        val session = manager.acquire(wallet)

        assertSame(holder, session.discovery)
        assertSame(holder, manager.discoveryState(wallet))
    }

    @Test
    fun acquire_afterTheSessionWasReleasedAndReopened_doesNotRediscoverTheSameEpoch() = runTest {
        val manager = manager()
        val session = manager.acquire(wallet)
        advanceUntilIdle()
        session.discoverForEpoch(1)

        manager.release(session)
        advanceUntilIdle()
        val reopened = manager.acquire(wallet)
        advanceUntilIdle()
        reopened.discoverForEpoch(1)

        coVerify(exactly = 1) { zcashWallet.discoverTransparentAddresses(any(), any(), any()) }
    }

    @Test
    fun closeForErase_thenReopen_discoversAgain() = runTest {
        val manager = manager()
        val session = manager.acquire(wallet)
        advanceUntilIdle()
        session.discoverForEpoch(1)

        manager.closeForErase(ACCOUNT_ID)
        val reopened = manager.acquire(wallet)
        advanceUntilIdle()
        reopened.discoverForEpoch(1)

        coVerify(exactly = 2) { zcashWallet.discoverTransparentAddresses(any(), any(), any()) }
    }

    @Test
    fun closeForErase_sessionWasNeverOpened_stillDropsTheHolder() = runTest {
        val manager = manager()
        val session = manager.acquire(wallet)
        advanceUntilIdle()
        session.discoverForEpoch(1)
        // Releasing the last reference closes the session, but its discovery holder survives —
        // the erase below finds no open session for the account, taking the early return branch.
        manager.release(session)
        advanceUntilIdle()

        manager.closeForErase(ACCOUNT_ID)

        val reopened = manager.acquire(wallet)
        advanceUntilIdle()
        reopened.discoverForEpoch(1)

        coVerify(exactly = 2) { zcashWallet.discoverTransparentAddresses(any(), any(), any()) }
    }

    @Test
    fun acquire_openerReportsNoDeepSweep_sessionWalksAtTheSteadyGapLimit() = runTest {
        coEvery { walletOpener.open(any()) } returns
            OpenedZcashWallet(zcashWallet, 0, deepSweepRequired = false, serverUrl = SERVER_URL)
        val manager = manager()
        val session = manager.acquire(wallet)
        advanceUntilIdle()

        session.discoverForEpoch(1)

        coVerify(exactly = 1) {
            zcashWallet.discoverTransparentAddresses(
                0,
                ZcashSession.STEADY_GAP_LIMIT,
                ZcashSession.DISCOVERY_CONCURRENCY,
            )
        }
    }

    @Test
    fun acquire_openerReportsTheServer_sessionCarriesIt() = runTest {
        val session = manager().acquire(wallet)

        assertEquals(SERVER_URL, session.serverUrl)
    }

    // --- server switch ---

    @Test
    fun serverSelected_switchesEveryOpenSessionInPlaceThenWakesTheScheduler() = runTest {
        val otherZcashWallet = zcashWalletMock()
        val otherWallet = walletOf("other-account")
        coEvery { walletOpener.open(otherWallet) } answers {
            OpenedZcashWallet(otherZcashWallet, 0, deepSweepRequired = true, serverUrl = currentServerUrl)
        }
        val manager = manager()
        val session = manager.acquire(wallet)
        val other = manager.acquire(otherWallet)
        runCurrent()

        currentServerUrl = NEW_SERVER_URL
        serverSelected.emit(Unit)
        advanceUntilIdle()

        coVerifyOrder {
            zcashWallet.setServer(ServerConfig(NEW_SERVER_URL))
            scheduler.wakeUp()
        }
        coVerify(exactly = 1) { otherZcashWallet.setServer(ServerConfig(NEW_SERVER_URL)) }
        assertEquals(NEW_SERVER_URL, session.serverUrl)
        assertEquals(NEW_SERVER_URL, other.serverUrl)
        coVerify(exactly = 0) { zcashWallet.close() }
        coVerify(exactly = 0) { otherZcashWallet.close() }
        assertSame(session, manager.acquire(wallet))
        coVerify(exactly = 1) { walletOpener.open(wallet) }
    }

    @Test
    fun serverSelected_whileASessionIsOpening_switchesItOnceOpened() = runTest {
        val opening = CompletableDeferred<Unit>()
        coEvery { walletOpener.open(wallet) } coAnswers {
            opening.await()
            OpenedZcashWallet(zcashWallet, 0, deepSweepRequired = true, serverUrl = SERVER_URL)
        }
        val switchedServers = mutableListOf<ServerConfig>()
        coEvery { zcashWallet.setServer(capture(switchedServers)) } returns Unit
        val manager = manager()
        runCurrent()
        val acquiring = async { manager.acquire(wallet) }
        runCurrent()

        currentServerUrl = NEW_SERVER_URL
        serverSelected.emit(Unit)
        runCurrent()
        val switchedBeforeOpen = switchedServers.size
        opening.complete(Unit)
        val session = acquiring.await()
        advanceUntilIdle()

        assertEquals(0, switchedBeforeOpen)
        assertEquals(NEW_SERVER_URL, session.serverUrl)
        assertEquals(listOf(ServerConfig(NEW_SERVER_URL)), switchedServers)
    }

    @Test
    fun privateLookupChanged_openSession_changesItAndStartsATurn() = runTest {
        val manager = manager()
        runCurrent()
        manager.acquire(wallet)

        privateLookupChanged.emit(Unit)
        advanceUntilIdle()

        coVerifyOrder {
            zcashWallet.setPrivateLookup(PrivateLookupConfig(PrivateLookupMode.ON))
            scheduler.wakeUp()
        }
    }

    @Test
    fun syncNow_publicLookup_takesTheConsentBeforeThePass() = runTest {
        val manager = manager()
        val session = manager.acquire(wallet)

        manager.syncNow(ACCOUNT_ID, publicLookup = true)

        coVerifyOrder {
            zcashWallet.publicLookupConsent()
            scheduler.wakeUp()
        }
        assertNotNull(session.privateLookup.takeConsent())
    }

    @Test
    fun syncNow_publicLookupWhileTheWalletOpens_waitsForIt() = runTest {
        val opening = CompletableDeferred<Unit>()
        coEvery { walletOpener.open(wallet) } coAnswers {
            opening.await()
            OpenedZcashWallet(zcashWallet, 0, deepSweepRequired = true, serverUrl = SERVER_URL)
        }
        val manager = manager()
        val acquiring = async { manager.acquire(wallet) }
        runCurrent()
        launch { manager.syncNow(ACCOUNT_ID, publicLookup = true) }
        runCurrent()

        opening.complete(Unit)
        val session = acquiring.await()
        advanceUntilIdle()

        assertNotNull(session.privateLookup.takeConsent())
    }

    @Test
    fun syncNow_plainRetry_givesNoConsent() = runTest {
        val manager = manager()
        val session = manager.acquire(wallet)

        manager.syncNow(ACCOUNT_ID)

        coVerify { scheduler.wakeUp() }
        assertNull(session.privateLookup.takeConsent())
    }

    private fun walletOf(accountId: String): Wallet {
        val otherAccount = mockk<Account> {
            every { id } returns accountId
            every { type } returns accountType
        }
        return mockk { every { account } returns otherAccount }
    }
}
