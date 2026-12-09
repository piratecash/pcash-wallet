package cash.p.terminal.domain.usecase

import cash.p.terminal.core.adapters.zcash.ZcashTransparentIndexStore
import cash.p.terminal.core.adapters.zcash.session.ZcashAddressSearch
import cash.p.terminal.core.adapters.zcash.session.ZcashDatabaseFiles
import cash.p.terminal.core.adapters.zcash.session.ZcashDbKeyProvider
import cash.p.terminal.core.adapters.zcash.session.ZcashSessionManager
import cash.p.terminal.core.adapters.zcash.zcashLogger
import cash.p.terminal.core.storage.ZcashSingleUseAddressStorage
import cash.p.terminal.core.tryOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class ZcashEraseResult { ALL, PARTIAL, NONE }

class ClearZCashWalletDataUseCase(
    private val sessionManager: ZcashSessionManager,
    private val databaseFiles: ZcashDatabaseFiles,
    private val dbKeyProvider: ZcashDbKeyProvider,
    private val zcashSingleUseAddressStorage: ZcashSingleUseAddressStorage,
    private val transparentIndexStore: ZcashTransparentIndexStore,
    private val addressSearch: ZcashAddressSearch,
) {

    private val mutex = Mutex()

    /**
     * Erases the account's wallet. Deletion is irreversible, so the caller must distinguish
     * [ZcashEraseResult.NONE] — the key is kept and nothing the account needs to resume is lost (a
     * rescan may already have dropped its pristine mark, its address-search progress, or, when only a
     * sidecar was held, the main file to resync from the birthday), so a rollback is safe — from
     * [ZcashEraseResult.PARTIAL]/[ZcashEraseResult.ALL], where the account has already lost data
     * and must be committed to a fresh restore rather than resumed as-is.
     *
     * [eraseIssuedAddresses] is for account deletion only: a rescan must keep the swap addresses
     * already handed out, or the next swap could hand one out again.
     */
    suspend operator fun invoke(accountId: String, eraseIssuedAddresses: Boolean): ZcashEraseResult {
        mutex.withLock {
            // Nothing may be deleted while a native call can still be reading the files. A refused
            // close returns the session to service, so the account stays exactly as it was.
            if (!sessionManager.closeForErase(accountId)) return ZcashEraseResult.NONE
            // Before anything is deleted: stale progress would claim a rebuilt database was searched.
            // A deleted account is never rebuilt, and its cleanup does not retry, so it goes on.
            val search = tryOrNull { addressSearch.clear(accountId) } != null
            if (!search && !eraseIssuedAddresses) return ZcashEraseResult.NONE

            // Discharges the deep-sweep obligation too: the coverage record lives in this file,
            // so deleting it is what makes the next restore sweep deep again, with nothing to
            // remember to clear.
            val database = databaseFiles.delete(accountId)
            // A rescan keeps the key of a database it could not delete: a new key would never open it.
            // delete stops at the first file it cannot remove — the main one while the files are held.
            if (!database && !eraseIssuedAddresses) {
                zcashLogger.w { "Wallet erase NONE: database files are still held" }
                return ZcashEraseResult.NONE
            }
            val dbKey = tryOrNull { dbKeyProvider.drop(accountId) } == true
            val addresses = !eraseIssuedAddresses || tryOrNull {
                zcashSingleUseAddressStorage.deleteAccountAddresses(accountId)
                transparentIndexStore.clear(accountId)
            } != null

            // Never NONE past this point: files or the key are gone, so this is no longer the account
            // a caller may resume as-is.
            val result = if (listOf(database, dbKey, addresses, search).all { it }) ZcashEraseResult.ALL
            else ZcashEraseResult.PARTIAL
            return result.also {
                if (it != ZcashEraseResult.ALL) {
                    zcashLogger.w {
                        "Wallet erase $it database=$database key=$dbKey addresses=$addresses search=$search"
                    }
                }
            }
        }
    }
}
