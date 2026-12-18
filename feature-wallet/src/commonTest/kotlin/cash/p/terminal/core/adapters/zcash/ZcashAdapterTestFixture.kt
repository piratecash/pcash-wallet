package cash.p.terminal.core.adapters.zcash

import cash.p.terminal.core.KoinLogsDao
import cash.p.terminal.core.NetworkSettingsStorage
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.adapters.zcash.server.ZcashServerSelector
import cash.p.terminal.core.adapters.zcash.session.ZcashDiscoveryState
import cash.p.terminal.core.adapters.zcash.session.ZcashSession
import cash.p.terminal.core.adapters.zcash.session.ZcashSessionManager
import cash.p.terminal.core.adapters.zcash.session.ZcashOutgoing
import cash.p.terminal.core.adapters.zcash.session.ZcashSessionResult
import cash.p.terminal.core.adapters.zcash.session.ZcashSessionState
import cash.p.terminal.core.managers.BackgroundKeepAliveManager
import cash.p.terminal.core.managers.OfflineModeManager
import cash.p.terminal.core.managers.RestoreSettingsManager
import cash.p.terminal.core.managers.ZcashServerManager
import cash.p.terminal.modules.pin.core.UptimeProvider
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.entities.HardwarePublicKey
import cash.p.terminal.wallet.entities.SecretString
import cash.p.terminal.wallet.entities.TokenType.AddressSpecType
import cash.p.zcash.AccountInfo
import cash.p.zcash.Addresses
import cash.p.zcash.MigrationPhase
import cash.p.zcash.MigrationStatus
import cash.p.zcash.PoolBalance
import cash.p.zcash.PoolSet
import cash.p.zcash.SyncState
import cash.p.zcash.Transaction
import cash.p.zcash.ZcashNetwork
import cash.p.zcash.ZcashSdk
import cash.p.zcash.ZcashWallet
import cash.p.zcash.isSaplingClosed
import io.horizontalsystems.core.IBackgroundManager
import io.horizontalsystems.core.BackgroundManagerState
import io.horizontalsystems.core.logger.AppLog
import io.horizontalsystems.core.storage.LogEntry
import io.horizontalsystems.core.storage.LogsDao
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Shared harness for [ZcashAdapter] tests: a real adapter on top of a mocked session.
 *
 * The session's state is a plain [MutableStateFlow] the test drives directly, so a
 * "sync -> funds arrive" sequence plays out on virtual time; [zcashWallet] answers every call
 * the adapter routes through `withOperation`.
 */
@OptIn(ExperimentalCoroutinesApi::class)
abstract class ZcashAdapterTestFixture {

    protected val dispatcher = StandardTestDispatcher()

    // Separate from the `runTest` scope on purpose: the adapter's collectors never complete on
    // their own, and as children of the `runTest` scope they would make it hang. They live in
    // `appScope` instead, cancelled explicitly in tearDownFixture().
    protected val appScope = CoroutineScope(SupervisorJob() + dispatcher)

    protected val wallet = mockk<Wallet>(relaxed = true)
    protected val localStorage = mockk<NetworkSettingsStorage>(relaxed = true)
    protected val backgroundManager = mockk<IBackgroundManager>(relaxed = true)
    protected val singleUseAddressManager = mockk<ZcashSingleUseAddressManager>(relaxed = true)
    protected val backgroundKeepAliveManager = mockk<BackgroundKeepAliveManager>(relaxed = true)
    protected val offlineModeManager = mockk<OfflineModeManager>(relaxed = true)
    protected val addressDeriver = mockk<ZcashAddressDeriver>()
    protected val accountManager = mockk<IAccountManager>(relaxed = true)
    protected val restoreSettingsManager = mockk<RestoreSettingsManager>(relaxed = true)
    protected val serverManager = mockk<ZcashServerManager>(relaxed = true)
    protected val transparentIndexStore = mockk<ZcashTransparentIndexStore>(relaxed = true) {
        coEvery { recreatedThrough(any()) } returns null
    }
    private val serverSelector = mockk<ZcashServerSelector> { every { statusRows() } returns emptyMap() }

    /** In-memory stand-in for the persisted set, so a restart can be simulated. */
    protected var migrationTxIds = emptySet<String>()
    protected val ironwoodMigrations = ZcashIronwoodMigrationRegistry(localStorage)

    private val sessionStateFlow = MutableStateFlow(
        ZcashSessionState(syncState = SyncState.Connecting)
    )
    protected val backgroundStateFlow = MutableStateFlow(BackgroundManagerState.Unknown)
    protected val foregroundEpochFlow = MutableStateFlow(0)

    protected val zcashWallet = mockk<ZcashWallet>(relaxed = true)
    protected lateinit var session: ZcashSession
    protected val sessionManager = mockk<ZcashSessionManager>(relaxed = true)

    /** The account's discovery holder [ZcashSessionManager.discoveryState] hands out. */
    internal val discoveryState = ZcashDiscoveryState()
    protected lateinit var adapter: ZcashAdapter

