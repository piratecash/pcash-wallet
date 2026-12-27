package cash.p.terminal.core.storage.migrations

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

fun addSwapFixedRateColumn(connection: SQLiteConnection) {
    if ("fixedRate" in connection.columnNames("SwapProviderTransaction")) return
    connection.execSQL("ALTER TABLE SwapProviderTransaction ADD COLUMN fixedRate INTEGER NOT NULL DEFAULT 0")
}

@Suppress("ClassName")
object Migration_130_131 : Migration(130, 131) {
    override fun migrate(connection: SQLiteConnection) = addSwapFixedRateColumn(connection)
}
