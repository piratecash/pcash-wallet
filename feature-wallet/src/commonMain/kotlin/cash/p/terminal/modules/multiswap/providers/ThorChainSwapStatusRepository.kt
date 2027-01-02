package cash.p.terminal.modules.multiswap.providers

import cash.p.terminal.network.changenow.domain.entity.TransactionStatusEnum
import cash.p.terminal.network.swaprepository.SwapProviderStatusRequest
import cash.p.terminal.network.swaprepository.SwapProviderTransactionStatusRepository
import cash.p.terminal.network.swaprepository.SwapProviderTransactionStatusResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.math.BigDecimal

/**
 * Status repository shared by THORChain and Maya Protocol swaps: both chains expose an
 * identical `/tx/status/{hash}` schema through [ThornodeAPI], so a single implementation
 * parameterized by the chain-specific API instance covers both providers.
 */
class ThorChainSwapStatusRepository(
    private val api: ThornodeAPI,
) : SwapProviderTransactionStatusRepository {

    override suspend fun getTransactionStatus(
        request: SwapProviderStatusRequest,
    ): SwapProviderTransactionStatusResult = withContext(Dispatchers.IO) {
        mapTxStatus(api.txStatus(request.transactionId), request.destinationAddress)
    }
}

/**
 * Pure mapping from a Thornode/Mayanode tx-status response to our normalized status result.
 * Kept free of network access so it can be unit-tested directly. Missing/null stage data is
 * treated as "not completed yet" so we never jump to a terminal status prematurely.
 */
fun mapTxStatus(
    txStatus: ThornodeAPI.Response.TxStatus,
    destinationAddress: String,
): SwapProviderTransactionStatusResult {
    val stages = txStatus.stages
    // Native RUNE/CACAO is paid in-chain: no outbound_signed stage exists, out_txs carries the payout.
    val outboundDone = stages?.outboundSigned?.let { it.completed == true } ?: txStatus.outTxs.orEmpty().isNotEmpty()
    val isRefund = txStatus.plannedOutTxs.orEmpty().any { it.refund == true }

    val status = when {
        isRefund && outboundDone -> TransactionStatusEnum.REFUNDED
        stages?.inboundObserved?.completed != true -> TransactionStatusEnum.WAITING
        stages.inboundFinalised?.completed != true -> TransactionStatusEnum.CONFIRMING
        stages.swapFinalised?.completed != true || stages.swapStatus?.pending == true ->
            TransactionStatusEnum.EXCHANGING

        !outboundDone -> TransactionStatusEnum.SENDING
        else -> TransactionStatusEnum.FINISHED
    }

    val finishedAt = if (status == TransactionStatusEnum.FINISHED || status == TransactionStatusEnum.REFUNDED) {
        System.currentTimeMillis()
    } else {
        null
    }

    return SwapProviderTransactionStatusResult(
        status = status,
        amountOutReal = txStatus.receivedAmount(destinationAddress, isRefund),
        finishedAt = finishedAt,
    )
}

/**
 * The payout addressed to the recipient, else the only planned one. In a refund an unmatched payout is the returned
 * deposit, and among several planned ones it may be Maya's affiliate fee, which is paid first.
 */
private fun ThornodeAPI.Response.TxStatus.receivedAmount(destinationAddress: String, isRefund: Boolean): BigDecimal? {
    val isAmbiguous = isRefund || plannedOutTxs.orEmpty().size > 1
    val payout = outTxs.orEmpty().firstOrNull { it.toAddress.equals(destinationAddress, ignoreCase = true) }
        ?: outTxs?.firstOrNull()?.takeUnless { isAmbiguous }
    val coin = payout?.coins?.firstOrNull()
    return coin?.amount?.movePointLeft(protocolDecimals(coin.asset))
}