    @Before
    fun setUpFixture() {
        Dispatchers.setMain(dispatcher)
        mockkStatic("cash.p.zcash.ZcashSdkKt")
        every { ZcashSdk.isSaplingClosed(any(), any()) } answers {
            thirdArg<ZcashNetwork>() == ZcashNetwork.MAIN && secondArg<Int>() >= 3_685_000
        }

        startKoin {
            modules(module {
                single { backgroundKeepAliveManager }
                single { offlineModeManager }
                single { accountManager }
                single { restoreSettingsManager }
                single { serverManager }
                single { serverSelector }
                single { transparentIndexStore }
                single<UptimeProvider> { mockk { every { uptime } returns 0L } }
            })
        }

        stubAccount()
        stubLocalStorage()
        stubZcashWallet()
        stubWallet()
        stubSession()
        stubSessionManager()
    }

    private fun stubAccount() {
        val accountType = mockk<AccountType.Mnemonic>(relaxed = true) {
            every { words } returns List(24) { "abandon" }
            every { passphrase } returns ""
        }
        val account = mockk<Account>(relaxed = true) {
            every { id } returns ACCOUNT_ID
            every { name } returns "Test"
            every { type } returns accountType
            every { origin } returns AccountOrigin.Created
        }
        every { wallet.account } returns account
        every { backgroundManager.stateFlow } returns backgroundStateFlow
        every { backgroundManager.inForeground } returns true
        every { backgroundManager.foregroundEpoch } returns foregroundEpochFlow
        coEvery { addressDeriver.addresses(any()) } returns Addresses(
            unified = "u1test",
            sapling = "zs1test",
            orchard = null,
            transparent = "t1test",
            diversifierIndex = 0,
        )
    }

    /**
     * Switches [wallet] to a Trezor account and stubs [accountManager] to answer with the
     * account's stored (persisted) metadata, which the adapter reads separately from the
     * frozen [wallet] snapshot. Pass `storedModel = null` to simulate absent/unparseable
     * stored metadata (`accountManager.account(...)` returns null).
     */
    protected fun stubTrezorAccount(
        storedModel: String? = "T2B1",
        storedFirmwareVersion: String = "2.6.0",
    ) {
        val liveAccountType = AccountType.TrezorDevice(
            deviceId = "device-1",
            model = storedModel.orEmpty(),
            firmwareVersion = storedFirmwareVersion,
            walletPublicKey = "xpub-test",
        )
        stubDeviceAccount(liveAccountType, "trezor-viewing-key")
        val storedAccount = storedModel?.let {
            mockk<Account>(relaxed = true) {
                every { type } returns AccountType.TrezorDevice(
                    deviceId = "device-1",
                    model = storedModel,
                    firmwareVersion = storedFirmwareVersion,
                    walletPublicKey = "xpub-test",
                )
            }
        }
        every { accountManager.account(ACCOUNT_ID) } returns storedAccount
    }

    /** Switches [wallet] to a Ledger account, which keeps the device's unified viewing key. */
    protected fun stubLedgerAccount() {
        stubDeviceAccount(AccountType.LedgerDevice("device-1", "nanoSP", "wallet-key"), "ledger-viewing-key")
    }

    private fun stubDeviceAccount(accountType: AccountType, viewingKey: String) {
        val account = mockk<Account>(relaxed = true) {
            every { id } returns ACCOUNT_ID
            every { name } returns "Test"
            every { type } returns accountType
            every { origin } returns AccountOrigin.Created
        }
        every { wallet.account } returns account
        every { wallet.hardwarePublicKey } returns mockk<HardwarePublicKey>(relaxed = true) {
            every { key } returns SecretString(viewingKey)
        }
    }

    private fun stubLocalStorage() {
        every { localStorage.zcashIronwoodMigrationTxIds } answers { migrationTxIds }
        every { localStorage.zcashIronwoodMigrationTxIds = any() } answers {
            migrationTxIds = firstArg()
        }
    }

    private fun stubZcashWallet() {
        coEvery { zcashWallet.accounts() } returns listOf(
            AccountInfo(
                id = DB_ACCOUNT_ID,
                name = "Test",
                birthHeight = BIRTHDAY,
                accountIndex = 0,
                diversifierIndex = 0,
                position = 0,
                height = 0,
                time = 0L,
                balance = 0L,
                hidden = false,
                enabled = true,
                internal = false,
                hardwareWallet = false,
            )
        )
        coEvery { zcashWallet.balance(any(), any()) } returns PoolBalance(emptyMap())
        coEvery { zcashWallet.transactions(any()) } returns emptyList()
        coEvery { zcashWallet.latestHeight() } returns 0
        coEvery { zcashWallet.feePerAction(any()) } answers {
            if (firstArg<Int>() < RATE_BOUNDARY_TARGET) LEGACY_FEE_PER_ACTION else REDUCED_FEE_PER_ACTION
        }
        coEvery { zcashWallet.migrationStatus(any()) } returns MigrationStatus(
            phase = MigrationPhase.MIGRATING,
            standardNotes = 1,
            nonStandardNotes = 0,
            migratedNotes = 0,
        )
    }

