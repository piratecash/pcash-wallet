package cash.p.terminal.core.storage

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import cash.p.terminal.entities.EnabledWalletCache
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.math.BigDecimal

@Suppress("ClassName")
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class Migration_131_132Test {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val cachedBalance =
        EnabledWalletCache("bitcoin|native", "account", BigDecimal.TEN, BigDecimal.ONE, BigDecimal.ZERO)

    @After
    fun tearDown() {
        context.deleteDatabase(APP_DATABASE_NAME)
    }

    @Test
    fun migrate131To132_cachedBalance_isKeptAndIndexedByAccount() {
        seedVersion131()

        val database = buildAppDatabase(context)
        try {
            assertEquals(listOf(cachedBalance), database.enabledWalletsCacheDao().getAll())
            database.openHelper.readableDatabase
                .query("PRAGMA index_info(index_EnabledWalletCache_accountId)")
                .use { cursor ->
                    cursor.moveToFirst()
                    assertEquals("accountId", cursor.getString(cursor.getColumnIndexOrThrow("name")))
                }
        } finally {
            database.close()
        }
    }

    private fun seedVersion131() {
        buildAppDatabase(context).run {
            openHelper.writableDatabase.execSQL(
                "INSERT INTO AccountRecord (id, name, type, origin, isBackedUp, isFileBackedUp, level, deleted) " +
                    "VALUES ('${cachedBalance.accountId}', 'Seeded', 'mnemonic', 'Created', 1, 0, 0, 0)"
            )
            enabledWalletsCacheDao().insertAll(listOf(cachedBalance))
            openHelper.writableDatabase.run {
                execSQL("DROP INDEX index_EnabledWalletCache_accountId")
                version = 131
            }
            close()
        }
    }
}
