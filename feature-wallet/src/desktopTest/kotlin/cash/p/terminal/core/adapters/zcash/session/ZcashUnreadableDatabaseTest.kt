package cash.p.terminal.core.adapters.zcash.session

import cash.p.terminal.core.managers.IdentityKitStorageNaming
import cash.p.terminal.core.managers.KitPlatformContexts
import cash.p.terminal.core.managers.RestoreSettings
import cash.p.terminal.core.managers.RestoreSettingsManager
import cash.p.terminal.core.managers.ZcashServerManager
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.MnemonicScheme
import cash.p.terminal.wallet.Wallet
import cash.p.zcash.PrivateLookupConfig
import cash.p.zcash.ServerConfig
import cash.p.zcash.ZcashNetwork
import cash.p.zcash.ZcashSdk
import cash.p.zcash.ZcashWallet
import cash.p.zcash.generateSeedPhrase
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.time.Duration.Companion.seconds

private const val ACCOUNT_ID = "account"
private const val BIRTHDAY = 2_500_000
private val OLD_KEY = ByteArray(32) { 1 }
private val CURRENT_KEY = ByteArray(32) { 2 }

/** Against the real native library and offline: only it can tell what opening with a wrong key looks like. */
class ZcashUnreadableDatabaseTest {

    private val server = ServerConfig(url = "http://127.0.0.1:1")
    private val baseDir: File = Files.createTempDirectory("zcash-unreadable").toFile()
    private val contexts = mockk<KitPlatformContexts> {
        every { zcashSharedBaseDir } returns baseDir
        every { zcashBaseDir(any()) } returns baseDir
    }
    private val databaseFiles = ZcashDatabaseFiles(contexts, IdentityKitStorageNaming)

    @After
    fun tearDown() = runBlocking<Unit> {
        ZcashWallet.releaseDatabase(databasePath(), 10.seconds)
        baseDir.deleteRecursively()
    }

    @Test
    fun open_databaseOfAnotherKey_rebuildsTheWallet() = runBlocking {
        createDatabaseWithTheOldKey()

        val opened = opener().open(wallet()).wallet
        val account = opened.accounts().single()
        opened.close()

        assertEquals("Zcash", account.name)
        assertEquals(BIRTHDAY, account.birthHeight)
    }

    private suspend fun createDatabaseWithTheOldKey() {
        databaseFiles.databaseDir(ACCOUNT_ID).mkdirs()
        ZcashSdk.initialize(databaseFiles.dataDir.absolutePath)
        ZcashWallet.open(databasePath(), ZcashNetwork.MAIN, server, OLD_KEY).apply {
            restoreAccount(name = "old", key = ZcashSdk.generateSeedPhrase(), birthHeight = BIRTHDAY - 1)
            close()
        }
        assertTrue(ZcashWallet.releaseDatabase(databasePath(), 10.seconds))
    }

    private fun databasePath() = databaseFiles.databaseFile(ACCOUNT_ID).path

    private fun opener() = ZcashWalletOpenerImpl(
        databaseFiles = databaseFiles,
        localStorage = mockk(relaxed = true),
        restoreSettingsManager = mockk<RestoreSettingsManager> {
            every { settings(any(), any()) } returns RestoreSettings().apply { birthdayHeight = BIRTHDAY.toLong() }
        },
        birthdayProvider = mockk(),
        dbKeyProvider = mockk { every { keyFor(ACCOUNT_ID) } returns ZcashDbKey(CURRENT_KEY, newlyGenerated = false) },
        serverManager = mockk<ZcashServerManager> { every { serverConfig(any()) } returns server },
        privateLookupManager = mockk { every { config } returns PrivateLookupConfig() },
        failureReporter = ZcashDatabaseFailureReporter(databaseFiles, mockk(relaxed = true)),
        addressSearch = mockk(relaxed = true),
    )

    private suspend fun wallet(): Wallet {
        val words = ZcashSdk.generateSeedPhrase().split(" ")
        return mockk(relaxed = true) {
            every { account } returns Account(
                id = ACCOUNT_ID,
                name = "Zcash",
                type = AccountType.Mnemonic(words, "", MnemonicScheme.Standard),
                origin = AccountOrigin.Restored,
                level = 0,
            )
        }
    }
}
