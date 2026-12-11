package cash.p.terminal.shared.desktop.vault

import androidx.room.RoomDatabase
import androidx.room.useReaderConnection
import androidx.room.useWriterConnection
import androidx.room.execSQL
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class PremiumDatabaseMigrationTest {

    private val fixture = DesktopVaultFixture()
    private var vault = fixture.vault()

    @AfterTest
    fun tearDown() {
        runBlocking { vault.close() }
        fixture.tearDown()
    }

    @Test
    fun unlock_version9PremiumDatabase_migratesTo10AndKeepsRows() = runTest {
        vault.create(password())
        session().premium(0).useWriterConnection { connection ->
            connection.execSQL("INSERT INTO demo_premium_users VALUES ('0xabc', 1, 0)")
            // The v10 file minus the new tables is the v9 file: the older tables did not change.
            NEW_TABLES.forEach { connection.execSQL("DROP TABLE $it") }
            connection.execSQL("PRAGMA user_version = 9")
        }
        vault.close()
        vault = fixture.vault()

        assertEquals(UnlockOutcome.Success, vault.unlock(password()))

        val premium = session().premium(0)
        assertEquals(10L, premium.longQuery("PRAGMA user_version"))
        assertEquals(0L, premium.longQuery("SELECT daysLeft FROM demo_premium_users WHERE address = '0xabc'"))
        NEW_TABLES.forEach { assertEquals(0L, premium.longQuery("SELECT COUNT(*) FROM $it")) }
    }

    private fun session(): DesktopStorageSession = assertIs<DesktopVaultState.Unlocked>(vault.state.value).session

    private suspend fun RoomDatabase.longQuery(sql: String): Long =
        useReaderConnection { connection -> connection.usePrepared(sql) { it.step(); it.getLong(0) } }

    private companion object {
        val NEW_TABLES = listOf(
            "premium_address_state",
            "premium_daily_price",
            "premium_chain_meta",
            "premium_address_owner",
        )
    }
}
