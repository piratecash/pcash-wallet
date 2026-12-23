package cash.p.terminal.wallet.navigation

import cash.p.terminal.navigation.HSPage
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet

/** Pages of `:app` taking wallet types, opened by feature modules without depending on `:app`. */
interface WalletPages {
    /** Null where swap is not supported yet. */
    fun swap(tokenOut: Token): HSPage?
    fun backupLocal(account: Account): HSPage
    fun tokenBalance(wallet: Wallet): HSPage
    fun manageWallets(): HSPage
}
