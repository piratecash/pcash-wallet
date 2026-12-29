package cash.p.terminal.entities.transactionrecords.ton

import cash.p.terminal.entities.TransactionMemo
import cash.p.terminal.entities.TransactionValue
import cash.p.terminal.entities.transactionrecords.LiquidityOperation
import cash.p.terminal.entities.transactionrecords.TransactionRecord
import cash.p.terminal.entities.transactionrecords.TransactionRecordType
import cash.p.terminal.entities.transactionrecords.evm.EvmTransactionRecord
import cash.p.terminal.entities.transactionrecords.evm.TransferEvent
import cash.p.terminal.modules.transactions.TransactionStatus
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.TonWalletVersion
import cash.p.terminal.wallet.tonWalletVersion
import cash.p.terminal.wallet.transaction.TransactionSource
import io.horizontalsystems.tonkit.models.Event
import kotlin.math.absoluteValue

class TonTransactionRecord(
    source: TransactionSource,
    event: Event,
    token: Token,
    val actions: List<Action>,
    liquidityOperation: LiquidityOperation? = null,
    /** [actions] without the unspent TON a contract sent back; for display only. */
    val shownActions: List<Action> = actions,
    /** Part of `extra` that is not a fee: a hidden return or TON attached to a failed call. */
    nonFeeNanotons: Long = 0,
) : TransactionRecord(
    uid = recordUid(event.id, source),
    transactionHash = event.id,
    transactionIndex = 0,
    blockHeight = null,
    confirmationsThreshold = 1,
    timestamp = event.timestamp,
    failed = false,
    spam = event.scam,
    source = source,
    transactionRecordType = TransactionRecordType.TON,
    token = token,
    liquidityOperation = liquidityOperation,
) {

    override val to: List<String>?
        get() = actions.firstOrNull { it.type is Action.Type.Send }?.let { listOf((it.type as Action.Type.Send).to) }
            ?: actions.firstOrNull { it.type is Action.Type.Swap }
                ?.let { listOf((it.type as Action.Type.Swap).routerAddress) }

    override val from: String?
        get() = actions.firstOrNull { it.type is Action.Type.Receive }?.let { (it.type as Action.Type.Receive).from }

    override val sentToSelf: Boolean
        get() = actions.firstOrNull { it.type is Action.Type.Send }?.let { (it.type as Action.Type.Send).sentToSelf }
            ?: false

    override val memo: String?
        get() = actions.firstNotNullOfOrNull {
            when (val type = it.type) {
                is Action.Type.Send -> type.memo?.text
                is Action.Type.Receive -> type.memo?.text
                else -> null
            }
        }
    val liquidityProtocol: String?
        get() = actions.firstNotNullOfOrNull { (it.type as? Action.Type.LiquidityDeposit)?.protocol }

    /** Incoming and outgoing amounts of a pool operation; the LP token itself is left out. */
    fun liquidityValues(): Pair<List<TransactionValue>, List<TransactionValue>> {
        val keepFailed = liquidityOperation?.failed == true
        val values = shownActions.filter { keepFailed || it.status != TransactionStatus.Failed }.flatMap { action ->
            when (val type = action.type) {
                is Action.Type.Send -> listOf(type.value)
                is Action.Type.Receive -> listOf(type.value)
                is Action.Type.ContractCall -> listOf(type.value)
                is Action.Type.LiquidityDeposit -> type.deposits.map { it.value }
                is Action.Type.Burn,
                is Action.Type.Mint,
                is Action.Type.Swap,
                is Action.Type.ContractDeploy,
                is Action.Type.Unsupported -> emptyList()
            }
        }.filterNot { it.zeroValue }

        return EvmTransactionRecord.combined(emptyList(), values.map { TransferEvent(null, null, it) })
    }

    val lt = event.lt
    val inProgress = event.inProgress

    /** Hash of the message our send started the event with; null when tonapi did not report it. */
    val externalMessageHash = event.extMsgHash

    /** Null when more TON came back than was charged: the real fee is unknown then. */
    val fee: TransactionValue.CoinValue? = (event.extra + nonFeeNanotons).takeIf { it <= 0 }?.let { charged ->
        TransactionValue.CoinValue(
            token,
            charged.absoluteValue.toBigDecimal().movePointLeft(9).stripTrailingZeros()
        )
    }

    override fun status(lastBlockHeight: Int?) = when {
        inProgress -> TransactionStatus.Pending
        else -> TransactionStatus.Completed
    }

    override val mainValue: TransactionValue?
        get() = actions.singleOrNull()?.type?.transferredValue

    val isNftOnly: Boolean
        get() = actions.isNotEmpty() && actions.all { it.type.transferredValue is TransactionValue.NftValue }

    val hasUnsupportedAction: Boolean
        get() = actions.any { it.type is Action.Type.Unsupported }

    private val Action.Type.transferredValue: TransactionValue?
        get() = when (this) {
            is Action.Type.Receive -> value
            is Action.Type.Send -> value
            is Action.Type.Burn -> value
            is Action.Type.Mint -> value
            is Action.Type.ContractCall -> value
            is Action.Type.LiquidityDeposit -> deposits.singleOrNull()?.value
            is Action.Type.ContractDeploy,
            is Action.Type.Swap,
            is Action.Type.Unsupported -> null
        }

    data class Action(
        val type: Type,
        val status: TransactionStatus
    ) {
        sealed class Type {
            data class Send(
                val value: TransactionValue,
                val to: String,
                val sentToSelf: Boolean,
                val memo: TransactionMemo?,
            ) : Type()

            data class Receive(
                val value: TransactionValue,
                val from: String,
                val to: String?,
                val memo: TransactionMemo?,
            ) : Type()

            data class Burn(val value: TransactionValue) : Type()

            data class Mint(val value: TransactionValue, val to: String?) : Type()

            data class Swap(
                val routerName: String?,
                val routerAddress: String,
                val valueIn: TransactionValue,
                val valueOut: TransactionValue
            ) : Type()

            data class ContractDeploy(val interfaces: List<String>) : Type()

            data class ContractCall(
                val address: String,
                val value: TransactionValue,
                val operation: String
            ) : Type()

            data class LiquidityDeposit(val deposits: List<Deposit>, val protocol: String?) : Type() {
                data class Deposit(val value: TransactionValue, val vault: String)
            }

            data class Unsupported(val type: String) : Type()
        }
    }
}

/** The event is replaced by one with another uid once it finishes. */
val TransactionRecord.isUnfinishedTonEvent: Boolean
    get() = this is TonTransactionRecord && inProgress

/** V4R2 keeps the bare event id so uids stored before W5 stay valid; W5 sees the same event as a separate record. */
private fun recordUid(eventId: String, source: TransactionSource): String =
    when (source.tonWalletVersion) {
        TonWalletVersion.V4R2, null -> eventId
        TonWalletVersion.W5 -> "$eventId:w5"
    }
