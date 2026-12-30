package cash.p.terminal.core.adapters.zcash.session

import cash.p.terminal.core.managers.AndroidKitPlatformContexts
import android.content.Context
import cash.p.terminal.core.NetworkSettingsStorage
import cash.p.terminal.core.NonFatalReporter
import cash.p.terminal.core.adapters.zcash.CapturedAppLog
import cash.p.terminal.core.adapters.zcash.zcashAppLogger
import cash.p.terminal.core.managers.IdentityKitStorageNaming
import cash.p.terminal.core.managers.RestoreSettings
import cash.p.terminal.core.managers.RestoreSettingsManager
import cash.p.terminal.core.managers.ZcashBirthdayProvider
import cash.p.terminal.core.managers.ZcashPrivateLookupManager
import cash.p.terminal.core.managers.ZcashServerManager
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.Wallet
import cash.p.zcash.AccountInfo
import cash.p.zcash.Addresses
import cash.p.zcash.PrivateLookupConfig
import cash.p.zcash.PrivateLookupMode
import cash.p.zcash.ServerConfig
import cash.p.zcash.Transport
import cash.p.zcash.ZcashException
import cash.p.zcash.ZcashSdk
import cash.p.zcash.ZcashWallet
import cash.p.zcash.deriveSeed
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.spyk
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.test.assertFailsWith
import cash.p.terminal.wallet.MnemonicScheme

private const val ACCOUNT_ID = "account"
private const val BIRTHDAY = 2_500_000
private const val DB_ACCOUNT_ID = 7
private const val UNREADABLE = "error returned from database: (code: 26) file is not a database"

class ZcashWalletOpenerImplTest {

    private lateinit var noBackupDir: File
    private lateinit var databaseFiles: ZcashDatabaseFiles
    private lateinit var failureReporter: ZcashDatabaseFailureReporter

    private val localStorage = mockk<NetworkSettingsStorage>(relaxed = true)
    private val restoreSettingsManager = mockk<RestoreSettingsManager>()
    private val birthdayProvider = mockk<ZcashBirthdayProvider>(relaxed = true)
    private val dbKeyProvider = mockk<ZcashDbKeyProvider>(relaxed = true)
    private val zcashWallet = mockk<ZcashWallet>(relaxed = true)
    private val addressSearch = mockk<ZcashAddressSearch>(relaxed = true)
    private val serverManager = mockk<ZcashServerManager> {
        every { serverConfig(any()) } returns ServerConfig(url = "https://zec.rocks:443", transport = Transport.DIRECT)
    }

    private val privateLookupManager = mockk<ZcashPrivateLookupManager> {
        every { config } returns PrivateLookupConfig()
    }

    @Before
    fun setUp() {
        noBackupDir = Files.createTempDirectory("zcash-open").toFile()
        databaseFiles = ZcashDatabaseFiles(AndroidKitPlatformContexts(mockk<Context> { every { noBackupFilesDir } returns noBackupDir }),
            IdentityKitStorageNaming,)
        failureReporter = ZcashDatabaseFailureReporter(databaseFiles, mockk<NonFatalReporter>(relaxed = true))

        mockkObject(ZcashSdk)
        mockkStatic("cash.p.zcash.ZcashSdkKt")
        mockkObject(ZcashWallet.Companion)
        coEvery { ZcashSdk.initialize(any(), any()) } returns Unit
        coEvery { ZcashWallet.open(any(), any(), any(), any()) } returns zcashWallet
        coEvery { ZcashWallet.releaseDatabase(any(), any()) } returns true
        coEvery { zcashWallet.accounts() } returns emptyList()
        coEvery { zcashWallet.restoreAccount(any(), any(), any(), any(), any(), any()) } returns DB_ACCOUNT_ID

        every { dbKeyProvider.keyFor(ACCOUNT_ID) } returns ZcashDbKey(ByteArray(32), newlyGenerated = false)
        every { restoreSettingsManager.settings(any(), any()) } returns
            RestoreSettings().apply { birthdayHeight = BIRTHDAY.toLong() }
    }

    @After
    fun tearDown() {
        unmockkAll()
        noBackupDir.deleteRecursively()
    }

