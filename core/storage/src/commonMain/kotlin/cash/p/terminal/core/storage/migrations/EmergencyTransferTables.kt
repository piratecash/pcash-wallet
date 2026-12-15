package cash.p.terminal.core.storage.migrations

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

/** The app database and the desktop account store gain the same tables; the SQL is what Room generates. */
object EmergencyTransferTables {
    fun create(connection: SQLiteConnection) = STATEMENTS.forEach { connection.execSQL(it) }

    private val STATEMENTS = listOf(
        "CREATE TABLE IF NOT EXISTS `EmergencyTransfer` (" +
            "`id` TEXT NOT NULL, `accountId` TEXT NOT NULL, `sourceAccountId` TEXT NOT NULL, " +
            "`createdAt` INTEGER NOT NULL, `feeLevel` TEXT NOT NULL, `engineFinished` INTEGER NOT NULL, " +
            "`dismissedAt` INTEGER, PRIMARY KEY(`id`))",
        "CREATE INDEX IF NOT EXISTS `index_EmergencyTransfer_accountId` ON `EmergencyTransfer` (`accountId`)",
        "CREATE INDEX IF NOT EXISTS `index_EmergencyTransfer_sourceAccountId` " +
            "ON `EmergencyTransfer` (`sourceAccountId`)",
        "CREATE TABLE IF NOT EXISTS `EmergencyTransferAsset` (" +
            "`transferId` TEXT NOT NULL, `tokenQueryId` TEXT NOT NULL, `destinationAddress` TEXT, " +
            "`sourceAddress` TEXT, `skipReason` TEXT, `destinationTokenQueryId` TEXT, `plannedAt` INTEGER, " +
            "PRIMARY KEY(`transferId`, `tokenQueryId`))",
        "CREATE TABLE IF NOT EXISTS `EmergencyTransferAttempt` (" +
            "`id` TEXT NOT NULL, `transferId` TEXT NOT NULL, `tokenQueryId` TEXT NOT NULL, " +
            "`attempt` INTEGER NOT NULL, `txHashes` TEXT NOT NULL, `amount` TEXT, `fee` TEXT, " +
            "`feeTokenQueryId` TEXT, `feeFiat` TEXT, `state` TEXT NOT NULL, `reason` TEXT, " +
            "`startedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_EmergencyTransferAttempt_transferId_tokenQueryId_attempt` " +
            "ON `EmergencyTransferAttempt` (`transferId`, `tokenQueryId`, `attempt`)",
    )
}
