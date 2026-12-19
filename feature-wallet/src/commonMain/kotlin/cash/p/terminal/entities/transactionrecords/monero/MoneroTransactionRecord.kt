package cash.p.terminal.entities.transactionrecords.monero

import cash.p.terminal.entities.TransactionValue
import cash.p.terminal.entities.transactionrecords.TransactionRecord
import cash.p.terminal.entities.transactionrecords.TransactionRecordType
import cash.p.terminal.modules.transactions.TransactionStatus
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.transaction.TransactionSource
import java.math.BigDecimal

class MoneroTransactionRecord(
    uid: String,
    transactionHash: String,
    blockHeight: Int?,
    confirmationsThreshold: Int,
    timestamp: Long,
    failed: Boolean = false,
    source: TransactionSource,
    transactionRecordType: TransactionRecordType,
    token: Token,
    to: String? = null,
    from: String? = null,
    sentToSelf: Boolean = false,
    memo: String? = null,
    amount: BigDecimal,
    val fee: TransactionValue,
    val subaddressLabel: String?,
    val isPending: Boolean,
    val confirmations: Long,
    override val mainValue: TransactionValue = TransactionValue.CoinValue(token, amount),
) : TransactionRecord(
    uid = uid,
    transactionHash = transactionHash,
    transactionIndex = 0,
    blockHeight = blockHeight,
    confirmationsThreshold = confirmationsThreshold,
    timestamp = timestamp,
    failed = failed,
    spam = false,
    source = source,
    transactionRecordType = transactionRecordType,
    token = token,
    to = to?.let(::listOf),
    from = from,
    sentToSelf = sentToSelf,
    memo = memo,
) {
    override fun status(lastBlockHeight: Int?): TransactionStatus {
        if (failed) return TransactionStatus.Failed
        val confirmations = confirmations(lastBlockHeight)
        return if (confirmations >= confirmationsThreshold) {
            TransactionStatus.Completed
        } else {
            // A zero-length arc draws nothing: show the same short arc as Pending until the first block.
            TransactionStatus.Processing((confirmations.toFloat() / confirmationsThreshold).coerceAtLeast(0.15f))
        }
    }

    fun confirmations(lastBlockHeight: Int?): Long = moneroConfirmations(blockHeight, confirmations, lastBlockHeight)
}

/** The kit refreshes stored confirmations only on money events, so the chain height moves them forward. */
fun moneroConfirmations(blockHeight: Int?, storedConfirmations: Long, chainHeight: Int?): Long = when {
    blockHeight == null -> 0
    chainHeight == null -> storedConfirmations
    else -> maxOf(storedConfirmations, (chainHeight - blockHeight).toLong())
}
