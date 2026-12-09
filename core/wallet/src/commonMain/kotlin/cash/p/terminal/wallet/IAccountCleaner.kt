package cash.p.terminal.wallet

interface IAccountCleaner {
    suspend fun clearAccounts(accountIds: List<String>)
    /** False when nothing was erased and the old wallet data stays in use. */
    suspend fun clearWalletForAccount(accountId: String, token: Token): Boolean
    suspend fun clearWalletForCurrentAccount(token: Token)
}