    @Test
    fun open_existingDatabase_reusesItsAccount() = runTest {
        coEvery { zcashWallet.accounts() } returns listOf(accountInfo())

        assertEquals(DB_ACCOUNT_ID, opener().open(wallet()).dbAccountId)
        coVerify(exactly = 0) { zcashWallet.restoreAccount(any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun open_afterErase_restoresFromTheStoredBirthday() = runTest {
        assertEquals(DB_ACCOUNT_ID, opener().open(wallet()).dbAccountId)

        coVerify(exactly = 1) {
            zcashWallet.restoreAccount(
                name = any(),
                key = "one two three",
                birthHeight = BIRTHDAY,
                passphrase = "",
            )
        }
    }

    @Test
    fun open_createdAccountWithStoredZero_restoresFromZero() = runTest {
        every { restoreSettingsManager.settings(any(), any()) } returns RestoreSettings().apply { birthdayHeight = 0 }
        CapturedAppLog().use { appLog ->
            opener().open(wallet(origin = AccountOrigin.Created))
            appLog.awaitEntry { it.message.startsWith("open: done") }

            assertTrue(appLog.messages.contains("restore: birthSource=setting birth=0"))
        }
        coVerify(exactly = 1) {
            zcashWallet.restoreAccount(name = any(), key = any(), birthHeight = 0, passphrase = any())
        }
        verify(exactly = 0) { birthdayProvider.heightForUnknownCreationDate }
    }

    @Test
    fun open_createdAccountWithoutStoredHeight_doesNotRestoreFromTodaysHeight() = runTest {
        every { restoreSettingsManager.settings(any(), any()) } returns RestoreSettings()
        every { birthdayProvider.getLatestCheckpointBlockHeight() } returns 3_700_000L
        every { birthdayProvider.heightForUnknownCreationDate } returns 3_424_810L

        opener().open(wallet(origin = AccountOrigin.Created))

        coVerify(exactly = 1) {
            zcashWallet.restoreAccount(name = any(), key = any(), birthHeight = 3_424_810, passphrase = any())
        }
    }

    @Test
    fun open_blankPassphrase_restoresWithItVerbatim() = runTest {
        opener().open(wallet(passphrase = "  "))

        coVerify(exactly = 1) {
            zcashWallet.restoreAccount(
                name = any(),
                key = "one two three",
                birthHeight = BIRTHDAY,
                passphrase = "  ",
            )
        }
    }

    @Test
    fun open_lostDbKey_dropsTheDatabaseAndRestoresFresh() = runTest {
        val leftover = databaseFiles.databaseFile(ACCOUNT_ID)
            .apply { parentFile?.mkdirs() }
            .apply { writeText("encrypted with a key that is gone") }
        every { dbKeyProvider.keyFor(ACCOUNT_ID) } returns ZcashDbKey(ByteArray(32), newlyGenerated = true)

        assertEquals(DB_ACCOUNT_ID, opener().open(wallet()).dbAccountId)

        assertFalse(leftover.exists())
        coVerify(exactly = 1) { zcashWallet.restoreAccount(any(), any(), any(), any(), any(), any()) }
        // Transparent-address discovery is periodic now (ZcashSyncScheduler), not part of opening
        // the wallet: the coverage record died with the deleted database, so the session's own
        // first walk will be deep.
        coVerify(exactly = 0) { zcashWallet.discoverTransparentAddresses(any(), any(), any()) }
    }

    @Test
    fun open_pristineAccount_reportsNoDeepSweepRequired() = runTest {
        databaseFiles.markPristine(ACCOUNT_ID)

        assertFalse(opener().open(wallet()).deepSweepRequired)
    }

    @Test
    fun open_accountNotPristine_reportsDeepSweepRequired() = runTest {
        assertTrue(opener().open(wallet()).deepSweepRequired)
    }

    @Test
    fun open_lostDbKeyWithADatabase_dropsTheMarkWithTheDatabase() = runTest {
        val leftover = databaseFiles.databaseFile(ACCOUNT_ID)
            .apply { parentFile?.mkdirs() }
            .apply { writeText("encrypted with a key that is gone") }
        databaseFiles.markPristine(ACCOUNT_ID)
        every { dbKeyProvider.keyFor(ACCOUNT_ID) } returns ZcashDbKey(ByteArray(32), newlyGenerated = true)

        val opened = opener().open(wallet())

        assertFalse(leftover.exists())
        assertFalse(databaseFiles.isPristine(ACCOUNT_ID))
        assertTrue(opened.deepSweepRequired)
    }

    @Test
    fun open_firstOpenOfAPristineAccount_keepsTheMark() = runTest {
        databaseFiles.markPristine(ACCOUNT_ID)
        every { dbKeyProvider.keyFor(ACCOUNT_ID) } returns ZcashDbKey(ByteArray(32), newlyGenerated = true)

        val opened = opener().open(wallet())

        assertTrue(databaseFiles.isPristine(ACCOUNT_ID))
        assertFalse(opened.deepSweepRequired)
    }

    @Test
    fun open_usesTheSelectedServer() = runTest {
        every { serverManager.serverConfig(true) } returns
            ServerConfig(url = "https://my.node.io:443", transport = Transport.TOR)
        every { localStorage.torEnabled } returns true

        opener().open(wallet())

        coVerify(exactly = 1) {
            ZcashWallet.open(
                any(), any(), ServerConfig(url = "https://my.node.io:443", transport = Transport.TOR), any(),
            )
        }
    }

    @Test
    fun open_privateLookupSelected_everyAttemptUsesIt() = runTest {
        val config = PrivateLookupConfig(PrivateLookupMode.ON, "https://search.example.com")
        every { privateLookupManager.config } returns config
        storedDatabase()
        coEvery { ZcashWallet.open(any(), any(), any(), any(), any()) } throws
            ZcashException(UNREADABLE) andThen zcashWallet

        opener().open(wallet())

        coVerify(exactly = 2) { ZcashWallet.open(any(), any(), any(), any(), config) }
    }

    @Test
    fun open_writesOneLinePerStep() = runTest {
        CapturedAppLog().use { appLog ->
            every { dbKeyProvider.keyFor(ACCOUNT_ID) } returns
                ZcashDbKey(ByteArray(32) { 0xAB.toByte() }, newlyGenerated = false)

            opener().open(wallet(words = listOf("zebra", "quartz", "nimbus")))
            appLog.awaitEntry { it.message.startsWith("open: done") }

            val lines = appLog.messages
            val opening = "open: db=absent key=stored deepSweep=true legacyDir=absent " +
                "server=https://zec.rocks:443 transport=DIRECT"
            assertTrue(lines.any { it.startsWith(opening) && " dir=" in it })
            assertTrue(lines.contains("restore: birthSource=setting birth=$BIRTHDAY"))
            assertTrue(lines.any { it.startsWith("open: done dbAccountId=$DB_ACCOUNT_ID accounts=0 elapsed=") })
            val forbidden = listOf("zebra", "quartz", "nimbus", "abababab")
            assertTrue(lines.none { line -> forbidden.any { it in line } })
        }
    }

    @Test
    fun open_databaseFailure_logsFilesystemDiagnosticsAndRethrows() = runTest {
        CapturedAppLog().use { appLog ->
            val failure = ZcashException("error returned from database: (code: 14) unable to open database file")
            coEvery { ZcashWallet.open(any(), any(), any(), any()) } throws failure

            val thrown = assertFailsWith<ZcashException> { opener().open(wallet()) }

            assertSame(failure, thrown)
            appLog.awaitEntry { it.message.startsWith("db-fs:") }
        }
    }

    @Test
    fun open_unreadableDatabase_erasesItAndRestoresFromTheStoredBirthday() = runTest {
        val database = storedDatabase()
        databaseFiles.markPristine(ACCOUNT_ID)
        failFirstOpen(ZcashException(UNREADABLE))

        assertTrue(opener().open(wallet()).deepSweepRequired)

        assertFalse(database.exists())
        verifyOpens(2)
        coVerify(exactly = 1) { addressSearch.clear(ACCOUNT_ID) }
        coVerify(exactly = 1) {
            zcashWallet.restoreAccount(name = any(), key = any(), birthHeight = BIRTHDAY, passphrase = any())
        }
    }

    @Test
    fun open_otherDatabaseFailureQuotingAnUnreadableOne_keepsTheDatabase() = runTest {
        assertOpenFailsKeeping(
            storedDatabase(),
            "error returned from database: (code: 14) unable to open database file [sqlite: 26: $UNREADABLE]",
        )
        coVerify(exactly = 0) { addressSearch.clear(any()) }
    }

    @Test
    fun open_unreadableAgainAfterTheErase_throwsWithoutAThirdOpen() = runTest {
        storedDatabase()
        coEvery { ZcashWallet.open(any(), any(), any(), any()) } throws ZcashException(UNREADABLE)

        assertFailsWith<ZcashException> { opener().open(wallet()) }

        verifyOpens(2)
    }

    @Test
    fun open_unreadableDatabaseStaysHeld_keepsTheKeyAndReportsTheFailure() = runTest {
        assertOpenFailsKeeping(heldDatabase())
        verify(exactly = 0) { dbKeyProvider.drop(any()) }
    }

    @Test
    fun open_unreadableDatabaseReleasedLate_isErasedOnALaterAttempt() = runTest {
        val holder = heldDatabase()
        failFirstOpen(ZcashException(UNREADABLE))
        launch {
            delay(250)
            holder.delete()
        }

        assertEquals(DB_ACCOUNT_ID, opener().open(wallet()).dbAccountId)

        assertFalse(databaseFiles.databaseFile(ACCOUNT_ID).exists())
    }

    @Test
    fun open_searchProgressCannotBeCleared_keepsTheUnreadableDatabase() = runTest {
        coEvery { addressSearch.clear(ACCOUNT_ID) } throws RuntimeException("locked")

        assertOpenFailsKeeping(storedDatabase())
    }

    @Test
    fun open_unreadableDatabaseNotReleasedByTheKit_isKept() = runTest {
        coEvery { ZcashWallet.releaseDatabase(any(), any()) } returns false

        assertOpenFailsKeeping(storedDatabase())
    }

    @Test
    fun open_vaultLocksDuringTheOpen_stillHandsOverTheWallet() = runTest {
        databaseFiles = spyk(databaseFiles)
        every { databaseFiles.isPristine(ACCOUNT_ID) } returns true andThenThrows IllegalStateException("locked")

        assertTrue(opener().open(wallet()).deepSweepRequired)
    }

    @Test
    fun open_restoreDatabaseFailure_logsFilesystemDiagnosticsAndRethrows() = runTest {
        CapturedAppLog().use { appLog ->
            val failure = ZcashException("unable to open database file")
            coEvery { zcashWallet.restoreAccount(any(), any(), any(), any(), any(), any()) } throws failure

            val thrown = assertFailsWith<ZcashException> { opener().open(wallet()) }

            assertSame(failure, thrown)
            appLog.awaitEntry { it.message.startsWith("db-fs:") }
        }
    }

    @Test
    fun open_restoreFails_closesTheOpenedWallet() = runTest {
        val failure = ZcashException("restore failed")
        coEvery { zcashWallet.restoreAccount(any(), any(), any(), any(), any(), any()) } throws failure

        assertSame(failure, assertFailsWith<ZcashException> { opener().open(wallet()) })

        coVerify(exactly = 1) { zcashWallet.close() }
    }

    @Test
    fun open_succeeds_keepsTheWalletOpen() = runTest {
        opener().open(wallet())

        coVerify(exactly = 0) { zcashWallet.close() }
    }

    @Test
    fun open_networkFailure_doesNotLogFilesystemDiagnostics() = runTest {
        CapturedAppLog().use { appLog ->
            coEvery { ZcashWallet.open(any(), any(), any(), any()) } throws ZcashException("connect timed out")

            assertFailsWith<ZcashException> { opener().open(wallet()) }
            zcashAppLogger(ACCOUNT_ID).info("sentinel")
            appLog.awaitEntry { it.message == "sentinel" }

            assertTrue(appLog.messages.none { it.startsWith("db-fs:") })
        }
    }

    @Test
    fun open_logsServerWithoutUserInfo() = runTest {
        CapturedAppLog().use { appLog ->
            every { serverManager.serverConfig(any()) } returns ServerConfig(url = "https://user:pw@host.io:443")

            opener().open(wallet())
            val line = appLog.awaitEntry { it.message.startsWith("open: db=") }.message

            assertTrue(line.contains("server=https://host.io:443"))
            assertFalse(line.contains("user"))
            assertFalse(line.contains("pw"))
        }
    }

    @Test
    fun open_successfulOpen_checksDatabase() = runTest {
        val reporter = mockk<ZcashDatabaseFailureReporter>(relaxed = true)

        opener(reporter).open(wallet())

        verify(exactly = 1) { reporter.checkCantOpen(any()) }
    }

    @Test
    fun open_anyOpen_marksProcessStartBeforeOpening() = runTest {
        val reporter = mockk<ZcashDatabaseFailureReporter>(relaxed = true)

        opener(reporter).open(wallet())

        coVerifyOrder {
            reporter.processStarted(any())
            ZcashWallet.open(any(), any(), any(), any())
        }
    }

    @Test
    fun open_selectedServer_reportsItsUrl() = runTest {
        assertEquals("https://zec.rocks:443", opener().open(wallet()).serverUrl)
    }

    @Test
    fun open_databaseWithoutThePostQuantumKey_registersItAndWipesTheSeed() = runTest {
        val seed = ByteArray(64) { 5 }
        coEvery { ZcashSdk.deriveSeed("one two three", "pass") } returns seed
        coEvery { zcashWallet.addresses(DB_ACCOUNT_ID) } returns addresses(postQuantum = null)
        var seedAtRegistration: ByteArray? = null
        coEvery { zcashWallet.registerPostQuantumKey(DB_ACCOUNT_ID, any()) } coAnswers {
            seedAtRegistration = secondArg<ByteArray>().copyOf()
            "tu1pq"
        }

        val opened = opener().open(wallet(passphrase = "pass"))

        assertArrayEquals(ByteArray(64) { 5 }, seedAtRegistration)
        assertArrayEquals(ByteArray(64), seed)
        assertNull(opened.postQuantumKeyError)
    }

    @Test
    fun open_postQuantumKeyAlreadyStored_skipsTheSeed() = runTest {
        coEvery { zcashWallet.addresses(DB_ACCOUNT_ID) } returns addresses(postQuantum = "tu1pq")

        opener().open(wallet())

        coVerify(exactly = 0) { ZcashSdk.deriveSeed(any(), any()) }
        coVerify(exactly = 0) { zcashWallet.registerPostQuantumKey(any(), any()) }
    }

    @Test
    fun open_postQuantumRegistrationFails_opensTheWalletWithTheError() = runTest {
        val failure = ZcashException("[seed-mismatch] another wallet")
        coEvery { ZcashSdk.deriveSeed(any(), any()) } returns ByteArray(64)
        coEvery { zcashWallet.addresses(DB_ACCOUNT_ID) } returns addresses(postQuantum = null)
        coEvery { zcashWallet.registerPostQuantumKey(any(), any()) } throws failure

        val opened = opener().open(wallet())

        assertEquals(zcashWallet, opened.wallet)
        assertEquals(failure, opened.postQuantumKeyError)
        coVerify(exactly = 0) { zcashWallet.close() }
    }

    @Test
    fun open_cancelledDuringPostQuantumRegistration_closesTheOpenedWallet() = runTest {
        coEvery { ZcashSdk.deriveSeed(any(), any()) } returns ByteArray(64)
        coEvery { zcashWallet.addresses(DB_ACCOUNT_ID) } returns addresses(postQuantum = null)
        coEvery { zcashWallet.registerPostQuantumKey(any(), any()) } throws CancellationException("left Receive")

        assertFailsWith<CancellationException> { opener().open(wallet()) }

        coVerify(exactly = 1) { zcashWallet.close() }
    }

    private fun addresses(postQuantum: String?) = Addresses(
        unified = "u1test",
        sapling = "zs1test",
        orchard = "u1orchard",
        transparent = "t1test",
        diversifierIndex = 0,
        postQuantum = postQuantum,
    )

    private fun opener(failureReporter: ZcashDatabaseFailureReporter = this.failureReporter) = ZcashWalletOpenerImpl(
        databaseFiles = databaseFiles,
        localStorage = localStorage,
        restoreSettingsManager = restoreSettingsManager,
        birthdayProvider = birthdayProvider,
        dbKeyProvider = dbKeyProvider,
        serverManager = serverManager,
        privateLookupManager = privateLookupManager,
        failureReporter = failureReporter,
        addressSearch = addressSearch,
    )

    private fun failFirstOpen(failure: ZcashException) {
        coEvery { ZcashWallet.open(any(), any(), any(), any()) } throws failure andThen zcashWallet
    }

    private suspend fun assertOpenFailsKeeping(file: File, message: String = UNREADABLE) {
        val failure = ZcashException(message)
        failFirstOpen(failure)
        assertSame(failure, assertFailsWith<ZcashException> { opener().open(wallet()) })
        assertTrue(file.exists())
        verifyOpens(1)
    }

    private fun verifyOpens(count: Int) =
        coVerify(exactly = count) { ZcashWallet.open(any(), any(), any(), any()) }

    private fun storedDatabase() = databaseFiles.databaseFile(ACCOUNT_ID).apply {
        parentFile?.mkdirs()
        writeText("encrypted with another key")
    }

    /** A directory with a child refuses to be deleted, as a file held open does on Windows. */
    private fun heldDatabase() = File(databaseFiles.databaseFile(ACCOUNT_ID), "holder").apply {
        parentFile?.mkdirs()
        createNewFile()
    }

    private fun wallet(
        passphrase: String = "",
        words: List<String> = listOf("one", "two", "three"),
        origin: AccountOrigin = AccountOrigin.Restored,
    ) = mockk<Wallet>(relaxed = true) {
        every { account } returns Account(
            id = ACCOUNT_ID,
            name = "Zcash",
            type = AccountType.Mnemonic(words, passphrase, MnemonicScheme.Standard),
            origin = origin,
            level = 0,
        )
    }

    private fun accountInfo() = AccountInfo(
        id = DB_ACCOUNT_ID,
        name = "Zcash",
        birthHeight = BIRTHDAY,
        accountIndex = 0,
        diversifierIndex = 0,
        position = 0,
        height = BIRTHDAY,
        time = 0,
        balance = 0,
        hidden = false,
        enabled = true,
        internal = false,
        hardwareWallet = false,
    )
}
