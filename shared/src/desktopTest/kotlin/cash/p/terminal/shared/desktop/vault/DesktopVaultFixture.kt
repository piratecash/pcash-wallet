package cash.p.terminal.shared.desktop.vault

import cash.p.terminal.core.PreferencesReloadable
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.modules.pin.core.LockoutManager
import cash.p.terminal.modules.pin.core.LockoutUntilDateFactory
import cash.p.terminal.modules.pin.core.UptimeProvider
import cash.p.terminal.vault.PasswordVault
import io.horizontalsystems.core.CurrentDateProvider
import io.horizontalsystems.core.ILockoutStorage
import io.horizontalsystems.core.PasswordlessMarkStorage
import io.mockk.mockk
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File
import kotlin.io.path.createTempDirectory
import io.horizontalsystems.sqlcipher.SqlCipherDriver
import io.mockk.every
import java.io.IOException

internal class FakeLockoutStorage : ILockoutStorage {
    override var failedAttempts: Int? = null
    override var lockoutUptime: Long? = null
}

internal class FakePasswordlessMark : PasswordlessMarkStorage {
    override var mainPasswordEmpty: Boolean = false
}

internal class FixedUptimeProvider(var current: Long = 1_000) : UptimeProvider {
    override val uptime: Long
        get() = current
}

/** A vault on a private temp directory; the collaborators a test does not look at are mocks. */
internal class DesktopVaultFixture(
    val dataDirectory: File = createTempDirectory("desktop-vault").toFile(),
    val preferencesReset: DesktopPreferencesReset = mockk(relaxed = true),
    val lockoutStorage: ILockoutStorage = FakeLockoutStorage(),
    val walletLayer: RecordingWalletLayer = RecordingWalletLayer(),
) {
    val files = DesktopVaultFiles(dataDirectory)
    val uptimeProvider = FixedUptimeProvider()
    val passwordlessMark = FakePasswordlessMark()
    val lockoutManager = LockoutManager(
        lockoutStorage,
        uptimeProvider,
        LockoutUntilDateFactory(CurrentDateProvider()),
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun vault(
        driverFactory: SqlCipherDriverFactory = DefaultSqlCipherDriverFactory(),
        passwordVault: PasswordVault = PasswordVault(files.vaultFile, TEST_ARGON2),
        io: CoroutineDispatcher = Dispatchers.Unconfined,
        checkpoints: StorageCheckpoints = NoStorageCheckpoints,
        incompleteReset: IncompleteResetHandler = IncompleteResetHandler.None,
    ): DesktopVault = DesktopVault(
        files = files,
        passwordVault = passwordVault,
        lockoutManager = lockoutManager,
        passwordlessMark = passwordlessMark,
        preferencesReset = preferencesReset,
        dispatcherProvider = TestDispatcherProvider(Dispatchers.Unconfined, scope, io = io),
        driverFactory = driverFactory,
        checkpoints = checkpoints,
        walletLayer = lazyOf(walletLayer),
        incompleteReset = lazyOf(incompleteReset),
        noise = TEST_NOISE,
    )

    fun tearDown() {
        dataDirectory.deleteRecursively()
    }
}

/** The wallet of a test without one: it lets go at once, and tells what it was asked. */
internal class RecordingWalletLayer : DesktopWalletLayer {
    val narrowedTo = mutableListOf<Int>()
    val keptAccountIds = mutableListOf<Set<String>>()
    var sessionClosings = 0
    var storageErasures = 0
    var onNarrowed: suspend (Int) -> Unit = {}
    var onReleased: suspend (Set<String>) -> Unit = {}
    var onErasing: suspend () -> Unit = {}
    var onErased: suspend () -> Unit = {}

    /** The singletons a reset of the stored preferences reloads. */
    var preferenceHolders: List<PreferencesReloadable> = emptyList()

    /** Every call, in order. */
    val calls = mutableListOf<String>()

    override fun onLevelNarrowing() = Unit

    override suspend fun onLevelNarrowed(level: Int) {
        narrowedTo += level
        onNarrowed(level)
    }

    override suspend fun awaitReleased(keptAccountIds: Set<String>) {
        calls += "awaitReleased"
        this.keptAccountIds += keptAccountIds
        onReleased(keptAccountIds)
    }

    override suspend fun onSessionClosing() {
        calls += "onSessionClosing"
        sessionClosings++
    }

    override fun onPreferencesReset() {
        calls += "onPreferencesReset"
        preferenceHolders.forEach(PreferencesReloadable::reload)
    }

    override suspend fun onStorageErasing() {
        calls += "onStorageErasing"
        onErasing()
    }

    override suspend fun onStorageErased() {
        calls += "onStorageErased"
        storageErasures++
        onErased()
    }
}

internal const val PASSWORD = "Correct-horse1"
internal const val NEW_PASSWORD = "Battery-staple2"

internal fun password(value: String = PASSWORD) = value.toCharArray()

/** Waits until the levels the last narrowing left behind are closed. */
internal suspend fun DesktopVault.awaitLevelRelease() {
    levelRelease?.join()
}

internal fun failingDriverFactory() = driverFactoryFailingWith(IOException("no space left on device"))

internal fun driverFactoryFailingWith(failure: Throwable) = object : SqlCipherDriverFactory {
    override fun create(key: ByteArray): SqlCipherDriver = mockk(relaxed = true) {
        every { open(any()) } throws failure
    }
}
