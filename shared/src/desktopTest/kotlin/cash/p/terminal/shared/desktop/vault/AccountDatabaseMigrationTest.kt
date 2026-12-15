package cash.p.terminal.shared.desktop.vault

import androidx.sqlite.execSQL
import cash.p.terminal.entities.EmergencyTransfer
import cash.p.terminal.entities.EmergencyTransferAsset
import cash.p.terminal.entities.EmergencyTransferAttempt
import cash.p.terminal.entities.EmergencyTransferWithDetails
import io.horizontalsystems.sqlcipher.SqlCipherDriver
import java.io.File
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals

class AccountDatabaseMigrationTest {

    @Test
    fun relogin_version1AccountStore_migratesTo2AndKeepsRows() = levelsScenario { fixture ->
        fixture.create()
        fixture.addAccount(ACCOUNT)
        fixture.writeSwap(ACCOUNT)
        val (file, key) = storeFileAndKey(fixture)
        fixture.restart()
        // The v2 file minus the new tables is the v1 file: the older tables did not change.
        downgradeToVersion1(file, key)

        fixture.reloginOk()

        val store = fixture.store(ACCOUNT)
        assertEquals(1, store.pendingMultiSwapDao().getAllOnceByAccountId(ACCOUNT).size)
        val transfer = EmergencyTransfer("t1", ACCOUNT, "source", 1L, "Normal", false, null)
        val asset = EmergencyTransferAsset("t1", TOKEN, "to", "from", null, "dest-token", plannedAt = 3L)
        val attempt = EmergencyTransferAttempt(
            "t1-1", "t1", TOKEN, 1, listOf("hash"), BigDecimal.ONE, null, null, null, "Sent", null, 2L,
        )
        store.emergencyTransferDao().insert(transfer, listOf(asset))
        store.emergencyTransferDao().insertAttempt(attempt)
        assertEquals(
            listOf(EmergencyTransferWithDetails(transfer, listOf(asset), listOf(attempt))),
            store.emergencyTransferDao().getBySourceAccountId("source"),
        )
    }

    private fun storeFileAndKey(fixture: VaultLevelsFixture): Pair<File, ByteArray> {
        val pointer = fixture.session.chain.safes.flatMap { it.dao.pointers() }.first { it.accountId == ACCOUNT }
        return fixture.files.accountStoreFile(pointer.storageId) to pointer.storeKey
    }

    private fun downgradeToVersion1(file: File, key: ByteArray) {
        SqlCipherDriver(key).use { driver ->
            driver.open(file.absolutePath).use { connection ->
                NEW_TABLES.forEach { connection.execSQL("DROP TABLE $it") }
                connection.execSQL("PRAGMA user_version = 1")
            }
        }
    }

    private companion object {
        const val ACCOUNT = "account"
        const val TOKEN = "bitcoin|native"
        val NEW_TABLES = listOf("EmergencyTransfer", "EmergencyTransferAsset", "EmergencyTransferAttempt")
    }
}