    private fun stubSession() {
        session = mockk<ZcashSession>(relaxed = true) {
            every { accountId } returns ACCOUNT_ID
            every { dbAccountId } returns DB_ACCOUNT_ID
            every { state } returns sessionStateFlow
            every { postQuantumKeyError } returns null
            coEvery { withOperation(any<suspend (ZcashWallet) -> Any?>()) } coAnswers {
                ZcashSessionResult.Success(firstArg<suspend (ZcashWallet) -> Any?>()(zcashWallet))
            }
            // The reservation is the session's own concern; the adapter only sees the node's verdict.
            coEvery { broadcastReserved(any()) } coAnswers {
                val result = when (val outgoing = firstArg<ZcashOutgoing>()) {
                    is ZcashOutgoing.Raw -> zcashWallet.broadcast(
                        DB_ACCOUNT_ID,
                        outgoing.transaction,
                        outgoing.height,
                        outgoing.requireOwnInputs,
                    )
                    is ZcashOutgoing.Signed -> zcashWallet.broadcast(
                        DB_ACCOUNT_ID,
                        outgoing.signedPackage,
                        outgoing.plan.height,
                        outgoing.summary,
                    )
                }
                ZcashSessionResult.Success(result)
            }
            coEvery { refresh() } returns ZcashSessionResult.Success(Unit)
            coEvery { accountBirthHeight() } returns BIRTHDAY
        }
        coEvery { sessionManager.acquire(any()) } returns session
        every { sessionManager.discoveryState(any()) } returns discoveryState
    }

    @After
    fun tearDownFixture() {
        if (::adapter.isInitialized) {
            adapter.stop()
        }
        appScope.cancel()
        stopKoin()
        Dispatchers.resetMain()
        unmockkAll()
    }

    /** Stubs on [zcashWallet] that are specific to the subclass's scenarios. */
    protected open fun stubWallet() = Unit

    /** Stubs on [sessionManager] that are specific to the subclass's scenarios. */
    protected open fun stubSessionManager() = Unit

    protected fun createAdapter(
        addressSpecTyped: AddressSpecType? = null,
        signer: ZcashTransactionSigner = ZcashSpendingKeySigner(requireNotNull(wallet.zcashKey())),
    ) = ZcashAdapter(
        wallet = wallet,
        addressSpecTyped = addressSpecTyped,
        backgroundManager = backgroundManager,
        singleUseAddressManager = singleUseAddressManager,
        sessionManager = sessionManager,
        ironwoodMigrations = ironwoodMigrations,
        addressDeriver = addressDeriver,
        dispatcherProvider = TestDispatcherProvider(dispatcher, appScope),
        signer = signer,
    )

    protected fun emitSessionSyncState(syncState: SyncState) {
        sessionStateFlow.update { state ->
            state.copy(
                syncState = syncState,
                latestHeight = (syncState as? SyncState.Syncing)?.target ?: state.latestHeight,
            )
        }
    }

    protected fun emitSessionBalance(
        balance: PoolBalance,
        maxSpendable: Map<PoolSet, Long> = emptyMap(),
    ) {
        sessionStateFlow.update { it.copy(balance = balance, maxSpendable = maxSpendable) }
    }

    protected fun emitSessionTransactions(transactions: List<Transaction>) {
        sessionStateFlow.update { it.copy(minedTransactions = transactions) }
    }

    protected fun emitSessionState(
        syncState: SyncState,
        balance: PoolBalance,
        transactions: List<Transaction>,
        latestHeight: Int,
        maxSpendable: Map<PoolSet, Long> = emptyMap(),
    ) {
        sessionStateFlow.value = ZcashSessionState(
            syncState = syncState,
            balance = balance,
            maxSpendable = maxSpendable,
            latestHeight = latestHeight,
            minedTransactions = transactions,
        )
    }

    protected companion object {
        const val ACCOUNT_ID = "test-account-id"
        const val DB_ACCOUNT_ID = 0
        const val BIRTHDAY = 2_000_000
        const val RATE_BOUNDARY_TARGET = 3_590_000
        const val LEGACY_FEE_PER_ACTION = 5_000L
        const val REDUCED_FEE_PER_ACTION = 1_000L
    }
}

/** Supplies [AppLog]'s DAO through Koin; the log is written from its own thread, so reads wait for the entry. */
internal class CapturedAppLog : AutoCloseable {
    private val entries = CopyOnWriteArrayList<LogEntry>()
    val dao = mockk<LogsDao>(relaxed = true) { every { insert(any()) } answers { entries += firstArg<LogEntry>() } }
    private val koinLogsDao = KoinLogsDao(dao)

    override fun close() = koinLogsDao.close()

    val messages: List<String> get() = entries.map { it.message }

    fun awaitEntry(timeoutMs: Long = 5_000, predicate: (LogEntry) -> Boolean): LogEntry {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            entries.firstOrNull(predicate)?.let { return it }
            Thread.sleep(10)
        }
        error("No matching App Log entry within ${timeoutMs}ms, got: ${messages}")
    }
}
