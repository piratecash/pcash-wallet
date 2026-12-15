package cash.p.terminal.modules.multiswap.providers

import cash.p.terminal.core.HSCaution
import cash.p.terminal.core.adapters.Trc20Adapter
import cash.p.terminal.entities.transactionrecords.TransactionRecordType
import cash.p.terminal.modules.emergencytransfer.DestinationAddressResolver
import cash.p.terminal.modules.multiswap.action.ActionApprove
import cash.p.terminal.modules.multiswap.action.ActionRevoke
import cash.p.terminal.modules.multiswap.action.ISwapProviderAction
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.swap_reapprove_required
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.wallet.IReceiveAdapter
import cash.p.terminal.wallet.NoActiveAccount
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.evmChain
import io.horizontalsystems.core.entities.BlockchainType
import java.math.BigDecimal
import cash.p.terminal.core.getKoinInstance
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.IAccountManager

object SwapHelper {

    suspend fun getAllowanceTrc20(token: Token, spenderAddress: String): BigDecimal? {
        if (token.type !is TokenType.Eip20) return null

        val trc20Adapter = getKoinInstance<IAdapterManager>().getAdapterForToken<Trc20Adapter>(token) ?: return null
        return trc20Adapter.allowance(spenderAddress)
    }

    suspend fun getReceiveAddressForToken(token: Token): String {
        getKoinInstance<IAdapterManager>().getAdapterForToken<IReceiveAdapter>(token)?.let {
            return it.receiveAddress
        }
        val account = getKoinInstance<IAccountManager>().activeAccount ?: throw NoActiveAccount()
        // EVM without an adapter: only accounts holding the keys, not hardware or watch accounts.
        val address = when (val chain = token.blockchainType.evmChain) {
            null -> getKoinInstance<DestinationAddressResolver>().resolve(account, token)
            else -> account.type.evmAddress(chain)?.eip55
        }
        return address ?: throw SwapError.NoDestinationAddress()
    }

    suspend fun actionApproveTrc20(
        allowance: BigDecimal?,
        amountIn: BigDecimal,
        routerAddress: String,
        token: Token,
    ): ISwapProviderAction? {
        if (allowance == null || allowance >= amountIn) return null
        val trc20Adapter = getKoinInstance<IAdapterManager>().getAdapterForToken<Trc20Adapter>(token) ?: return null

        val approveTransaction = trc20Adapter.getPendingTransactions()
            .filter {
                it.transactionRecordType == TransactionRecordType.TRON_APPROVE && it.spender.equals(
                    routerAddress,
                    true
                )
            }
            .maxByOrNull { it.timestamp }

        val revoke = allowance > BigDecimal.ZERO && isUsdt(token)

        return if (revoke) {
            val revokeInProgress = approveTransaction != null && approveTransaction.value?.zeroValue == true
            ActionRevoke(
                token,
                routerAddress,
                revokeInProgress,
                allowance
            )
        } else {
            val approveInProgress =
                approveTransaction != null && approveTransaction.value?.zeroValue != true

            ActionApprove(
                amountIn,
                routerAddress,
                token,
                approveInProgress
            )
        }
    }

    private fun isUsdt(token: Token): Boolean {
        val tokenType = token.type

        return token.blockchainType is BlockchainType.Tron
                && tokenType is TokenType.Eip20
                && tokenType.address.equals("TR7NHqjeKQxGTCi8q8ZY4pL8otSzgjLj6t", ignoreCase = true)
    }

}

class InsufficientAllowanceCaution : HSCaution(
    TranslatableString.ResString(Res.string.swap_reapprove_required),
    Type.Error,
)

internal fun requiredInput(amountIn: BigDecimal, amountInMax: BigDecimal?): BigDecimal =
    amountInMax ?: amountIn

internal fun insufficientAllowanceCaution(
    allowance: BigDecimal?,
    requiredInput: BigDecimal,
): HSCaution? = if (allowance != null && allowance < requiredInput) {
    InsufficientAllowanceCaution()
} else {
    null
}
