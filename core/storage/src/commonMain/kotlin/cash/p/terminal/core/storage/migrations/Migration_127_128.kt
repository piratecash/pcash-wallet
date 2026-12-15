package cash.p.terminal.core.storage.migrations

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection

@Suppress("ClassName")
object Migration_127_128 : Migration(127, 128) {
    override fun migrate(connection: SQLiteConnection) = EmergencyTransferTables.create(connection)
}
