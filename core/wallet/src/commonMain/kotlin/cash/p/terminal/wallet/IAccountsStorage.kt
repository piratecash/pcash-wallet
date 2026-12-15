package cash.p.terminal.wallet


interface IAccountsStorage {
    val isAccountsEmpty: Boolean
    /** Every stored account that is not deleted, of every level, hidden ones included; nothing is decrypted. */
    val allStoredAccountIds: List<String>

    fun getActiveAccountId(level: Int): String?
    fun setActiveAccountId(level: Int, id: String?)
    fun allAccounts(accountsMinLevel: Int): List<Account>
    /** The records [allAccounts] reads, counted without decrypting them. */
    fun accountCount(accountsMinLevel: Int): Int
    /** The stored active account of [accountsMinLevel] if it is still visible there; decrypts only this one. */
    fun activeAccount(accountsMinLevel: Int): Account?
    fun loadAccount(id: String): Account?
    fun save(account: Account)
    fun update(account: Account)
    fun updateName(id: String, name: String)
    fun updateBackupFlags(id: String, isBackedUp: Boolean, isFileBackedUp: Boolean)
    fun delete(id: String)
    fun clear()
    fun getDeletedAccountIds(): List<String>
    fun clearDeleted(accountIds: List<String>)
}
