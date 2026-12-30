package cash.p.terminal.core.adapters.zcash.session

import cash.p.terminal.core.NetworkSettingsStorage
import cash.p.terminal.core.UnsupportedAccountException
import cash.p.terminal.core.adapters.zcash.ZcashKey
import cash.p.terminal.core.adapters.zcash.isZcashDatabaseFailure
import cash.p.terminal.core.adapters.zcash.isZcashDatabaseUnreadable
import cash.p.terminal.core.adapters.zcash.withSeed
import cash.p.terminal.core.adapters.zcash.zcashErrorName
import cash.p.terminal.core.adapters.zcash.zcashAppLogger
import cash.p.terminal.core.adapters.zcash.zcashKey
import cash.p.terminal.core.managers.RestoreSettingsManager
import cash.p.terminal.core.managers.ZcashBirthdayProvider
import cash.p.terminal.core.managers.ZcashPrivateLookupManager
import cash.p.terminal.core.managers.ZcashServerManager
import cash.p.terminal.core.managers.sanitizeNetworkUrl
import cash.p.terminal.core.tryOrNull
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.Wallet
import cash.p.zcash.AccountInfo
import cash.p.zcash.ServerConfig
import cash.p.zcash.ZcashException
import cash.p.zcash.ZcashNetwork
import cash.p.zcash.ZcashSdk
import cash.p.zcash.ZcashWallet
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.logger.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/** A drained session has no native call in flight; this only bounds a stuck one. */
private val RELEASE_TIMEOUT = 10.seconds

/** Windows may let go of a file a moment after the failed open that held it. */
private const val ERASE_ATTEMPTS = 10
private val ERASE_RETRY_DELAY = 100.milliseconds

