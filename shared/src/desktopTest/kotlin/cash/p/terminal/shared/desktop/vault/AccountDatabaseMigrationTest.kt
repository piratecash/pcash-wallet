package cash.p.terminal.shared.desktop.vault

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import cash.p.terminal.entities.EmergencyTransfer
import cash.p.terminal.entities.EmergencyTransferAsset
import cash.p.terminal.entities.EmergencyTransferAttempt
import cash.p.terminal.entities.EmergencyTransferWithDetails
import cash.p.terminal.entities.EnabledWalletCache
import cash.p.terminal.entities.ExcludedFromTotalWallet
import cash.p.terminal.entities.SwapProviderTransaction
import cash.p.terminal.modules.walletconnect.storage.WalletConnectSentTransaction
import cash.p.terminal.network.swaprepository.SwapProvider
import cash.p.terminal.shared.desktop.vault.VaultLevelsFixture.Companion.MAIN_ACCOUNT
import cash.p.terminal.vault.EnvelopePayload
import cash.p.terminal.vault.Hkdf
import cash.p.terminal.vault.UnlockResult
import cash.p.terminal.wallet.entities.EnabledWallet
import io.horizontalsystems.sqlcipher.SqlCipherDriver
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.io.File
import java.math.BigDecimal
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AccountDatabaseMigrationTest {

    private val fixture = VaultLevelsFixture()

    @AfterTest
    fun tearDown() = runBlocking { fixture.tearDown() }

    @Test
    fun unlock_version1AccountDatabaseWithoutExcludedTable_migratesToLatestAndKeepsRows() = runBlocking {
        verifyMigrationFromVersion1(dropExcludedTable = true)
    }

    @Test
    fun unlock_version1AccountDatabaseWithExistingTable_migratesToLatestAndKeepsRows() = runBlocking {
        verifyMigrationFromVersion1(dropExcludedTable = false)
    }

    @Test
    fun relogin_version2AccountStore_migratesToLatestAndKeepsRows() = runBlocking {
        fixture.create()
        fixture.addAccount(ACCOUNT)
        fixture.writeSwap(ACCOUNT)
        val (file, key) = storeFileAndKey()
        fixture.restart()
        downgrade(file, key, version = 2, PRE_RELEASE_MISSING_TABLES + "WalletConnectSentTransaction")

        fixture.reloginOk()

        val store = fixture.store(ACCOUNT)
        assertEquals(1, store.pendingMultiSwapDao().getAllOnceByAccountId(ACCOUNT).size)
        val transfer = EmergencyTransfer("t1", ACCOUNT, "source", 1L, "Normal", false, null)
        val asset = EmergencyTransferAsset("t1", TOKEN_QUERY_ID, "to", "from", null, "dest-token", plannedAt = 3L)
        val attempt = EmergencyTransferAttempt(
            "t1-1", "t1", TOKEN_QUERY_ID, 1, listOf("hash"), BigDecimal.ONE, null, null, null, "Sent", null, 2L,
        )
        store.emergencyTransferDao().insert(transfer, listOf(asset))
        store.emergencyTransferDao().insertAttempt(attempt)
        assertEquals(
            listOf(EmergencyTransferWithDetails(transfer, listOf(asset), listOf(attempt))),
            store.emergencyTransferDao().getBySourceAccountId("source"),
        )
    }

    @Test
    fun relogin_version4AccountStore_migratesToLatestAndKeepsSwapAsFloating() = runBlocking {
        fixture.create()
        fixture.addAccount(ACCOUNT)
        fixture.store(ACCOUNT).swapProviderTransactionsDao().insert(SWAP.copy(fixedRate = true))
        val (file, key) = storeFileAndKey()
        fixture.restart()
        downgrade(file, key, version = 4, missingTables = emptyList())

        fixture.reloginOk()

        assertEquals(listOf(SWAP), fixture.store(ACCOUNT).swapProviderTransactionsDao().getAllRows())
    }

    /** Room checks the indexes against the entity when the store opens. */
    @Test
    fun relogin_version5AccountStore_addsCacheIndexAndKeepsCachedBalance() = runBlocking {
        fixture.create()
        fixture.addAccount(ACCOUNT)
        val cachedBalance = EnabledWalletCache(TOKEN_QUERY_ID, ACCOUNT, BigDecimal.TEN, BigDecimal.ONE, BigDecimal.ZERO)
        fixture.store(ACCOUNT).enabledWalletsCacheDao().insertAll(listOf(cachedBalance))
        val (file, key) = storeFileAndKey()
        fixture.restart()
        downgrade(file, key, version = 5, missingTables = emptyList())

        fixture.reloginOk()

        assertEquals(listOf(cachedBalance), fixture.store(ACCOUNT).enabledWalletsCacheDao().getAll())
    }

    @Test
    fun relogin_version3AccountStore_createsSentTransactionTable() = runBlocking {
        fixture.create()
        fixture.addAccount(ACCOUNT)
        fixture.writeSwap(ACCOUNT)
        val (file, key) = storeFileAndKey()
        fixture.restart()
        downgrade(file, key, version = 3, listOf("WalletConnectSentTransaction"))

        fixture.reloginOk()

        val store = fixture.store(ACCOUNT)
        assertEquals(1, store.pendingMultiSwapDao().getAllOnceByAccountId(ACCOUNT).size)
        val transaction = WalletConnectSentTransaction(
            "topic", 1L, ACCOUNT, "eip155:1", "0xto", "1", "0x", 7L, 21_000L, 5L, null, null, "0xhash", false,
        )
        store.wcSessionDao().insertSentTransaction(transaction)
        assertEquals(listOf(transaction), store.wcSessionDao().getSentTransactions(ACCOUNT))
    }

    private suspend fun verifyMigrationFromVersion1(dropExcludedTable: Boolean) {
        fixture.create()
        fixture.addAccount(MAIN_ACCOUNT)
        fixture.store(MAIN_ACCOUNT).walletsDao().insert(
            EnabledWallet(
                tokenQueryId = TOKEN_QUERY_ID,
                accountId = MAIN_ACCOUNT,
                walletOrder = 0,
                coinImage = null,
            )
        )
        val sharedFile = fixture.files.sharedDatabaseFile
        val rootSafe = fixture.session.chain.root
        val safeFile = fixture.files.safeFile(rootSafe.link.slot)
        val pointer = fixture.session.chain.safes
            .flatMap { it.dao.pointers() }
            .first { it.accountId == MAIN_ACCOUNT }
        val storeFile = fixture.files.accountStoreFile(pointer.storageId)
        val sharedKey = deriveSharedKey()
        val safeKey = rootSafe.link.key.copyOf()
        val storeKey = pointer.storeKey.copyOf()

        try {
            fixture.vault.close()
            assertEquals(1L, readUserVersion(sharedFile, sharedKey))
            assertEquals(1L, readUserVersion(safeFile, safeKey))
            downgradeStoreToVersion1(storeFile, storeKey, dropExcludedTable)

            fixture.reloginOk()
            assertMigratedStore()

            fixture.vault.close()
            assertEquals(1L, readUserVersion(sharedFile, sharedKey))
            assertEquals(1L, readUserVersion(safeFile, safeKey))
            assertEquals(6L, readUserVersion(storeFile, storeKey))
            assertCascadingForeignKey(storeFile, storeKey)
        } finally {
            sharedKey.fill(0)
            safeKey.fill(0)
            storeKey.fill(0)
        }
    }

    private fun deriveSharedKey(): ByteArray {
        val password = MAIN_PASSWORD.toCharArray()
        try {
            val result = fixture.passwordVault.unlock(password)
            check(result is UnlockResult.Success) { "Unexpected unlock result: $result" }
            return result.session.use { unlocked ->
                checkNotNull(unlocked.payload()).use { payload ->
                    Hkdf.expand(
                        payload.sharedKey,
                        "shared-db".toByteArray(Charsets.UTF_8),
                        EnvelopePayload.KEY_SIZE,
                    )
                }
            }
        } finally {
            password.fill('\u0000')
        }
    }

    private suspend fun assertMigratedStore() {
        assertEquals(mapOf(MAIN_ACCOUNT to 0), fixture.visibleAccounts())
        val migratedStore = fixture.store(MAIN_ACCOUNT)
        assertEquals(MAIN_ACCOUNT, migratedStore.accountsDao().loadAccount(MAIN_ACCOUNT)?.id)
        assertEquals(
            listOf(TOKEN_QUERY_ID),
            migratedStore.walletsDao().enabledCoins(MAIN_ACCOUNT).map { it.tokenQueryId },
        )

        val excludedDao = migratedStore.excludedFromTotalWalletDao()
        excludedDao.insert(ExcludedFromTotalWallet(MAIN_ACCOUNT, TOKEN_QUERY_ID))
        assertEquals(listOf(TOKEN_QUERY_ID), excludedDao.observeTokenQueryIds(MAIN_ACCOUNT).first())
        migratedStore.walletsDao().deleteByTokenQueryIdWithExclusion(MAIN_ACCOUNT, TOKEN_QUERY_ID)
        assertEquals(emptyList(), excludedDao.observeTokenQueryIds(MAIN_ACCOUNT).first())
    }

    private fun assertCascadingForeignKey(storeFile: File, storeKey: ByteArray) {
        withStoreDatabase(storeFile, storeKey) { connection ->
            connection.prepare("PRAGMA foreign_key_list(ExcludedFromTotalWallet)").use { statement ->
                assertTrue(statement.step())
                assertEquals("AccountRecord", statement.getText(2))
                assertEquals("accountId", statement.getText(3))
                assertEquals("id", statement.getText(4))
                assertEquals("CASCADE", statement.getText(5))
                assertEquals("CASCADE", statement.getText(6))
            }
        }
    }

    private fun downgradeStoreToVersion1(
        storeFile: File,
        storeKey: ByteArray,
        dropExcludedTable: Boolean,
    ) {
        withStoreDatabase(storeFile, storeKey) { connection ->
            if (dropExcludedTable) {
                connection.execSQL("DROP TABLE ExcludedFromTotalWallet")
            }
            connection.execSQL(DROP_FIXED_RATE)
            connection.execSQL(DROP_CACHE_INDEX)
            connection.execSQL("PRAGMA user_version = 1")
        }
    }

    private fun storeFileAndKey(): Pair<File, ByteArray> {
        val pointer = fixture.session.chain.safes.flatMap { it.dao.pointers() }.first { it.accountId == ACCOUNT }
        return fixture.files.accountStoreFile(pointer.storageId) to pointer.storeKey
    }

    private fun downgrade(file: File, key: ByteArray, version: Int, missingTables: List<String>) {
        withStoreDatabase(file, key) { connection ->
            missingTables.forEach { connection.execSQL("DROP TABLE $it") }
            if (version < 5) connection.execSQL(DROP_FIXED_RATE)
            connection.execSQL(DROP_CACHE_INDEX)
            connection.execSQL("PRAGMA user_version = $version")
        }
    }

    private fun readUserVersion(storeFile: File, storeKey: ByteArray): Long {
        var version = 0L
        withStoreDatabase(storeFile, storeKey) { connection ->
            connection.prepare("PRAGMA user_version").use { statement ->
                statement.step()
                version = statement.getLong(0)
            }
        }
        return version
    }

    private fun withStoreDatabase(
        storeFile: File,
        storeKey: ByteArray,
        block: (SQLiteConnection) -> Unit,
    ) {
        SqlCipherDriver(storeKey).use { driver ->
            driver.open(storeFile.absolutePath).use(block)
        }
    }

    private companion object {
        const val TOKEN_QUERY_ID = "bitcoin|native"
        const val ACCOUNT = "account"
        const val DROP_FIXED_RATE = "ALTER TABLE SwapProviderTransaction DROP COLUMN fixedRate"
        const val DROP_CACHE_INDEX = "DROP INDEX index_EnabledWalletCache_accountId"
        // A pre-release build reached 2 without ExcludedFromTotalWallet.
        val PRE_RELEASE_MISSING_TABLES = listOf(
            "EmergencyTransfer", "EmergencyTransferAsset", "EmergencyTransferAttempt", "ExcludedFromTotalWallet",
        )
        val SWAP = SwapProviderTransaction(
            date = 1L,
            outgoingRecordUid = "outgoing",
            transactionId = "order-1",
            status = "finished",
            provider = SwapProvider.CHANGENOW,
            coinUidIn = "bitcoin",
            blockchainTypeIn = "bitcoin",
            amountIn = BigDecimal.ONE,
            addressIn = "in",
            coinUidOut = "tron",
            blockchainTypeOut = "tron",
            amountOut = BigDecimal.TEN,
            addressOut = "out",
            accountId = ACCOUNT,
        )
    }
}
