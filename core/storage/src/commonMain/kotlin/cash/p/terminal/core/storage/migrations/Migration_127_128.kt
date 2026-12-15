package cash.p.terminal.core.storage.migrations

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

fun createExcludedFromTotalWalletTable(connection: SQLiteConnection) {
    connection.execSQL(
        "CREATE TABLE IF NOT EXISTS `ExcludedFromTotalWallet` (" +
            "`accountId` TEXT NOT NULL, " +
            "`tokenQueryId` TEXT NOT NULL, " +
            "PRIMARY KEY(`accountId`, `tokenQueryId`), " +
            "FOREIGN KEY(`accountId`) REFERENCES `AccountRecord`(`id`) " +
            "ON UPDATE CASCADE ON DELETE CASCADE DEFERRABLE INITIALLY DEFERRED)"
    )
}

object Migration_127_128 : Migration(127, 128) {
    override fun migrate(connection: SQLiteConnection) {
        createExcludedFromTotalWalletTable(connection)
    }
}
