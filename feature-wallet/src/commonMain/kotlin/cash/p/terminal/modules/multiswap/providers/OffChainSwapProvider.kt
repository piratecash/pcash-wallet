package cash.p.terminal.modules.multiswap.providers

import cash.p.terminal.entities.SwapProviderTransaction
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionResult

interface OffChainSwapProvider : IMultiSwapProvider {
    /** No default: every off-chain provider states it, since not all of them are exchanges (Near, CCTP). */
    override val isCex: Boolean

    fun onTransactionCompleted(
        transaction: SwapProviderTransaction,
        result: SendTransactionResult,
    )
}

val IMultiSwapProvider.isOffChain: Boolean
    get() = this is OffChainSwapProvider
