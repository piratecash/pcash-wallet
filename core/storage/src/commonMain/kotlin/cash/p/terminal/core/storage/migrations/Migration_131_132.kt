package cash.p.terminal.core.storage.migrations

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

fun addEnabledWalletCacheAccountIndex(connection: SQLiteConnection) {
    connection.execSQL(
        "CREATE INDEX IF NOT EXISTS `index_EnabledWalletCache_accountId` ON `EnabledWalletCache` (`accountId`)"
    )
}

@Suppress("ClassName")
object Migration_131_132 : Migration(131, 132) {
    override fun migrate(connection: SQLiteConnection) = addEnabledWalletCacheAccountIndex(connection)
}
