package cash.p.terminal.core.storage.desktop

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import cash.p.terminal.core.storage.migrations.createExcludedFromTotalWalletTable

object Migration_1_2 : Migration(1, 2) {
    override fun migrate(connection: SQLiteConnection) {
        createExcludedFromTotalWalletTable(connection)
    }
}
