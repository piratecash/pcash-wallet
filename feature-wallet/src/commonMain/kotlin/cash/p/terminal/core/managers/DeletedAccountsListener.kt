package cash.p.terminal.core.managers

/** Erases what a feature keeps for a deleted account outside the wallet database. */
interface DeletedAccountsListener {
    /** Local and idempotent: called again until it succeeds. */
    fun onAccountDeleted(accountId: String)
}
