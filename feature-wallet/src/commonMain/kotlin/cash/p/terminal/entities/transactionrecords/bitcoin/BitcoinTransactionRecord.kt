package cash.p.terminal.entities.transactionrecords.bitcoin

import cash.p.terminal.entities.LastBlockInfo
import cash.p.terminal.entities.TransactionValue
import cash.p.terminal.entities.transactionrecords.TransactionRecord
import cash.p.terminal.entities.transactionrecords.TransactionRecordType
import cash.p.terminal.modules.transactions.TransactionLockInfo
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.transaction.TransactionSource
import cash.p.zcash.MissingDetails
import io.horizontalsystems.bitcoincore.models.FeeRate
import java.math.BigDecimal
import java.util.*

class BitcoinTransactionRecord(
    token: Token,
    amount: BigDecimal,
    to: List<String>?,
    from: String?,
    val changeAddresses: List<String>?,
    uid: String,
    transactionHash: String,
    transactionIndex: Int,
    blockHeight: Int?,
    confirmationsThreshold: Int,
    timestamp: Long,
    failed: Boolean,
    memo: String?,
    source: TransactionSource,
    sentToSelf: Boolean = false,
    transactionRecordType: TransactionRecordType,
    val fee: TransactionValue?,
    val lockInfo: TransactionLockInfo?,
    val conflictingHash: String?,
    val showRawTransaction: Boolean,
    val replaceable: Boolean = false,
    override val mainValue: TransactionValue = TransactionValue.CoinValue(token, amount),
    val canonicalTransactionHash: String? = null,
    /** Zcash Orchard -> Ironwood pool migration: a self-transfer shown with its own label. */
    val isIronwoodMigration: Boolean = false,
    val replacedByHash: String? = null,
    /** Root of the replacement chain this transaction won. */
    val replacesHash: String? = null,
    /** Uids stored for the other members of the chain, including a previous uid of this transaction. */
    val replacementChainUids: List<String> = emptyList(),
    /** [conflictingHash] is a member of this transaction's own replacement chain. */
    val ownReplacementConflict: Boolean = false,
    /** Own unconfirmed transaction the kit can hand to peers again. */
    val canRebroadcast: Boolean = false,
    /** The kit reports this transaction's delivery state (bitcoin-kit records, not MWEB or Zcash). */
    val hasDeliveryStatus: Boolean = false,
    /** Null when the fee or a spent output is unknown. */
    val feeRate: FeeRate? = null,
) : TransactionRecord(
    uid = uid,
    transactionHash = transactionHash,
    transactionIndex = transactionIndex,
    blockHeight = blockHeight,
    confirmationsThreshold = confirmationsThreshold,
    timestamp = timestamp,
    failed = failed,
    source = source,
    transactionRecordType = transactionRecordType,
    token = token,
    to = to,
    from = from,
    memo = memo,
    sentToSelf = sentToSelf
) {

    /** Bitcoin-kit receipts only: every input in transaction order, null where the address is unknown. */
    var inputAddresses: List<String?> = emptyList()
        internal set

    /** Zcash: why a private lookup left the details out. */
    var missingDetails: MissingDetails? = null
        internal set

    fun withMainAmount(amount: BigDecimal): BitcoinTransactionRecord {
        return BitcoinTransactionRecord(
            token = token,
            amount = amount,
            to = to,
            from = from,
            changeAddresses = changeAddresses,
            uid = uid,
            transactionHash = transactionHash,
            transactionIndex = transactionIndex,
            blockHeight = blockHeight,
            confirmationsThreshold = confirmationsThreshold,
            timestamp = timestamp,
            failed = failed,
            memo = memo,
            source = source,
            sentToSelf = sentToSelf,
            transactionRecordType = transactionRecordType,
            fee = fee,
            lockInfo = lockInfo,
            conflictingHash = conflictingHash,
            showRawTransaction = showRawTransaction,
            replaceable = replaceable,
            mainValue = TransactionValue.CoinValue(token, amount),
            canonicalTransactionHash = canonicalTransactionHash,
            isIronwoodMigration = isIronwoodMigration,
            replacedByHash = replacedByHash,
            replacesHash = replacesHash,
            replacementChainUids = replacementChainUids,
            ownReplacementConflict = ownReplacementConflict,
            canRebroadcast = canRebroadcast,
            hasDeliveryStatus = hasDeliveryStatus,
            feeRate = feeRate,
        ).also {
            it.inputAddresses = inputAddresses
            it.missingDetails = missingDetails
        }
    }

    override fun changedBy(oldBlockInfo: LastBlockInfo?, newBlockInfo: LastBlockInfo?): Boolean {
        return super.changedBy(oldBlockInfo, newBlockInfo)
                || becomesUnlocked(oldBlockInfo?.timestamp, newBlockInfo?.timestamp)
    }

    fun lockState(lastBlockTimestamp: Long?): TransactionLockState? {
        val lockInfo = lockInfo ?: return null

        var locked = true

        lastBlockTimestamp?.let {
            locked = it < lockInfo.lockedUntil.time / 1000
        }

        return TransactionLockState(locked, lockInfo.lockedUntil)
    }

    private fun becomesUnlocked(oldTimestamp: Long?, newTimestamp: Long?): Boolean {
        val lockTime = lockInfo?.lockedUntil?.time?.div(1000) ?: return false
        newTimestamp ?: return false

        return lockTime > (oldTimestamp ?: 0L) && // was locked
                lockTime <= newTimestamp       // now unlocked
    }
}

data class TransactionLockState(val locked: Boolean, val date: Date)
