package cash.p.terminal.core.storage.migrations

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection

@Suppress("ClassName")
object Migration_128_129 : Migration(128, 129) {
    override fun migrate(connection: SQLiteConnection) {
        // Pre-release builds reached 128 with the emergency tables instead of this one.
        createExcludedFromTotalWalletTable(connection)
        EmergencyTransferTables.create(connection)
    }
}
