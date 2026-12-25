package cash.p.terminal.modules.coin

import androidx.compose.runtime.Composable
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.Token

interface TokenWalletActions {
    fun supports(token: Token, accountType: AccountType): Boolean

    /** The token of [tokens] (one network of a coin) the active account adds by default; null when it supports none. */
    fun addable(tokens: List<Token>): Token?

    /** False for an account with a fixed set of wallets (Monero-only): nothing is added to it or hidden from it. */
    fun canChangeWallets(): Boolean

    /** A hardware wallet has no key for [token] yet: only the coin manager can scan it. */
    fun needsScan(token: Token): Boolean
    fun enable(token: Token)
    fun disable(token: Token)

    @Composable
    fun Dialogs(navigation: HSNavigation)
}
