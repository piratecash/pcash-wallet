package cash.p.terminal.core.policy

import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.policy.HardwareWalletTokenPolicy
import io.horizontalsystems.core.entities.BlockchainType
import kotlin.reflect.KClass

/** [policies] holds the hardware types this platform supports; any other hardware type supports nothing. */
class CompositeHardwareWalletTokenPolicy(
    private val policies: Map<KClass<out AccountType>, HardwareWalletTokenPolicy>,
) : HardwareWalletTokenPolicy {

    override fun isSupported(blockchainType: BlockchainType, tokenType: TokenType): Boolean = true

    override fun isSupported(account: Account, token: Token): Boolean =
        policies[account.type::class]?.isSupported(account, token) ?: !account.isHardwareWalletAccount
}