class ZcashWalletOpenerImpl(
    private val databaseFiles: ZcashDatabaseFiles,
    private val localStorage: NetworkSettingsStorage,
    private val restoreSettingsManager: RestoreSettingsManager,
    private val birthdayProvider: ZcashBirthdayProvider,
    private val dbKeyProvider: ZcashDbKeyProvider,
    private val serverManager: ZcashServerManager,
    private val privateLookupManager: ZcashPrivateLookupManager,
    private val failureReporter: ZcashDatabaseFailureReporter,
    private val addressSearch: ZcashAddressSearch,
) : ZcashWalletOpener {

    private class Birth(val source: BirthSource, val height: Int)

    private enum class BirthSource { SETTING, CHECKPOINT, NONE }

    override suspend fun open(wallet: Wallet): OpenedZcashWallet {
        val started = TimeSource.Monotonic.markNow()
        val accountId = wallet.account.id
        val logger = zcashAppLogger(accountId)
        failureReporter.processStarted(logger)
        val dirState = dirState()
        databaseFiles.databaseDir(accountId).mkdirs()
        ZcashSdk.initialize(databaseFiles.dataDir.absolutePath, databaseFiles.legacyDir.absolutePath)

        val dbKey = dbKeyProvider.keyFor(accountId)
        val dbExists = databaseFiles.databaseFile(accountId).exists()
        if (dbKey.newlyGenerated && dbExists) {
            // Deletes the coverage record with the file it lives in: the freshly-opened wallet
            // reads back an absent record, so its first discovery walk is a deep one. The pristine
            // mark goes with the rows that made the account pristine.
            databaseFiles.delete(accountId)
        }

        val server = serverManager.serverConfig(localStorage.torEnabled)
        logger.info(
            "open: db=${if (dbExists) "exists" else "absent"} " +
                "key=${if (dbKey.newlyGenerated) "new" else "stored"} " +
                "deepSweep=${!databaseFiles.isPristine(accountId)} " +
                "legacyDir=${if (databaseFiles.legacyDir.exists()) "present" else "absent"} " +
                "server=${sanitizeNetworkUrl(server.url)} transport=${server.transport} " +
                "privateLookup=${privateLookupManager.config.mode} " +
                "accountType=${wallet.account.type::class.simpleName} dir=$dirState"
        )
        val (zcashWallet, existing, dbAccountId) = openAndRestore(wallet, server, dbKey, logger)
        logger.info(
            "open: done dbAccountId=$dbAccountId accounts=${existing.size} " +
                "elapsed=${started.elapsedNow().inWholeMilliseconds}ms"
        )
        // After the open, which may erase the mark. A vault locked meanwhile must not strand the opened wallet.
        val deepSweepRequired = tryOrNull { databaseFiles.isPristine(accountId) } != true
        val postQuantumKeyError = registerPostQuantumKey(zcashWallet, dbAccountId, wallet, logger)
        return OpenedZcashWallet(zcashWallet, dbAccountId, deepSweepRequired, server.url, postQuantumKeyError)
    }

    /** A database restored before the SDK knew the pool lacks the key; ZEC stays usable without it. */
    private suspend fun registerPostQuantumKey(
        zcashWallet: ZcashWallet,
        dbAccountId: Int,
        wallet: Wallet,
        logger: AppLogger,
    ): Throwable? {
        val phrase = wallet.zcashKey() as? ZcashKey.Phrase ?: return null
        return try {
            if (zcashWallet.addresses(dbAccountId).postQuantum == null) {
                phrase.withSeed { seed -> zcashWallet.registerPostQuantumKey(dbAccountId, seed) }
                logger.info("open: post-quantum key registered")
            }
            null
        } catch (e: CancellationException) {
            // Nothing owns the wallet yet, so a cancelled open must close it here.
            withContext(NonCancellable) { closeAfterFailedOpen(zcashWallet, e) }
            throw e
        } catch (e: Exception) {
            logger.warning("open: post-quantum key not registered error=${e.zcashErrorName}")
            e
        }
    }

    private fun dirState(): String = when {
        databaseFiles.dataDir.mkdirs() -> "created"
        databaseFiles.dataDir.exists() -> "exists"
        else -> "failed"
    }

    private suspend fun openAndRestore(
        wallet: Wallet,
        server: ServerConfig,
        dbKey: ZcashDbKey,
        logger: AppLogger,
    ): Triple<ZcashWallet, List<AccountInfo>, Int> {
        val accountId = wallet.account.id
        try {
            val zcashWallet = openDatabase(accountId, server, dbKey, logger)
            try {
                val existing = zcashWallet.accounts()
                val dbAccountId = existing.firstOrNull()?.id ?: restore(zcashWallet, wallet, logger)
                return Triple(zcashWallet, existing, dbAccountId)
            } catch (e: Exception) {
                // Left open, the wallet would keep its database from ever being released for erase.
                withContext(NonCancellable) { closeAfterFailedOpen(zcashWallet, e) }
                throw e
            }
        } catch (e: ZcashException) {
            if (e.isZcashDatabaseFailure()) failureReporter.databaseFailure(accountId, logger)
            throw e
        } finally {
            failureReporter.checkCantOpen(logger)
        }
    }

    /** An unreadable database is erased and opened afresh once, so the account is restored instead of failing forever. */
    private suspend fun openDatabase(
        accountId: String,
        server: ServerConfig,
        dbKey: ZcashDbKey,
        logger: AppLogger,
    ): ZcashWallet {
        val dbPath = databaseFiles.databaseFile(accountId).path
        val privateLookup = privateLookupManager.config
        try {
            return ZcashWallet.open(dbPath, ZcashNetwork.MAIN, server, dbKey.bytes, privateLookup)
        } catch (e: ZcashException) {
            if (!e.isZcashDatabaseUnreadable()) throw e
            val erased = withContext(NonCancellable) { eraseUnreadableDatabase(accountId) }
            logger.warning("open: database unreadable erased=$erased")
            if (!erased) throw e
        }
        return ZcashWallet.open(dbPath, ZcashNetwork.MAIN, server, dbKey.bytes, privateLookup)
    }

    /** False leaves the key in place, so the next open tries again. */
    private suspend fun eraseUnreadableDatabase(accountId: String): Boolean {
        // Before the files: stale progress would claim the rebuilt database was searched.
        tryOrNull { addressSearch.clear(accountId) } ?: return false
        if (tryOrNull { releaseDatabase(accountId) } != true) return false
        repeat(ERASE_ATTEMPTS) { attempt ->
            if (attempt > 0) delay(ERASE_RETRY_DELAY)
            if (databaseFiles.delete(accountId)) return true
        }
        return false
    }

    private suspend fun closeAfterFailedOpen(zcashWallet: ZcashWallet, openFailure: Exception) {
        try {
            zcashWallet.close()
        } catch (closeFailure: Exception) {
            openFailure.addSuppressed(closeFailure)
        }
    }

    override suspend fun releaseDatabase(accountId: String): Boolean =
        ZcashWallet.releaseDatabase(databaseFiles.databaseFile(accountId).path, RELEASE_TIMEOUT)

    private suspend fun restore(zcashWallet: ZcashWallet, wallet: Wallet, logger: AppLogger): Int {
        val account = wallet.account
        val key = wallet.zcashKey() ?: throw UnsupportedAccountException()
        val birth = birth(account)
        logger.info("restore: birthSource=${birth.source.name.lowercase()} birth=${birth.height}")

        return zcashWallet.restoreAccount(
            name = account.name,
            key = when (key) {
                is ZcashKey.Phrase -> key.words.joinToString(" ")
                is ZcashKey.Standalone -> key.key
            },
            birthHeight = birth.height,
            passphrase = (key as? ZcashKey.Phrase)?.passphrase,
        )
    }

    /** Zero lets the SDK clamp each pool to its own activation height. */
    private fun birth(account: Account): Birth {
        val stored = restoreSettingsManager.settings(account, BlockchainType.Zcash).birthdayHeight
        return when {
            stored != null && stored >= 0 -> Birth(BirthSource.SETTING, stored.toInt())
            account.origin == AccountOrigin.Created ->
                // Birthday persistence predates the P.CASH fork, so a missing value cannot
                // identify a migrated P.CASH wallet. Avoid a full scan for incomplete setup data.
                Birth(BirthSource.CHECKPOINT, birthdayProvider.heightForUnknownCreationDate.toInt())

            else -> Birth(BirthSource.NONE, 0)
        }
    }
}
