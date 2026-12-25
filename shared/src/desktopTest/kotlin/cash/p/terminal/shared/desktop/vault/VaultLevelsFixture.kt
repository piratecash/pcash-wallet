package cash.p.terminal.shared.desktop.vault

import cash.p.terminal.core.storage.AccountDaos
import cash.p.terminal.core.storage.AccountsStorage
import cash.p.terminal.entities.MoneroFileRecord
import cash.p.terminal.entities.PendingMultiSwap
import cash.p.terminal.modules.pin.LevelOutcome
import cash.p.terminal.vault.PasswordVault
import cash.p.terminal.vault.VaultAction
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.entities.EnabledWallet
import cash.p.terminal.wallet.entities.SecretString
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import io.horizontalsystems.core.IEncryptionManager
import io.horizontalsystems.core.ILockoutStorage
import io.horizontalsystems.sqlcipher.SqlCipherDriver
import cash.p.terminal.core.TestDispatcherProvider
import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import java.io.File
import java.math.BigDecimal
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

internal const val MAIN_PASSWORD = "Main-password1"
internal const val DURESS_PASSWORD = "Duress-password2"
internal const val NESTED_PASSWORD = "Nested-password3"
internal const val HIDDEN_PASSWORD = "Hidden-password4"
internal const val RESET_PASSWORD = "Reset-password9"

/** Not an Exception: nothing on the way up may treat it as a handled failure. */
internal class SimulatedCrash : Error("simulated crash")

/** Stops the real code path at the n-th time a step is reached; [onReached] acts during the operation. */
internal class TestCheckpoints : StorageCheckpoints {
    val reached = mutableListOf<StorageCheckpoint>()
    var onReached: (StorageCheckpoint) -> Unit = {}
    private var crashAt: StorageCheckpoint? = null
    private var occurrencesLeft = 0

    fun crashAt(checkpoint: StorageCheckpoint, occurrence: Int = 1) {
        crashAt = checkpoint
        occurrencesLeft = occurrence
    }

    override fun reached(checkpoint: StorageCheckpoint) {
        reached += checkpoint
        onReached(checkpoint)
        if (checkpoint == crashAt && --occurrencesLeft == 0) {
            crashAt = null
            throw SimulatedCrash()
        }
    }
}

/** Remembers which key each driver was made for, so a test can check what happened to one store's driver. */
internal class RecordingDriverFactory : SqlCipherDriverFactory {
    val drivers = mutableListOf<Pair<ByteArray, SqlCipherDriver>>()
    var failFor: ByteArray? = null
    var failAll = false
    var gate: QueryCloseGate? = null

    fun driverFor(key: ByteArray): SqlCipherDriver = drivers.last { it.first.contentEquals(key) }.second

    override fun create(key: ByteArray): SqlCipherDriver {
        val driver = spyk(SqlCipherDriver(key))
        every { driver.open(any()) } answers {
            val connection = callOriginal()
            gate?.wrap(connection) ?: connection
        }
        if (failAll || failFor?.contentEquals(key) == true) {
            every { driver.open(any()) } throws ExceptionInInitializerError(UnsatisfiedLinkError("no sqlcipher_jni"))
        }
        drivers += key.copyOf() to driver
        return driver
    }
}

/** Holds the connection's recycle after [targetSql] until the pool closes it: a query caught in flight by a close. */
internal class QueryCloseGate(private val targetSql: String) {
    private val armed = AtomicBoolean(false)
    val held = CountDownLatch(1)

    fun arm() = armed.set(true)

    fun wrap(connection: SQLiteConnection): SQLiteConnection = GatedConnection(connection)

    private inner class GatedConnection(private val connection: SQLiteConnection) : SQLiteConnection by connection {
        @Volatile
        var lastStepped: String? = null
        private val closed = CountDownLatch(1)

        override fun prepare(sql: String): SQLiteStatement {
            val statement = connection.prepare(sql)
            return object : SQLiteStatement by statement {
                override fun step(): Boolean = statement.step().also { lastStepped = sql }
            }
        }

        override fun inTransaction(): Boolean {
            if (lastStepped == targetSql && armed.compareAndSet(true, false)) {
                held.countDown()
                // Not an IllegalStateException: the driver under test would turn that into a cancellation.
                if (!closed.await(WAIT_SECONDS, TimeUnit.SECONDS)) throw AssertionError("Connection was never closed")
            }
            return connection.inTransaction()
        }

        override fun close() {
            connection.close()
            closed.countDown()
        }
    }

    private companion object {
        const val WAIT_SECONDS = 10L
    }
}

