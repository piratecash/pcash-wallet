package cash.p.terminal.premium.data.database.migrations

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

/** One list for both platforms: Android runs it through SupportSQLite, a driver-based database through its connection. */
internal val PREMIUM_MIGRATION_9_10_STATEMENTS = listOf(
    "CREATE TABLE IF NOT EXISTS `premium_address_state` (`address` TEXT NOT NULL, " +
        "`historyBlock` INTEGER NOT NULL, `historyDay` INTEGER NOT NULL, `historyStatus` TEXT NOT NULL, " +
        "`pirateUnits` TEXT NOT NULL, `cosaUnits` TEXT NOT NULL, `lastScannedDay` INTEGER NOT NULL, " +
        "`status` TEXT NOT NULL, `activatedDay` INTEGER, `legacyLost` INTEGER NOT NULL, " +
        "`checkedAtEpochMillis` INTEGER NOT NULL, PRIMARY KEY(`address`))",
    "CREATE TABLE IF NOT EXISTS `premium_daily_price` (`coin` TEXT NOT NULL, `dayEpochSeconds` INTEGER NOT NULL, " +
        "`price` TEXT NOT NULL, PRIMARY KEY(`coin`, `dayEpochSeconds`))",
    "CREATE TABLE IF NOT EXISTS `premium_chain_meta` (`snapshotTimestamp` INTEGER NOT NULL, " +
        "`id` INTEGER NOT NULL, PRIMARY KEY(`id`))",
    "CREATE TABLE IF NOT EXISTS `premium_address_owner` (`accountId` TEXT NOT NULL, " +
        "`address` TEXT NOT NULL, PRIMARY KEY(`accountId`))",
)

/** Migrations of a premium database opened through an SQLite driver (desktop vault). */
val premiumDriverMigrations: List<Migration> = listOf(
    object : Migration(9, 10) {
        override fun migrate(connection: SQLiteConnection) {
            PREMIUM_MIGRATION_9_10_STATEMENTS.forEach { connection.execSQL(it) }
        }
    },
)
