package cash.p.terminal.wallet

import io.reactivex.Flowable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** The ids of the accounts loaded for [level], read as one value so the two can never disagree. */
data class VisibleAccounts(val level: Int, val accountIds: Set<String>)

interface IAccountManager {
    val hasNonStandardAccount: Boolean
    val activeAccount: Account?
    val activeAccountStateFlow: Flow<ActiveAccountState>
    val isAccountsEmpty: Boolean
    val accounts: List<Account>
    val accountsFlow: Flow<List<Account>>
    val accountsDeletedFlowable: Flowable<Unit>
    val newAccountBackupRequiredFlow: StateFlow<Account?>

    /** Null before any level is loaded and after [unload]. */
    val visibleAccounts: VisibleAccounts?

    /** True once [accounts] holds the whole level; [activeAccountStateFlow] may announce the active one earlier. */
    val accountsLoadedFlow: StateFlow<Boolean>

    fun setActiveAccountId(activeAccountId: String?)
    fun updateSignedHashes(signedHashes: Int)
    fun account(id: String): Account?
    fun save(account: Account, updateActive: Boolean = true)
    fun import(accounts: List<Account>)
    fun update(account: Account)
    fun updateName(id: String, name: String)
    fun markAsBackedUp(id: String)
    fun markAsFileBackedUp(id: String)
    /** Returns once the deletion is durable and visible; device data is cleaned up in the background. */
    suspend fun delete(id: String)
    fun clear()
    fun getDeletedAccountIds(): List<String>
    fun clearDeleted(accountIds: List<String>)
    /** Blocking storage read: the stored accounts [accountsAtLevel] reads, decrypted or not. */
    fun accountCountAtLevel(level: Int): Int
    fun onHandledBackupRequiredNewAccount()

    /** Raises the standard backup sheet for [account], also for one that was saved earlier. */
    fun requestBackupPrompt(account: Account)
    fun setLevel(level: Int)

    /** Drops every account of the current storage from memory; the next [setLevel] reloads. */
    fun unload()
    fun accountsAtLevel(level: Int): List<Account>
}

/**
 * Returns the latest persisted snapshot of [account], falling back to the given instance when the
 * cache has no entry. Used after a hardware scan may have healed the account's model (e.g. a legacy
 * Trezor Safe 3 stored as "unknown") so callers apply the healed model within the same operation
 * instead of the stale pre-scan snapshot, which would gate out Tron/Solana.
 */
fun IAccountManager.latestAccountOr(account: Account): Account = account(account.id) ?: account
