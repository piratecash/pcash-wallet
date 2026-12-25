package cash.p.terminal.core.storage.migrations

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

fun addSwapFixedRateColumn(connection: SQLiteConnection) {
    if ("fixedRate" in connection.columnNames("SwapProviderTransaction")) return
    connection.execSQL("ALTER TABLE SwapProviderTransaction ADD COLUMN fixedRate INTEGER NOT NULL DEFAULT 0")
}

@Suppress("ClassName")
object Migration_129_130 : Migration(129, 130) {
    override fun migrate(connection: SQLiteConnection) = addSwapFixedRateColumn(connection)
}
