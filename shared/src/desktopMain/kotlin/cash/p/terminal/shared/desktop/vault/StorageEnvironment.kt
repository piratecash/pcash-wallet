package cash.p.terminal.shared.desktop.vault

import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.room.useReaderConnection
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.SQLiteStatement
import cash.p.terminal.core.tryOrNull
import cash.p.terminal.shared.desktop.journal.JournalMailbox
import cash.p.terminal.vault.EnvelopePayload
import cash.p.terminal.vault.JournalInboxCrypto
import cash.p.terminal.vault.PasswordVault
import io.horizontalsystems.sqlcipher.SqlCipherDriver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import java.io.File
import java.security.SecureRandom
import kotlin.concurrent.Volatile

/** Serializes everything that changes the safes or `vault.pcv`. */
internal interface VaultLock {
    fun <T> exclusive(block: () -> T): T
}

internal class StorageEnvironment(
    val files: DesktopVaultFiles,
    val passwordVault: PasswordVault,
    val driverFactory: SqlCipherDriverFactory,
    val checkpoints: StorageCheckpoints,
    val lock: VaultLock,
    noise: VaultNoise,
) {
    val slots = VaultSlots(files, noise.random)
    val mailbox = JournalMailbox(files.inboxFile)
    private val random = SecureRandom()

    /** A vault from before the journal gets its files on every open, whichever safes this password reaches. */
    fun ensureJournalFiles() {
        slots.ensureJournals()
        runBlocking { mailbox.ensure() }
        passwordVault.ensureEraseTags()
    }

    /** Collapse and level removal reset all of a slot here: its files, its action tags and its inbox key. */
    fun eraseSlot(slot: Int) {
        slots.erase(slot)
        passwordVault.clearEraseTags(slot)
        runBlocking { mailbox.setPublicKey(slot, JournalInboxCrypto.decoyPublicKey()) }
    }

    fun randomKey(): ByteArray = ByteArray(EnvelopePayload.KEY_SIZE).also(random::nextBytes)

    fun randomElement(pool: Set<Int>): Int = pool.elementAt(random.nextInt(pool.size))

    fun shuffled(pool: Set<Int>): List<Int> = pool.shuffled(random)

    /** The driver keeps its own copy of [key]. */
    inline fun <reified T : RoomDatabase> openDatabase(
        file: File,
        key: ByteArray,
        noinline factory: () -> T,
        migrations: List<Migration> = emptyList(),
    ): EncryptedDatabase<T> {
        val driver = ClosingAwareDriver(driverFactory.create(key))
        val room = try {
            Room.databaseBuilder<T>(name = file.absolutePath, factory = factory)
                .setDriver(driver)
                .apply { migrations.forEach { addMigrations(it) } }
                // A blocking DAO nested in a transaction must reach Room's `useConnection` undispatched.
                .setQueryCoroutineContext(Dispatchers.Unconfined)
                .build()
        } catch (e: Throwable) {
            driver.close()
            throw e
        }
        return EncryptedDatabase(room, driver)
    }
}

internal class EncryptedDatabase<T : RoomDatabase>(
    val room: T,
    private val driver: ClosingAwareDriver,
) : AutoCloseable {

    /** Room opens lazily; this reveals a key that does not fit and creates a missing file right away. */
    fun openNow() {
        runBlocking { room.useReaderConnection { it.usePrepared("SELECT 1") { statement -> statement.step() } } }
    }

    override fun close() {
        driver.startClosing()
        tryOrNull { room.close() }
        tryOrNull { driver.close() }
    }
}

/** Room closes connections and statements still in use (b/319657104): once we close, "closed" means cancelled. */
internal class ClosingAwareDriver(private val delegate: SqlCipherDriver) : SQLiteDriver by delegate, AutoCloseable {
    @Volatile
    private var closing = false

    fun startClosing() {
        closing = true
    }

    override fun open(fileName: String): SQLiteConnection = Connection(delegate.open(fileName))

    override fun close() = delegate.close()

    private inline fun <T> cancelledIfClosing(block: () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: IllegalStateException) {
        if (closing) throw CancellationException("Database is closing", e)
        throw e
    }

    private inner class Connection(private val connection: SQLiteConnection) : SQLiteConnection {
        override fun inTransaction() = cancelledIfClosing { connection.inTransaction() }
        override fun prepare(sql: String): SQLiteStatement = Statement(cancelledIfClosing { connection.prepare(sql) })
        override fun close() = connection.close()
    }

    // Not `by statement`: the interface's default getters (getInt, getBoolean...) must go through the wrapped ones.
    private inner class Statement(private val statement: SQLiteStatement) : SQLiteStatement {
        override fun bindBlob(index: Int, value: ByteArray) = cancelledIfClosing { statement.bindBlob(index, value) }
        override fun bindDouble(index: Int, value: Double) = cancelledIfClosing { statement.bindDouble(index, value) }
        override fun bindLong(index: Int, value: Long) = cancelledIfClosing { statement.bindLong(index, value) }
        override fun bindText(index: Int, value: String) = cancelledIfClosing { statement.bindText(index, value) }
        override fun bindNull(index: Int) = cancelledIfClosing { statement.bindNull(index) }
        override fun getBlob(index: Int) = cancelledIfClosing { statement.getBlob(index) }
        override fun getDouble(index: Int) = cancelledIfClosing { statement.getDouble(index) }
        override fun getLong(index: Int) = cancelledIfClosing { statement.getLong(index) }
        override fun getText(index: Int) = cancelledIfClosing { statement.getText(index) }
        override fun isNull(index: Int) = cancelledIfClosing { statement.isNull(index) }
        override fun getColumnCount() = cancelledIfClosing { statement.getColumnCount() }
        override fun getColumnName(index: Int) = cancelledIfClosing { statement.getColumnName(index) }
        override fun getColumnType(index: Int) = cancelledIfClosing { statement.getColumnType(index) }
        override fun step() = cancelledIfClosing { statement.step() }
        override fun reset() = cancelledIfClosing { statement.reset() }
        override fun clearBindings() = cancelledIfClosing { statement.clearBindings() }
        override fun close() = statement.close()
    }
}