/** Each crash point needs its own vault, and the fixture owns the global Koin graph. */
internal fun levelsScenario(block: suspend (VaultLevelsFixture) -> Unit) = runBlocking {
    val fixture = VaultLevelsFixture()
    try {
        block(fixture)
    } finally {
        fixture.tearDown()
    }
}

/** A vault on real SQLCipher files; [relogin] is a new process, as after a crash. */
internal class VaultLevelsFixture(
    preferencesReset: DesktopPreferencesReset = mockk(relaxed = true),
    lockoutStorage: ILockoutStorage = FakeLockoutStorage(),
    io: CoroutineDispatcher = Dispatchers.Unconfined,
) {
    private val base = DesktopVaultFixture(preferencesReset = preferencesReset, lockoutStorage = lockoutStorage)
    val files = base.files
    val dataDirectory = base.dataDirectory
    val checkpoints = TestCheckpoints()
    val driverFactory = RecordingDriverFactory()
    val walletLayer = base.walletLayer
    val lockoutManager = base.lockoutManager
    val lockoutStorage = base.lockoutStorage
    val passwordlessMark = base.passwordlessMark
    val passwordVault: PasswordVault = PasswordVault(files.vaultFile, TEST_ARGON2, files.actionsFile)
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val dispatcherProvider = TestDispatcherProvider(Dispatchers.Unconfined, scope, io = io)

    /** What every vault of this fixture tells the journal; a test sets it before the first unlock. */
    var loginEvents: VaultLoginEvents = VaultLoginEvents.None
    var incompleteReset: IncompleteResetHandler = IncompleteResetHandler.None
    var vault: DesktopVault = newVault()
        private set
    private var decoys: Set<String> = emptySet()

    val router get() = DesktopStorageRouter(vault)
    val accountsStorage get() = AccountsStorage(router)
    val session get() = checkNotNull(vault.openSession())

    init {
        val encryption = object : IEncryptionManager {
            override fun encrypt(data: String) = DesktopSecretFieldsEncryption(vault).encrypt(data)
            override fun decrypt(data: String) = DesktopSecretFieldsEncryption(vault).decrypt(data)
        }
        startKoin { modules(module { single<IEncryptionManager> { encryption } }) }
    }

    suspend fun create(password: String = MAIN_PASSWORD) {
        assertEquals(CreateOutcome.SUCCESS, vault.create(password(password)))
        decoys = kitDirectories().map(File::getName).toSet()
    }

    suspend fun relogin(password: String = MAIN_PASSWORD): UnlockOutcome {
        restart()
        return vault.unlock(password(password))
    }

    /** A new process at the lock screen. */
    suspend fun restart() {
        vault.close()
        vault = newVault()
    }

    suspend fun reloginOk(password: String = MAIN_PASSWORD) = assertEquals(UnlockOutcome.Success, relogin(password))

    suspend fun setDuress(password: String = DURESS_PASSWORD) =
        assertEquals(LevelOutcome.SUCCESS, vault.setDuressPassword(password(password)))

    suspend fun createHidden(password: String = HIDDEN_PASSWORD) =
        assertEquals(LevelOutcome.SUCCESS, vault.createHiddenWallet(password(password)))

    /** Main with a duress holding [duressAccount] and a main-only [mainAccount]. */
    suspend fun mainWithDuress(mainAccount: String = MAIN_ACCOUNT, duressAccount: String = DURESS_ACCOUNT) {
        create()
        setDuress()
        addAccount(mainAccount)
        addAccount(duressAccount)
        router.setLevel(listOf(duressAccount), 1)
    }

    /** One more level than [mainWithDuress], entered through the duress password. */
    suspend fun mainWithNestedDuress() {
        mainWithDuress()
        reloginOk(DURESS_PASSWORD)
        setDuress(NESTED_PASSWORD)
        addAccount(NESTED_ACCOUNT)
        router.setLevel(listOf(NESTED_ACCOUNT), 1)
        reloginOk()
    }

    fun addAccount(id: String) = accountsStorage.save(account(id))

    /** What the lock screen acts on, without the checks of the secrets page. */
    fun publishTag(action: VaultAction, secret: String, slot: Int) =
        passwordVault.publishEraseTag(action, slot, passwordVault.eraseTag(action, password(secret), slot))

    fun store(id: String): AccountDaos = checkNotNull(router.account(id)) { "No store for $id" }

    /** What a running kit keeps writing into its account's store. */
    suspend fun writeKitRows(id: String, tag: String) {
        store(id).walletsDao().insert(EnabledWallet(tokenQueryId = "evm-token-$tag", accountId = id, coinImage = null))
        val secret = SecretString("monero-$tag")
        store(id).moneroFileDao().insert(MoneroFileRecord(id, secret, secret))
    }

    /** The one row with a Room flow over it. */
    suspend fun writeSwap(id: String) = writeSwapTo(store(id), id)

    suspend fun writeSwapTo(store: AccountDaos, id: String) {
        val amount = BigDecimal.ONE
        store.pendingMultiSwapDao().insert(
            PendingMultiSwap(
                id = "swap-$id", accountId = id, createdAt = 0, coinUidIn = "in", blockchainTypeIn = "in",
                amountIn = amount, coinUidIntermediate = "mid", blockchainTypeIntermediate = "mid", coinUidOut = "out",
                blockchainTypeOut = "out", leg1ProviderId = "provider", leg1IsOffChain = false,
                leg1TransactionId = null, leg1AmountOut = null, leg1Status = PendingMultiSwap.STATUS_PENDING,
                leg2ProviderId = null, leg2IsOffChain = null, leg2TransactionId = null, leg2AmountOut = null,
                leg2Status = PendingMultiSwap.STATUS_PENDING, expectedAmountOut = amount,
            )
        )
    }

    fun visibleAccounts(): Map<String, Int> = accountsStorage.allAccounts(0).associate { it.id to it.level }

    /** Contents only: file times are changed on purpose and say nothing about the data. */
    fun accountStoreHashes(): Map<String, String> = files.kitsDirectory.walkTopDown()
        .filter { it.isFile && !it.name.endsWith(".lck") }
        .associate { it.path to MessageDigest.getInstance("SHA-256").digest(it.readBytes()).contentToString() }

    fun pointerCount(accountId: String): Int =
        session.chain.safes.sumOf { safe -> safe.dao.pointers().count { it.accountId == accountId } }

    fun storeKey(accountId: String): ByteArray = session.chain.safes.flatMap { it.dao.pointers() }
        .first { it.accountId == accountId }.storeKey

    fun storeDirectory(accountId: String): File {
        val pointer = session.chain.safes.flatMap { it.dao.pointers() }.first { it.accountId == accountId }
        return files.accountStoreDirectory(pointer.storageId)
    }

    fun accountStoreDirectories(): Int = kitDirectories().count { it.name !in decoys }

    private fun kitDirectories() = files.kitsDirectory.listFiles().orEmpty().filter(File::isDirectory)

    fun opensWith(file: File, key: ByteArray): Boolean = try {
        SqlCipherDriver(key).use { driver ->
            driver.open(file.absolutePath).use { connection ->
                connection.prepare("SELECT count(*) FROM sqlite_master").use { it.step() }
            }
        }
        true
    } catch (e: Exception) {
        false
    }

    fun vaultDirectoryNames(): Set<String> = files.vaultDirectory.listFiles().orEmpty().map(File::getName).toSet()

    fun assertCrashes(block: () -> Unit) {
        assertFailsWith<SimulatedCrash> { block() }
    }

    suspend fun tearDown() {
        vault.close()
        scope.cancel()
        stopKoin()
        base.tearDown()
    }

    private fun newVault() = DesktopVault(
        files = files,
        passwordVault = passwordVault,
        lockoutManager = lockoutManager,
        passwordlessMark = base.passwordlessMark,
        preferencesReset = base.preferencesReset,
        dispatcherProvider = dispatcherProvider,
        driverFactory = driverFactory,
        checkpoints = checkpoints,
        walletLayer = lazyOf(walletLayer),
        loginEvents = lazyOf(object : VaultLoginEvents {
            override fun onEntered(session: DesktopStorageSession) = loginEvents.onEntered(session)
            override fun onFailedUnlock() = loginEvents.onFailedUnlock()
            override fun onEraseContacts() = loginEvents.onEraseContacts()
        }),
        incompleteReset = lazyOf(object : IncompleteResetHandler {
            override fun restartAfterIncompleteReset() = incompleteReset.restartAfterIncompleteReset()
        }),
        noise = TEST_NOISE,
    )

    private fun account(id: String) = Account(
        id = id,
        name = id,
        type = AccountType.EvmAddress("0x$id"),
        origin = AccountOrigin.Created,
        level = 0,
        isBackedUp = true,
    )

    companion object {
        const val MAIN_ACCOUNT = "main-account"
        const val DURESS_ACCOUNT = "duress-account"
        const val NESTED_ACCOUNT = "nested-account"
    }
}
