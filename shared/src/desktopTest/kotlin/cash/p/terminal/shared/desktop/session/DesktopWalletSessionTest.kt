package cash.p.terminal.shared.desktop.session

import cash.p.terminal.modules.contacts.ContactsFileStorage
import cash.p.terminal.modules.contacts.ContactsRepository
import cash.p.terminal.core.PreferencesReloadable
import cash.p.terminal.core.StorageLockedException
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.managers.AmlStatusManager
import cash.p.terminal.core.managers.BitcoinKitDatabaseManager
import cash.p.terminal.core.managers.MoneroHardwareGateway
import cash.p.terminal.core.managers.OfflineModeManager
import cash.p.terminal.core.managers.TonConnectManager
import cash.p.terminal.core.managers.TransactionAdapterManager
import cash.p.terminal.core.managers.WalletServicesStarter
import cash.p.terminal.ledger.domain.LedgerAppAccess
import cash.p.terminal.ledger.ethereum.LedgerTokenDescriptorSync
import cash.p.terminal.ledgerkit.LedgerSession
import cash.p.terminal.modules.walletconnect.WCDelegate
import cash.p.terminal.premium.domain.usecase.CheckPremiumUseCase
import cash.p.terminal.shared.desktop.DesktopDappConnectors
import cash.p.terminal.shared.desktop.DesktopHardwareSessionHolders
import cash.p.terminal.shared.desktop.DesktopLedgerSessionHolders
import cash.p.terminal.shared.desktop.DesktopLogGate
import cash.p.terminal.shared.desktop.DesktopWalletAccountHolders
import cash.p.terminal.shared.desktop.DesktopWalletConnect
import cash.p.terminal.shared.desktop.GatedLogsDao
import cash.p.terminal.shared.desktop.DesktopWalletSession
import cash.p.terminal.shared.desktop.vault.DesktopStorageSession
import cash.p.terminal.shared.desktop.vault.DesktopVault
import cash.p.terminal.shared.desktop.vault.DesktopVaultState
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.managers.UserManager
import io.horizontalsystems.core.DesktopClipboardManager
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.storage.LogEntry
import io.horizontalsystems.core.storage.LogsDao
import io.mockk.clearMocks
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.runs
import io.mockk.unmockkObject
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class DesktopWalletSessionTest {

    private val vaultState = MutableStateFlow<DesktopVaultState>(DesktopVaultState.Locked)
    private val vault = mockk<DesktopVault> {
        every { state } returns vaultState
        every { openSession() } answers { (vaultState.value as? DesktopVaultState.Unlocked)?.session }
    }
    private val userManager = mockk<UserManager>(relaxed = true)
    private val accountManager = mockk<IAccountManager>(relaxed = true)
    private val contactsRepository = mockk<ContactsRepository>(relaxed = true)
    private val checkPremiumUseCase = mockk<CheckPremiumUseCase>(relaxed = true)
    private val walletServicesStarter = mockk<WalletServicesStarter>(relaxed = true)
    private val offlineModeManager = mockk<OfflineModeManager>(relaxed = true)
    private val lazyCheckPremiumUseCase = lazy { checkPremiumUseCase }
    private val adapterManager = mockk<IAdapterManager>(relaxed = true)
    private val lazyAdapterManager = lazy { adapterManager }
    private val tonConnectManager = mockk<TonConnectManager>(relaxed = true)
    private val lazyTonConnectManager = lazy { tonConnectManager }
    private val moneroHardwareGateway = mockk<MoneroHardwareGateway>(relaxed = true)
    private val walletConnect = mockk<DesktopWalletConnect>(relaxed = true)
    private val ledgerTokenDescriptorSync = mockk<LedgerTokenDescriptorSync>(relaxed = true)
    private val lazyLedgerTokenDescriptorSync = lazy { ledgerTokenDescriptorSync }
    private val ledgerSession = mockk<LedgerSession>(relaxed = true)
    private val ledgerAppAccess = mockk<LedgerAppAccess>(relaxed = true)
    private val logGate = DesktopLogGate()
    private val logsDao = mockk<LogsDao>(relaxed = true)
    private val logs = GatedLogsDao(logsDao, logGate)
    private val preferenceHolder = mockk<PreferencesReloadable>(relaxed = true)
    private val lazyPreferenceHolders = lazy { listOf(preferenceHolder) }
    private val clipboard = mockk<DesktopClipboardManager>(relaxed = true)

    @Test
    fun start_resumeOfOneSession_loadsTheWalletOnce() = runTest {
        startSession()
        val unlocked = unlocked()

        vaultState.value = unlocked
        vaultState.value = DesktopVaultState.Locked
        vaultState.value = unlocked

        verify(exactly = 1) { userManager.setUserLevel(0) }
        verify(exactly = 1) { checkPremiumUseCase.startWarmUp() }
        coVerify(exactly = 0) { checkPremiumUseCase.stopWarmUp() }
        verify(exactly = 0) { accountManager.unload() }
    }

    @Test
    fun start_newSession_readsItsOfflineFlagsBeforeItsAccounts() = runTest {
        startSession()
        vaultState.value = unlocked()

        coVerifyOrder {
            offlineModeManager.reload()
            userManager.setUserLevel(0)
        }
    }

    @Test
    fun start_anotherSession_loadsTheWalletAgain() = runTest {
        startSession()

        vaultState.value = unlocked()
        vaultState.value = DesktopVaultState.Locked
        vaultState.value = unlocked()

        verify(exactly = 2) { userManager.setUserLevel(0) }
        verify(exactly = 2) { checkPremiumUseCase.startWarmUp() }
    }

    @Test
    fun start_sessionAlreadyNarrowed_loadsItsRootLevelNotZero() = runTest {
        val session = mockk<DesktopStorageSession>(relaxed = true) { every { rootLevel } returns 1 }
        startSession()

        vaultState.value = DesktopVaultState.Unlocked(session)

        verify(exactly = 1) { userManager.setUserLevel(1) }
        verify(exactly = 0) { userManager.setUserLevel(0) }
    }

    @Test
    fun onLevelNarrowed_runningWarmUp_restartsItAroundTheLevelChange() = runTest {
        val session = startSession()
        vaultState.value = unlocked()

        session.onLevelNarrowed(1)

        coVerifyOrder {
            checkPremiumUseCase.stopWarmUp()
            userManager.setUserLevel(1)
            checkPremiumUseCase.startWarmUp()
        }
    }

    @Test
    fun onSessionClosing_openSession_dropsTheWalletButNotTheSharedContacts() = runTest {
        val session = startSession()
        vaultState.value = unlocked()

        session.onSessionClosing()

        coVerifyOrder {
            checkPremiumUseCase.stopWarmUp()
            accountManager.unload()
            userManager.resetUserLevel()
        }
        verify(exactly = 0) { contactsRepository.clear() }
    }

    @Test
    fun awaitReleased_beforeTheServicesStarted_neverBuildsTheAdapterManagers() = runTest {
        val session = startSession()

        session.awaitReleased(emptySet())

        assertFalse(lazyAdapterManager.isInitialized())
    }

    @Test
    fun start_unlockAfterALock_startsTheWalletServicesOnce() = runTest {
        startSession()

        vaultState.value = unlocked()
        vaultState.value = DesktopVaultState.Locked
        vaultState.value = unlocked()

        coVerify(exactly = 1) { walletServicesStarter.start() }
    }

    @Test
    fun start_firstUnlock_startsTonConnectOnce() = runTest {
        startSession()

        vaultState.value = unlocked()
        vaultState.value = DesktopVaultState.Locked
        vaultState.value = unlocked()

        verify(exactly = 1) { tonConnectManager.start() }
    }

    @Test
    fun start_firstUnlock_startsWalletConnectOnceBeforeTheServices() = runTest {
        startSession()
        coVerify(exactly = 0) { walletConnect.start() }

        vaultState.value = unlocked()
        vaultState.value = DesktopVaultState.Locked
        vaultState.value = unlocked()

        coVerifyOrder {
            walletConnect.start()
            walletServicesStarter.start()
        }
        coVerify(exactly = 1) { walletConnect.start() }
    }

    @Test
    fun pendingProposal_lockLevelChangeOrNewSession_isDropped() = runTest {
        mockkObject(WCDelegate)
        try {
            every { WCDelegate.dropPendingProposal() } just runs
            val session = startSession()
            vaultState.value = unlocked()
            clearMocks(WCDelegate, answers = false)

            vaultState.value = DesktopVaultState.Locked
            verify(exactly = 1) { WCDelegate.dropPendingProposal() }

            session.onLevelNarrowed(1)
            verify(exactly = 2) { WCDelegate.dropPendingProposal() }

            session.onSessionClosing()
            verify(exactly = 3) { WCDelegate.dropPendingProposal() }
        } finally {
            unmockkObject(WCDelegate)
        }
    }

    @Test
    fun awaitReleased_servicesStarted_closesTonConnectOfTheDroppedAccounts() = runTest {
        val session = startSession()
        vaultState.value = unlocked()

        session.awaitReleased(setOf(KEPT_ACCOUNT))

        coVerify(exactly = 1) { tonConnectManager.retainAccounts(setOf(KEPT_ACCOUNT)) }
    }

    @Test
    fun awaitReleased_servicesStarted_dropsTrezorSessionsOfTheHiddenAccounts() = runTest {
        val session = startSession()
        vaultState.value = unlocked()

        session.awaitReleased(setOf(KEPT_ACCOUNT))

        verify(exactly = 1) { moneroHardwareGateway.retainSessions(setOf(KEPT_ACCOUNT)) }
    }

    @Test
    fun awaitReleased_servicesStarted_retainsKeptLedgerProofsAndClosesSession() = runTest {
        val session = startSession()
        vaultState.value = unlocked()

        session.awaitReleased(setOf(KEPT_ACCOUNT))

        verify(exactly = 1) { ledgerAppAccess.retainProofs(setOf(KEPT_ACCOUNT)) }
        verify(exactly = 1) { ledgerSession.close() }
    }

    @Test
    fun onSessionClosing_afterUnlock_stopsDescriptorSyncClearsLedgerProofsAndClosesSession() = runTest {
        val session = startSession()
        vaultState.value = unlocked()

        session.onSessionClosing()

        coVerify(exactly = 1) { ledgerTokenDescriptorSync.stop() }
        verify(exactly = 1) { ledgerAppAccess.retainProofs(emptySet()) }
        verify(exactly = 1) { ledgerSession.close() }
    }

    @Test
    fun onSessionClosing_beforeAnyUnlock_neverBuildsDescriptorSync() = runTest {
        val session = startSession()

        session.onSessionClosing()

        assertFalse(lazyLedgerTokenDescriptorSync.isInitialized())
        verify(exactly = 1) { ledgerAppAccess.retainProofs(emptySet()) }
        verify(exactly = 1) { ledgerSession.close() }
    }

    @Test
    fun start_anotherSession_restartsDescriptorSyncAndStartsTonConnectOnce() = runTest {
        val session = startSession()
        vaultState.value = unlocked()

        session.onSessionClosing()
        vaultState.value = unlocked()

        verify(exactly = 1) { tonConnectManager.start() }
        verify(exactly = 2) { ledgerTokenDescriptorSync.start() }
        coVerify(exactly = 1) { ledgerTokenDescriptorSync.stop() }
    }

    @Test
    fun startWalletServices_delayedDuringOnSessionClosing_skipsAccountHolderServices() = runTest {
        val gate = CompletableDeferred<Unit>()
        coEvery { walletServicesStarter.start() } coAnswers { gate.await() }
        val session = startSession()
        // Keep vault.openSession() non-null to mirror completeSwitch's awaitWalletRelease window.
        vaultState.value = unlocked()

        session.onSessionClosing()
        gate.complete(Unit)

        verify(exactly = 0) { tonConnectManager.start() }
        verify(exactly = 0) { ledgerTokenDescriptorSync.start() }
    }

    @Test
    fun startWalletServices_delayedUntilAfterWipe_skipsAccountHolderServices() = runTest {
        val gate = CompletableDeferred<Unit>()
        coEvery { walletServicesStarter.start() } coAnswers { gate.await() }
        startSession()
        vaultState.value = unlocked()

        vaultState.value = DesktopVaultState.NoVault
        gate.complete(Unit)

        verify(exactly = 0) { tonConnectManager.start() }
        verify(exactly = 0) { ledgerTokenDescriptorSync.start() }
    }

    @Test
    fun start_unlockAfterRecoverableFailure_startsTonConnectOnceAndDescriptorSync() = runTest {
        every { userManager.setUserLevel(0) } throws StorageLockedException() andThen Unit
        startSession()

        vaultState.value = unlocked()
        verify(exactly = 0) { tonConnectManager.start() }
        verify(exactly = 0) { ledgerTokenDescriptorSync.start() }

        vaultState.value = DesktopVaultState.Locked
        vaultState.value = unlocked()

        verify(exactly = 1) { tonConnectManager.start() }
        verify(exactly = 1) { ledgerTokenDescriptorSync.start() }
    }

    @Test
    fun startWalletServices_delayedAcrossCompletedSwitch_keepsTonConnectStartedOnce() = runTest {
        val gate = CompletableDeferred<Unit>()
        coEvery { walletServicesStarter.start() } coAnswers { gate.await() }
        val session = startSession()
        vaultState.value = unlocked()

        session.onSessionClosing()
        vaultState.value = unlocked()
        gate.complete(Unit)

        verify(exactly = 1) { tonConnectManager.start() }
        verify(atLeast = 1) { ledgerTokenDescriptorSync.start() }
    }

    @Test
    fun onSessionClosing_afterUnlock_dropsEveryTrezorSession() = runTest {
        val session = startSession()
        vaultState.value = unlocked()

        session.onSessionClosing()

        verify(exactly = 1) { moneroHardwareGateway.retainSessions(emptySet()) }
    }

    @Test
    fun onSessionClosing_tonConnectBuilt_closesEveryKit() = runTest {
        val session = startSession()
        vaultState.value = unlocked()

        session.onSessionClosing()

        coVerify(exactly = 1) { tonConnectManager.retainAccounts(emptySet()) }
    }

    @Test
    fun onSessionClosing_beforeAnyUnlock_neverBuildsTonConnect() = runTest {
        val session = startSession()

        session.onSessionClosing()

        assertFalse(lazyTonConnectManager.isInitialized())
    }

    @Test
    fun start_noUnlock_neverStartsTheWalletServices() = runTest {
        startSession()

        vaultState.value = DesktopVaultState.NoVault

        coVerify(exactly = 0) { walletServicesStarter.start() }
    }

    @Test
    fun start_noVaultBeforeAnyUnlock_neverBuildsThePremiumUseCase() = runTest {
        startSession()

        vaultState.value = DesktopVaultState.NoVault

        verify { accountManager.unload() }
        assertFalse(lazyCheckPremiumUseCase.isInitialized())
    }

    @Test
    fun start_wipe_stopsWarmUpUnloadsAccountsAndResetsLevelAndTerms() = runTest {
        startSession()
        vaultState.value = unlocked()

        vaultState.value = DesktopVaultState.NoVault

        coVerifyOrder {
            checkPremiumUseCase.stopWarmUp()
            accountManager.unload()
            userManager.resetUserLevel()
            preferenceHolder.reload()
        }
        verify { contactsRepository.clear() }
    }

    @Test
    fun start_unlockRacedByAWipe_keepsFollowingTheVault() = runTest {
        every { userManager.setUserLevel(0) } throws StorageLockedException()
        startSession()

        vaultState.value = unlocked()
        vaultState.value = DesktopVaultState.NoVault

        verify { accountManager.unload() }
    }

    @Test
    fun log_whileALevelReleaseRuns_isDroppedAndWorksAfterIt() = runTest {
        val release = CompletableDeferred<Unit>()
        coEvery { adapterManager.awaitReleased(any()) } coAnswers { release.await() }
        val session = startSession()
        vaultState.value = unlocked()
        session.onLevelNarrowing()
        val running = launch(UnconfinedTestDispatcher(testScheduler)) { session.awaitReleased(emptySet()) }

        logs.insert(LOG_ENTRY)
        verify(exactly = 0) { logsDao.insert(any()) }

        release.complete(Unit)
        running.join()
        logs.insert(LOG_ENTRY)
        verify(exactly = 1) { logsDao.insert(LOG_ENTRY) }
    }

    @Test
    fun log_callMadeDuringARelease_isDroppedEvenIfItRunsAfterTheRelease() {
        logGate.releaseStarted()
        val queuedDuringTheRelease = GatedLogsDao(logsDao, logGate)

        logGate.releaseEnded()
        queuedDuringTheRelease.insert(LOG_ENTRY)

        verify(exactly = 0) { logsDao.insert(any()) }
    }

    @Test
    fun log_levelReleaseCancelledByAColdSwitch_worksAgain() = runTest {
        coEvery { adapterManager.awaitReleased(any()) } coAnswers { awaitCancellation() }
        val session = startSession()
        vaultState.value = unlocked()
        session.onLevelNarrowing()
        val running = launch(UnconfinedTestDispatcher(testScheduler)) { session.awaitReleased(emptySet()) }
        logs.insert(LOG_ENTRY)
        verify(exactly = 0) { logsDao.insert(any()) }

        running.cancelAndJoin()
        session.onSessionClosing()

        logs.insert(LOG_ENTRY)
        verify(exactly = 1) { logsDao.insert(LOG_ENTRY) }
    }

    @Test
    fun log_releaseBeforeTheWalletServicesStarted_worksAgainAtOnce() = runTest {
        val session = startSession()
        session.onLevelNarrowing()

        session.awaitReleased(emptySet())

        logs.insert(LOG_ENTRY)
        verify(exactly = 1) { logsDao.insert(LOG_ENTRY) }
    }

    @Test
    fun log_narrowingFailedBeforeAnyRelease_worksAgainOnceTheSessionCloses() = runTest {
        val session = startSession()
        session.onLevelNarrowing()
        logs.insert(LOG_ENTRY)
        verify(exactly = 0) { logsDao.insert(any()) }

        session.onSessionClosing()

        logs.insert(LOG_ENTRY)
        verify(exactly = 1) { logsDao.insert(LOG_ENTRY) }
    }

    @Test
    fun onPreferencesReset_servicesStarted_reloadsEveryHolder() = runTest {
        val session = startSession()
        vaultState.value = unlocked()

        session.onPreferencesReset()

        verify(exactly = 1) { preferenceHolder.reload() }
    }

    @Test
    fun onPreferencesReset_beforeTheFirstUnlock_neverBuildsTheHolders() = runTest {
        val session = startSession()

        session.onPreferencesReset()

        assertFalse(lazyPreferenceHolders.isInitialized())
    }

    @Test
    fun onStorageErased_servicesStarted_nextSessionRestartsWalletConnectAndSyncsTheLabelsOnce() = runTest {
        val session = startSession()
        vaultState.value = unlocked()

        session.onStorageErasing()
        session.onStorageErased()
        vaultState.value = unlocked()
        vaultState.value = unlocked()

        coVerify(exactly = 1) { walletServicesStarter.start() }
        coVerifyOrder {
            walletConnect.start()
            walletConnect.close()
            walletConnect.start()
            walletServicesStarter.syncLabels()
        }
        coVerify(exactly = 2) { walletConnect.start() }
        coVerify(exactly = 1) { walletServicesStarter.syncLabels() }
    }

    @Test
    fun onPreferencesReset_beforeTheFirstUnlock_reloadsOnceTheNextSessionOpens() = runTest {
        val session = startSession()
        session.onPreferencesReset()

        vaultState.value = unlocked()
        vaultState.value = DesktopVaultState.Locked
        vaultState.value = unlocked()

        verify(exactly = 1) { preferenceHolder.reload() }
    }

    @Test
    fun onStorageErased_copiedSecret_isClearedOnTheMainDispatcher() = runTest {
        val mainThread = Executors.newSingleThreadExecutor { Thread(it, MAIN_THREAD) }.asCoroutineDispatcher()
        val clearedOn = CompletableDeferred<Thread>()
        every { clipboard.clearCopiedSecret() } answers { clearedOn.complete(Thread.currentThread()) }
        try {
            val testDispatchers = TestDispatcherProvider(UnconfinedTestDispatcher(testScheduler), backgroundScope)
            val session = startSession(dispatchers = object : DispatcherProvider by testDispatchers {
                override val main = mainThread
            })

            session.onStorageErased()

            assertEquals(MAIN_THREAD, clearedOn.await().name.substringBefore(" @"))
        } finally {
            mainThread.close()
        }
    }

    @Test
    fun onStorageErased_contactsStillLoading_neverPublishesTheOldContacts() = runTest {
        val reading = CountDownLatch(1)
        val release = CountDownLatch(1)
        val written = CountDownLatch(1)
        val contacts = ContactsRepository(mockk(relaxed = true), object : ContactsFileStorage {
            override fun read(): String {
                reading.countDown()
                release.await()
                return OLD_CONTACTS
            }

            override fun write(json: String) = written.countDown()
        })
        contacts.initialize()
        assertTrue(reading.await(5, TimeUnit.SECONDS))
        val session = startSession(contacts = contacts)

        val erasing = thread { runBlocking { session.onStorageErased() } }
        // The clear has either returned or is waiting for the load: only then may the load go on.
        awaitWaitingOrDone(erasing)
        release.countDown()
        erasing.join(5_000)

        // The clear's write runs on the load's thread, after the load.
        assertTrue(written.await(5, TimeUnit.SECONDS))
        assertEquals(emptyList(), contacts.contactsFlow.value)
    }

    private fun awaitWaitingOrDone(thread: Thread) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (thread.isAlive && thread.state != Thread.State.WAITING && System.nanoTime() < deadline) Thread.sleep(1)
    }

    private fun TestScope.startSession(
        contacts: ContactsRepository = contactsRepository,
        dispatchers: DispatcherProvider =
            TestDispatcherProvider(UnconfinedTestDispatcher(testScheduler), backgroundScope),
    ): DesktopWalletSession {
        return DesktopWalletSession(
            vault = vault,
            userManager = userManager,
            accountManager = accountManager,
            contactsRepository = contacts,
            checkPremiumUseCase = lazyCheckPremiumUseCase,
            walletServicesStarter = lazy { walletServicesStarter },
            accountHolders = DesktopWalletAccountHolders(
                adapterManager = lazyAdapterManager,
                transactionAdapterManager = lazy { mockk<TransactionAdapterManager>(relaxed = true) },
                offlineModeManager = lazy { offlineModeManager },
                bitcoinKitDatabaseManager = lazy { mockk<BitcoinKitDatabaseManager>(relaxed = true) },
                amlStatusManager = lazy { mockk<AmlStatusManager>(relaxed = true) },
                dappConnectors = DesktopDappConnectors(
                    tonConnectManager = lazyTonConnectManager,
                    walletConnect = lazy { walletConnect },
                ),
                hardware = DesktopHardwareSessionHolders(
                    moneroGateway = lazy { moneroHardwareGateway },
                    ledger = DesktopLedgerSessionHolders(
                        tokenDescriptorSync = lazyLedgerTokenDescriptorSync,
                        session = ledgerSession,
                        appAccess = ledgerAppAccess,
                    ),
                ),
                logGate = logGate,
                clipboard = clipboard,
            ),
            preferenceHolders = lazyPreferenceHolders,
            dispatcherProvider = dispatchers,
        ).also { it.start(backgroundScope) }
    }

    private companion object {
        const val MAIN_THREAD = "main-thread"
        const val OLD_CONTACTS = """[{"uid":"old","name":"Old contact","addresses":[]}]"""
        const val KEPT_ACCOUNT = "kept-account"
        val LOG_ENTRY = LogEntry(date = 1, level = 4, actionId = "upper-account", message = "stopping")
    }

    private fun unlocked() = DesktopVaultState.Unlocked(mockk(relaxed = true))
}
