package cash.p.terminal.premium.data.database

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import cash.p.terminal.premium.data.model.DemoPremiumUser
import cash.p.terminal.premium.data.model.PremiumDailyPrice
import cash.p.terminal.premium.domain.rule.PremiumCoin
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.math.BigDecimal
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class PremiumDatabaseMigrationTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun createPremiumDatabase_version9File_migratesTo10AndKeepsRows() = runBlocking {
        createPremiumDatabase(context).apply {
            demoPremiumUserDao().insert(DemoPremiumUser("0xabc", lastCheckDate = 1, daysLeft = 0))
            close()
        }
        downgradeToVersion9(context.getDatabasePath("premium_database").path)

        val migrated = createPremiumDatabase(context)
        val price = PremiumDailyPrice(PremiumCoin.PIRATE, dayEpochSeconds = 86_400, price = BigDecimal("0.02"))
        migrated.premiumDailyPriceDao().insertIfAbsent(price)

        assertEquals(0, migrated.demoPremiumUserDao().getByAddress("0xabc")?.daysLeft)
        assertEquals(price, migrated.premiumDailyPriceDao().get(PremiumCoin.PIRATE, 86_400))
        migrated.close()
    }

    // The v10 file minus the new tables is the v9 file: the older tables did not change.
    private fun downgradeToVersion9(path: String) {
        SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            listOf("premium_address_state", "premium_daily_price", "premium_chain_meta", "premium_address_owner")
                .forEach { db.execSQL("DROP TABLE $it") }
            db.version = 9
        }
    }
}
