package cash.p.terminal.core.storage

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import cash.p.terminal.entities.ExcludedFromTotalWallet
import cash.p.terminal.wallet.entities.EnabledWallet
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class Migration127To128Test {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @After
    fun tearDown() {
        context.deleteDatabase(APP_DATABASE_NAME)
    }

    @Test
    fun migrate127To128_tableAbsent_createsTableAndKeepsEnabledWallet() = runBlocking {
        seedVersion127(dropExcludedTable = true)

        assertMigratedWithEnabledWalletKept()
    }

    @Test
    fun migrate127To128_tableAlreadyExists_succeedsAndKeepsEnabledWallet() = runBlocking {
        seedVersion127(dropExcludedTable = false)

        assertMigratedWithEnabledWalletKept()
    }

    @Test
    fun migrate127To128_declaresCascadingForeignKeyToAccountRecord() = runBlocking {
        val database = migratedDatabase()
        try {
            database.openHelper.readableDatabase
                .query("PRAGMA foreign_key_list(ExcludedFromTotalWallet)")
                .use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(1, cursor.count)
                assertEquals("AccountRecord", cursor.getString(cursor.getColumnIndexOrThrow("table")))
                assertEquals("accountId", cursor.getString(cursor.getColumnIndexOrThrow("from")))
                assertEquals("id", cursor.getString(cursor.getColumnIndexOrThrow("to")))
                assertEquals("CASCADE", cursor.getString(cursor.getColumnIndexOrThrow("on_delete")))
                assertEquals("CASCADE", cursor.getString(cursor.getColumnIndexOrThrow("on_update")))
            }
        } finally {
            database.close()
        }
    }

    @Test
    fun deleteAccountRecord_cascadesAndRemovesExcludedRowsAndNotifiesObserver() = runBlocking {
        val database = migratedDatabase()
        try {
            val excludedDao = database.excludedFromTotalWalletDao()
            excludedDao.insert(ExcludedFromTotalWallet(ACCOUNT_ID, TOKEN_A))
            excludedDao.insert(ExcludedFromTotalWallet(OTHER_ACCOUNT_ID, TOKEN_A))

            withExclusionObserver(excludedDao, ACCOUNT_ID) { emissions ->
                assertEquals(setOf(TOKEN_A), withTimeout(FLOW_TIMEOUT_MS) { emissions.receive() })

                database.accountsDao().delete(ACCOUNT_ID)
                database.accountsDao().clearDeleted(listOf(ACCOUNT_ID))
                assertEquals(emptySet<String>(), withTimeout(FLOW_TIMEOUT_MS) { emissions.receive() })
            }

            assertEquals(listOf(TOKEN_A), excludedDao.observeTokenQueryIds(OTHER_ACCOUNT_ID).first())
        } finally {
            database.close()
        }
    }

    @Test
    fun insert_duplicatePrimaryKey_isIgnoredAndObserveReturnsDistinctIds() = runBlocking {
        val database = migratedDatabase()
        try {
            val dao = database.excludedFromTotalWalletDao()
            dao.insert(ExcludedFromTotalWallet(ACCOUNT_ID, TOKEN_A))
            dao.insert(ExcludedFromTotalWallet(ACCOUNT_ID, TOKEN_A))
            dao.insert(ExcludedFromTotalWallet(ACCOUNT_ID, TOKEN_B))
            dao.insert(ExcludedFromTotalWallet(OTHER_ACCOUNT_ID, TOKEN_A))

            assertEquals(setOf(TOKEN_A, TOKEN_B), dao.observeTokenQueryIds(ACCOUNT_ID).first().toSet())
            assertEquals(listOf(TOKEN_A), dao.observeTokenQueryIds(OTHER_ACCOUNT_ID).first())
        } finally {
            database.close()
        }
    }

    @Test
    fun deleteExcludedByTokenQueryId_removesOnlyMatchingAccountAndToken() = runBlocking {
        val database = migratedDatabase()
        try {
            val excludedDao = database.excludedFromTotalWalletDao()
            excludedDao.insert(ExcludedFromTotalWallet(ACCOUNT_ID, TOKEN_A))
            excludedDao.insert(ExcludedFromTotalWallet(ACCOUNT_ID, TOKEN_B))
            excludedDao.insert(ExcludedFromTotalWallet(OTHER_ACCOUNT_ID, TOKEN_A))

            database.walletsDao().deleteExcludedByTokenQueryId(ACCOUNT_ID, TOKEN_A)

            assertEquals(listOf(TOKEN_B), excludedDao.observeTokenQueryIds(ACCOUNT_ID).first())
            assertEquals(listOf(TOKEN_A), excludedDao.observeTokenQueryIds(OTHER_ACCOUNT_ID).first())
        } finally {
            database.close()
        }
    }

    @Test
    fun deleteByAccountIds_removesOnlyThoseAccounts() = runBlocking {
        val database = migratedDatabase()
        try {
            val excludedDao = database.excludedFromTotalWalletDao()
            excludedDao.insert(ExcludedFromTotalWallet(ACCOUNT_ID, TOKEN_A))
            excludedDao.insert(ExcludedFromTotalWallet(OTHER_ACCOUNT_ID, TOKEN_A))

            excludedDao.deleteByAccountIds(listOf(ACCOUNT_ID))

            assertEquals(emptyList<String>(), excludedDao.observeTokenQueryIds(ACCOUNT_ID).first())
            assertEquals(listOf(TOKEN_A), excludedDao.observeTokenQueryIds(OTHER_ACCOUNT_ID).first())
        } finally {
            database.close()
        }
    }

    @Test
    fun enabledWalletsStorage_deleteByTokenQueryId_removesExclusionIncludingUnmatchedZcashIdAndNotifiesObserver() =
        runBlocking {
            val database = migratedDatabase()
            try {
                val storage = EnabledWalletsStorage(SingleDatabaseStorageRouter(StaticAppDatabaseProvider(database)))
                val excludedDao = database.excludedFromTotalWalletDao()
                storage.save(
                    listOf(
                        enabledWallet(ZCASH_BASE, ACCOUNT_ID),
                        enabledWallet(TOKEN_A, OTHER_ACCOUNT_ID),
                    )
                )
                excludedDao.insert(ExcludedFromTotalWallet(ACCOUNT_ID, TOKEN_A))
                excludedDao.insert(ExcludedFromTotalWallet(ACCOUNT_ID, ZCASH_SHIELDED))
                excludedDao.insert(ExcludedFromTotalWallet(OTHER_ACCOUNT_ID, TOKEN_A))

                withExclusionObserver(excludedDao, ACCOUNT_ID) { emissions ->
                    assertEquals(setOf(TOKEN_A, ZCASH_SHIELDED), withTimeout(FLOW_TIMEOUT_MS) { emissions.receive() })

                    storage.deleteByTokenQueryId(ACCOUNT_ID, TOKEN_A)
                    assertEquals(setOf(ZCASH_SHIELDED), withTimeout(FLOW_TIMEOUT_MS) { emissions.receive() })

                    // Zcash expanded tokenQueryId has no literal EnabledWallet row, yet its exclusion must still clear.
                    storage.deleteByTokenQueryId(ACCOUNT_ID, ZCASH_SHIELDED)
                    assertEquals(emptySet<String>(), withTimeout(FLOW_TIMEOUT_MS) { emissions.receive() })
                }

                assertEquals(listOf(ZCASH_BASE), storage.enabledWallets(ACCOUNT_ID).map { it.tokenQueryId })
                assertEquals(listOf(TOKEN_A), storage.enabledWallets(OTHER_ACCOUNT_ID).map { it.tokenQueryId })
                assertEquals(listOf(TOKEN_A), excludedDao.observeTokenQueryIds(OTHER_ACCOUNT_ID).first())
            } finally {
                database.close()
            }
        }

    @Test
    fun enabledWalletsStorage_deleteByWalletIds_removesMatchingExclusionAndNotifiesObserver() = runBlocking {
        val database = migratedDatabase()
        try {
            val storage = EnabledWalletsStorage(SingleDatabaseStorageRouter(StaticAppDatabaseProvider(database)))
            val excludedDao = database.excludedFromTotalWalletDao()
            val savedIds = storage.save(
                listOf(
                    enabledWallet(TOKEN_B, ACCOUNT_ID),
                    enabledWallet(TOKEN_B, OTHER_ACCOUNT_ID),
                )
            )
            val accountWalletBId = savedIds[0]
            excludedDao.insert(ExcludedFromTotalWallet(ACCOUNT_ID, TOKEN_A))
            excludedDao.insert(ExcludedFromTotalWallet(ACCOUNT_ID, TOKEN_B))
            excludedDao.insert(ExcludedFromTotalWallet(OTHER_ACCOUNT_ID, TOKEN_B))

            withExclusionObserver(excludedDao, ACCOUNT_ID) { emissions ->
                assertEquals(setOf(TOKEN_A, TOKEN_B), withTimeout(FLOW_TIMEOUT_MS) { emissions.receive() })

                storage.delete(ACCOUNT_ID, listOf(accountWalletBId))
                assertEquals(setOf(TOKEN_A), withTimeout(FLOW_TIMEOUT_MS) { emissions.receive() })
            }

            assertEquals(listOf(TOKEN_A), storage.enabledWallets(ACCOUNT_ID).map { it.tokenQueryId })
            assertEquals(listOf(TOKEN_B), storage.enabledWallets(OTHER_ACCOUNT_ID).map { it.tokenQueryId })
            assertEquals(listOf(TOKEN_B), excludedDao.observeTokenQueryIds(OTHER_ACCOUNT_ID).first())
        } finally {
            database.close()
        }
    }

    @Test
    fun enabledWalletsStorage_deleteAll_removesAllExclusionsAndNotifiesObserver() = runBlocking {
        val database = migratedDatabase()
        try {
            val storage = EnabledWalletsStorage(SingleDatabaseStorageRouter(StaticAppDatabaseProvider(database)))
            val excludedDao = database.excludedFromTotalWalletDao()
            storage.save(listOf(enabledWallet(TOKEN_A, OTHER_ACCOUNT_ID)))
            excludedDao.insert(ExcludedFromTotalWallet(ACCOUNT_ID, TOKEN_A))
            excludedDao.insert(ExcludedFromTotalWallet(OTHER_ACCOUNT_ID, TOKEN_A))

            withExclusionObserver(excludedDao, ACCOUNT_ID) { emissions ->
                assertEquals(setOf(TOKEN_A), withTimeout(FLOW_TIMEOUT_MS) { emissions.receive() })

                storage.deleteAll()
                assertEquals(emptySet<String>(), withTimeout(FLOW_TIMEOUT_MS) { emissions.receive() })
            }

            assertEquals(emptyList<EnabledWallet>(), storage.enabledWallets)
            assertEquals(emptyList<String>(), excludedDao.observeTokenQueryIds(OTHER_ACCOUNT_ID).first())
        } finally {
            database.close()
        }
    }

    private suspend fun withExclusionObserver(
        dao: ExcludedFromTotalWalletDao,
        accountId: String,
        block: suspend (Channel<Set<String>>) -> Unit,
    ) {
        val emissions = Channel<Set<String>>(Channel.UNLIMITED)
        coroutineScope {
            val collector = launch {
                dao.observeTokenQueryIds(accountId).collect { emissions.send(it.toSet()) }
            }
            try {
                block(emissions)
            } finally {
                collector.cancel()
            }
        }
    }

    private fun migratedDatabase(): AppDatabase {
        seedVersion127(dropExcludedTable = true)
        return buildAppDatabase(context)
    }

    private fun seedVersion127(dropExcludedTable: Boolean) {
        buildAppDatabase(context).run {
            openHelper.writableDatabase.run {
                execSQL(
                    "INSERT INTO AccountRecord (id, name, type, origin, isBackedUp, isFileBackedUp, level, deleted) " +
                        "VALUES ('$ACCOUNT_ID', 'Seeded', 'mnemonic', 'Created', 1, 0, 0, 0)"
                )
                execSQL(
                    "INSERT INTO AccountRecord (id, name, type, origin, isBackedUp, isFileBackedUp, level, deleted) " +
                        "VALUES ('$OTHER_ACCOUNT_ID', 'Other', 'mnemonic', 'Created', 1, 0, 0, 0)"
                )
            }
            walletsDao().insert(enabledWallet(TOKEN_A, ACCOUNT_ID))
            openHelper.writableDatabase.run {
                if (dropExcludedTable) execSQL("DROP TABLE ExcludedFromTotalWallet")
                execSQL("ALTER TABLE SwapProviderTransaction DROP COLUMN fixedRate")
                version = 127
            }
            close()
        }
    }

    /** Room validates the schema against the entity when the database opens. */
    private fun assertMigratedWithEnabledWalletKept() {
        val database = buildAppDatabase(context)
        try {
            assertEquals(130, database.openHelper.readableDatabase.version)
            database.openHelper.readableDatabase.query(
                "SELECT COUNT(*) FROM sqlite_master WHERE type='table' AND name='ExcludedFromTotalWallet'"
            ).use { cursor ->
                cursor.moveToFirst()
                assertEquals(1, cursor.getInt(0))
            }
            assertEquals(listOf(TOKEN_A), database.walletsDao().enabledCoins(ACCOUNT_ID).map { it.tokenQueryId })
        } finally {
            database.close()
        }
    }

    private fun enabledWallet(tokenQueryId: String, accountId: String) = EnabledWallet(
        tokenQueryId = tokenQueryId,
        accountId = accountId,
        walletOrder = 0,
        coinImage = null,
    )

    private companion object {
        const val ACCOUNT_ID = "account-1"
        const val OTHER_ACCOUNT_ID = "account-2"
        const val TOKEN_A = "bitcoin|native"
        const val TOKEN_B = "ethereum|native"
        const val ZCASH_BASE = "zcash|native"
        const val ZCASH_SHIELDED = "zcash|native_shielded"
        const val FLOW_TIMEOUT_MS = 5_000L
    }
}
