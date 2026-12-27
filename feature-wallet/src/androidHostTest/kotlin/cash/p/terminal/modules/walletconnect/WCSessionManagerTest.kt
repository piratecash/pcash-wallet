package cash.p.terminal.modules.walletconnect

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.storage.AccountsDao
import cash.p.terminal.core.storage.AppDatabase
import cash.p.terminal.core.storage.SingleDatabaseStorageRouter
import cash.p.terminal.core.storage.StaticAppDatabaseProvider
import cash.p.terminal.core.storage.StorageRouter
import cash.p.terminal.modules.walletconnect.request.WCRequestTracker
import cash.p.terminal.modules.walletconnect.storage.WCSentTransactionStorage
import cash.p.terminal.modules.walletconnect.storage.WCSessionStorage
import cash.p.terminal.modules.walletconnect.storage.WalletConnectV2Session
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.ActiveAccountState
import cash.p.terminal.wallet.IAccountManager
import com.reown.walletkit.client.Wallet
import com.reown.walletkit.client.WalletKit
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import io.reactivex.BackpressureStrategy
import io.reactivex.subjects.PublishSubject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class WCSessionManagerTest {

    private val dispatcher = StandardTestDispatcher()
    private val accountsDeleted = PublishSubject.create<Unit>()
    private val accountsDao = mockk<AccountsDao>()
    private val sdkSessions = mutableListOf<SdkSession>()
    private val activeAccount = MutableStateFlow<ActiveAccountState>(ActiveAccountState.NotLoaded)
    private val accountManager = mockk<IAccountManager> {
        every { this@mockk.activeAccount } answers {
            (this@WCSessionManagerTest.activeAccount.value as? ActiveAccountState.ActiveAccount)?.account
        }
        every { activeAccountStateFlow } returns this@WCSessionManagerTest.activeAccount
        every { accountsDeletedFlowable } returns accountsDeleted.toFlowable(BackpressureStrategy.BUFFER)
    }
    private lateinit var database: AppDatabase
    private lateinit var router: StorageRouter
    private lateinit var storage: WCSessionStorage

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val appDatabase = mockk<AppDatabase> {
            every { wcSessionDao() } returns database.wcSessionDao()
            every { syncerStateDao() } returns database.syncerStateDao()
            every { accountsDao() } returns accountsDao
        }
        router = SingleDatabaseStorageRouter(StaticAppDatabaseProvider(appDatabase))
        storage = WCSessionStorage(router)

        mockkObject(WCDelegate, WalletKit)
        // WalletKit methods may be @JvmStatic, which mockkObject does not intercept.
        mockkStatic(WalletKit::class)
        stubSdkStore()
        accountIds(all = listOf(A, B, H), deleted = emptyList())
    }

    @After
    fun tearDown() {
        unmockkAll()
        database.close()
    }

    @Test
    fun accountDeleted_itsSessions_areDeletedLocallyWithoutNetwork() = runTest(dispatcher) {
        sdkSessions += listOf(session(T_A, owner = A), session(T_H, owner = H), session("pending", A, false))
        startManager(active = B)
        val sentTransactions = WCSentTransactionStorage(router)
        listOf(A, H).forEach { sentTransactions.insert(wcSentTransaction(accountId = it, topic = it)) }

        accountIds(all = listOf(A, B, H), deleted = listOf(A))
        accountsDeleted.onNext(Unit)
        runCurrent()

        assertEquals(mapOf<String, String?>(T_H to H), owners())
        assertTrue(sentTransactions.getAll(A).isEmpty())
        assertEquals(1, sentTransactions.getAll(H).size)
        verify(exactly = 0) { WalletKit.disconnectSession(any(), any(), any()) }
    }

    @Test
    fun accountDeleted_localDeleteFails_keepsWorkingAndDeletesOnRetry() = runTest(dispatcher) {
        sdkSessions += session(T_A, owner = A)
        val manager = startManager(active = B)
        accountIds(all = listOf(A, B), deleted = listOf(A))
        every { WalletKit.deleteSessionsLocally(A) } throws IllegalStateException("not initialized")

        accountsDeleted.onNext(Unit)
        runCurrent()
        assertTrue(manager.sessionsFlow.value.isEmpty())

        stubSdkStore()
        manager.onAccountDeleted(A)
        assertTrue(sdkSessions.isEmpty())
    }

    @Test
    fun migration_recordedOwnerExists_bindsToItEvenIfAnotherAccountIsActive() = runTest(dispatcher) {
        sdkSessions += session(T_H, owner = null)
        record(T_H, H)

        val manager = startManager(active = B)

        assertEquals(mapOf<String, String?>(T_H to H), owners())
        assertTrue(manager.sessionsFlow.value.isEmpty())
    }

    @Test
    fun migration_recordedOwnerDeleted_deletesSession() = runTest(dispatcher) {
        sdkSessions += session(T_A, owner = null)
        record(T_A, A)
        accountIds(all = listOf(A, B), deleted = listOf(A))

        startManager(active = B)

        assertTrue(sdkSessions.isEmpty())
    }

    @Test
    fun migration_noRecordAcknowledged_bindsToActiveAccount() = runTest(dispatcher) {
        sdkSessions += session(T_A, owner = null)

        val manager = startManager(active = B)

        assertEquals(listOf(T_A), manager.sessionsFlow.value.map { it.topic })
        assertEquals(mapOf<String, String?>(T_A to B), owners())
    }

    @Test
    fun migration_noRecordUnacknowledged_deletesSession() = runTest(dispatcher) {
        sdkSessions += session(T_A, owner = null, acknowledged = false)

        startManager(active = B)

        assertTrue(sdkSessions.isEmpty())
    }

    @Test
    fun migration_recordedUnacknowledged_isShownOnceSettled() = runTest(dispatcher) {
        sdkSessions += session(T_A, owner = null, acknowledged = false)
        record(T_A, B)
        val manager = startManager(active = B)
        assertTrue(manager.sessionsFlow.value.isEmpty())

        sdkSessions[0] = sdkSessions[0].copy(acknowledged = true)
        activeAccount.value = ActiveAccountState.ActiveAccount(account(B))
        runCurrent()

        assertEquals(listOf(T_A), manager.sessionsFlow.value.map { it.topic })
    }

    @Test
    fun migration_noActiveAccount_waitsForIt() = runTest(dispatcher) {
        sdkSessions += session(T_A, owner = null)
        activeAccount.value = ActiveAccountState.NotLoaded
        startManager()
        assertEquals(mapOf<String, String?>(T_A to null), owners())

        activeAccount.value = ActiveAccountState.ActiveAccount(account(B))
        runCurrent()

        assertEquals(mapOf<String, String?>(T_A to B), owners())
    }

    @Test
    fun migration_unrecordedApprovalSettlesBeforeUnlock_isNotGivenToTheUnlockedAccount() = runTest(dispatcher) {
        sdkSessions += session(T_A, owner = null, acknowledged = false)
        every { WalletKit.deleteSessionLocally(T_A) } throws IllegalStateException("disk full")
        startManager()

        sdkSessions[0] = sdkSessions[0].copy(acknowledged = true)
        stubSdkStore()
        activeAccount.value = ActiveAccountState.ActiveAccount(account(B))
        runCurrent()

        assertTrue(sdkSessions.isEmpty())
    }

    @Test
    fun migration_beforeUnlock_settlesEverythingButUnrecordedSessions() = runTest(dispatcher) {
        accountIds(all = listOf(A, B, H), deleted = listOf(A))
        sdkSessions += listOf(session(T_A, null), session(T_H, null), session("unfinished", null, false))
        record(T_A, A)
        record(T_H, H)

        startManager()

        assertEquals(mapOf<String, String?>(T_H to H), owners())
    }

    @Test
    fun migration_writeFails_skipsThatSessionAndRetriesOnNextSync() = runTest(dispatcher) {
        activeAccount.value = ActiveAccountState.NotLoaded
        val manager = startManager()
        sdkSessions += listOf(session(T_A, null), session(T_H, null))
        record(T_A, A)
        record(T_H, B)
        accountIds(all = listOf(A, B), deleted = listOf(A))
        every { WalletKit.deleteSessionLocally(T_A) } throws IllegalStateException("disk full")

        activeAccount.value = ActiveAccountState.ActiveAccount(account(B))
        runCurrent()
        assertEquals(mapOf<String, String?>(T_A to null, T_H to B), owners())
        assertEquals(listOf(T_H), manager.sessionsFlow.value.map { it.topic })

        stubSdkStore()
        activeAccount.value = ActiveAccountState.ActiveAccount(account(B))
        runCurrent()
        assertEquals(mapOf<String, String?>(T_H to B), owners())
    }

    @Test
    fun migration_ownedSession_isNeverRebound() = runTest(dispatcher) {
        sdkSessions += session(T_A, owner = A)
        record(T_A, B)

        startManager(active = B)

        assertEquals(mapOf<String, String?>(T_A to A), owners())
    }

    private data class SdkSession(val topic: String, val owner: String?, val acknowledged: Boolean)

    private fun session(topic: String, owner: String?, acknowledged: Boolean = true) =
        SdkSession(topic, owner, acknowledged)

    private fun owners() = sdkSessions.associate { it.topic to it.owner }

    private fun record(topic: String, accountId: String) =
        database.wcSessionDao().insert(listOf(WalletConnectV2Session(accountId, topic)))

    private fun stubSdkStore() {
        every { WCDelegate.getActiveSessions() } answers {
            sdkSessions.filter { it.acknowledged }.map { wcSession(it.topic, it.owner) }
        }
        every { WalletKit.getPendingListOfSessionRequests(any()) } returns emptyList()
        every { WalletKit.getAllSessionsForMigration() } answers {
            sdkSessions.map { Wallet.Model.StoredSession(it.topic, it.owner, it.acknowledged) }
        }
        every { WalletKit.setSessionOwner(any(), any()) } answers {
            sdkSessions.replaceAll { if (it.topic == firstArg()) it.copy(owner = secondArg()) else it }
        }
        every { WalletKit.deleteSessionLocally(any()) } answers {
            sdkSessions.removeAll { it.topic == firstArg<String>() }
        }
        every { WalletKit.deleteSessionsLocally(any()) } answers {
            sdkSessions.removeAll { it.owner == firstArg<String>() }
        }
    }

    private fun accountIds(all: List<String>, deleted: List<String>) {
        every { accountsDao.getIds() } returns all
        every { accountsDao.getDeletedIds() } returns deleted
        every { accountManager.getDeletedAccountIds() } returns deleted
    }

    private fun account(id: String) = mockk<Account> { every { this@mockk.id } returns id }

    private suspend fun TestScope.startManager(active: String): WCSessionManager {
        activeAccount.value = ActiveAccountState.ActiveAccount(account(active))
        return startManager()
    }

    private suspend fun TestScope.startManager(): WCSessionManager {
        val manager = WCSessionManager(
            accountManager,
            storage,
            WCSentTransactionStorage(router),
            router,
            requestHandler = mockk(),
            requestTracker = WCRequestTracker(),
            availability = WalletConnectAvailability(available = true),
            dispatcherProvider = TestDispatcherProvider(dispatcher, backgroundScope),
        )
        manager.start()
        runCurrent()
        return manager
    }

    private companion object {
        const val A = "account-a"
        const val B = "account-b"
        const val H = "account-hidden"
        const val T_A = "topic-a"
        const val T_H = "topic-h"
    }
}
