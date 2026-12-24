package cash.p.terminal.core.storage.migrations

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

fun createWalletConnectSentTransactionTable(connection: SQLiteConnection) {
    connection.execSQL(
        "CREATE TABLE IF NOT EXISTS `WalletConnectSentTransaction` (" +
            "`topic` TEXT NOT NULL, " +
            "`requestId` INTEGER NOT NULL, " +
            "`accountId` TEXT NOT NULL, " +
            "`chainId` TEXT NOT NULL, " +
            "`to` TEXT NOT NULL, " +
            "`value` TEXT NOT NULL, " +
            "`data` TEXT NOT NULL, " +
            "`nonce` INTEGER NOT NULL, " +
            "`gasLimit` INTEGER NOT NULL, " +
            "`legacyGasPrice` INTEGER, " +
            "`maxFeePerGas` INTEGER, " +
            "`maxPriorityFeePerGas` INTEGER, " +
            "`txHash` TEXT NOT NULL, " +
            "`broadcastAccepted` INTEGER NOT NULL, " +
            "PRIMARY KEY(`topic`, `requestId`))"
    )
}

@Suppress("ClassName")
object Migration_129_130 : Migration(129, 130) {
    override fun migrate(connection: SQLiteConnection) {
        createWalletConnectSentTransactionTable(connection)
    }
}
