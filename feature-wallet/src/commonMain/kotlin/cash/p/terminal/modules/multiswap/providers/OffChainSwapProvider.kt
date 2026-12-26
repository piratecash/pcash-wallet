package cash.p.terminal.modules.multiswap.providers

import cash.p.terminal.entities.SwapProviderTransaction
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionResult

interface OffChainSwapProvider : IMultiSwapProvider {
    /** No default: every off-chain provider states it, since not all of them are exchanges (Near, CCTP). */
    override val isCex: Boolean

    /** From here on the order may be paid: it must not be offered again. */
    fun onDepositStarted(transaction: SwapProviderTransaction)

    fun onTransactionCompleted(
        transaction: SwapProviderTransaction,
        result: SendTransactionResult,
    )
}

val IMultiSwapProvider.isOffChain: Boolean
    get() = this is OffChainSwapProvider
