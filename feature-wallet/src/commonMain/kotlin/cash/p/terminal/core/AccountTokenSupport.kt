package cash.p.terminal.core

import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.isCompatibleWith
import cash.p.terminal.wallet.isHardwareWalletType
import cash.p.terminal.wallet.policy.HardwareWalletTokenPolicy
import cash.p.terminal.wallet.policy.PlatformChainSupport

/** Whether the coin manager lets this account add the token. */
class AccountTokenSupport(
    private val platformChainSupport: PlatformChainSupport,
    private val hardwareWalletTokenPolicy: HardwareWalletTokenPolicy,
) {
    fun supports(token: Token, accountType: AccountType): Boolean =
        supportsBase(token, accountType) &&
            (!accountType.isHardwareWalletType || hardwareWalletTokenPolicy.isSupported(token))

    fun supportsAccount(token: Token, account: Account): Boolean =
        platformChainSupport.isSupported(account) &&
            supportsBase(token, account.type) &&
            (!account.isHardwareWalletAccount || hardwareWalletTokenPolicy.isSupported(account, token))

    private fun supportsBase(token: Token, accountType: AccountType): Boolean =
        platformChainSupport.isSupported(token.blockchainType) &&
            token.blockchainType.supports(accountType) &&
            token.supports(accountType) &&
            accountType.isCompatibleWith(token.blockchainType, token.type)
}
