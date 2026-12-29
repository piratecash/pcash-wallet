package cash.p.terminal.core.adapters

import cash.p.terminal.core.ITransactionsAdapter
import cash.p.terminal.core.RescannedRecord
import cash.p.terminal.core.TransactionRescanAdapter
import cash.p.terminal.core.managers.TonKitWrapper
import cash.p.terminal.core.managers.toAdapterState
import cash.p.terminal.core.tryOrNull
import cash.p.terminal.entities.LastBlockInfo
import cash.p.terminal.entities.transactionrecords.TransactionRecord
import cash.p.terminal.entities.transactionrecords.ton.TonTransactionRecord
import cash.p.terminal.modules.transactions.FilterTransactionType
import cash.p.terminal.modules.transactions.TimestampRange
import cash.p.terminal.modules.transactions.FilterTransactionType.All
import cash.p.terminal.modules.transactions.FilterTransactionType.Approve
import cash.p.terminal.modules.transactions.FilterTransactionType.Incoming
import cash.p.terminal.modules.transactions.FilterTransactionType.Outgoing
import cash.p.terminal.modules.transactions.FilterTransactionType.Swap
import cash.p.terminal.wallet.AdapterState
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.TonAsset
import cash.p.terminal.wallet.entities.tonAsset
import io.horizontalsystems.tonkit.Address
import io.horizontalsystems.tonkit.models.Tag
import io.horizontalsystems.tonkit.models.TagQuery
import io.reactivex.Flowable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.rx2.asFlowable

class TonTransactionsAdapter(
    tonKitWrapper: TonKitWrapper,
    private val tonTransactionConverter: TonTransactionConverter,
) : ITransactionsAdapter, TransactionRescanAdapter {

    private val tonKit = tonKitWrapper.tonKit

    override val explorerTitle = "tonviewer.com"
    override val transactionsState: AdapterState
        get() = tonKit.eventSyncStateFlow.value.toAdapterState()
    override val transactionsStateUpdatedFlowable: Flowable<Unit>
        get() = tonKit.eventSyncStateFlow.asFlowable().map {}
    override val lastBlockInfo: LastBlockInfo?
        get() = null
    override val lastBlockUpdatedFlowable: Flowable<Unit>
        get() = Flowable.empty()

    override suspend fun getOldestTransactionTimestamp(
        token: Token?,
        transactionType: FilterTransactionType,
        address: String?,
    ): Long? = try {
        tonKit.oldestEventTimestamp(getTagQuery(token, transactionType, address))
    } catch (e: NotSupportedException) {
        null
    }

    override suspend fun getTransactions(
        from: TransactionRecord?,
        token: Token?,
        limit: Int,
        transactionType: FilterTransactionType,
        address: String?,
        period: TimestampRange?,
    ): List<TransactionRecord> = try {
        val tagQuery = getTagQuery(token, transactionType, address)
        val beforeLt = (from as? TonTransactionRecord)?.lt

        tonKit.events(tagQuery, beforeLt, limit = limit, sinceTimestamp = period?.since, untilTimestamp = period?.until)
            .map {
                tonTransactionConverter.createTransactionRecord(it)
            }
    } catch (e: NotSupportedException) {
        emptyList<TransactionRecord>()
    }

    /** Stored records of these external messages, whatever filter they fall under. */
    suspend fun getTransactionsByMessageHash(hashes: List<String>): List<TransactionRecord> =
        tonKit.eventsByMessageHash(hashes).map { tonTransactionConverter.createTransactionRecord(it) }

    private fun getTagQuery(
        token: Token?,
        transactionType: FilterTransactionType,
        address: String?
    ): TagQuery {
        val tonAsset = token?.tonAsset
        val platform = when (tonAsset) {
            is TonAsset.Native -> Tag.Platform.Native
            is TonAsset.Jetton -> Tag.Platform.Jetton
            null -> null
        }
        val jettonAddress = (tonAsset as? TonAsset.Jetton)?.let { tryOrNull { Address.parse(it.masterAddress) } }

        val tagType = when (transactionType) {
            All -> null
            Incoming -> Tag.Type.Incoming
            Outgoing -> Tag.Type.Outgoing
            Swap -> Tag.Type.Swap
            Approve -> throw NotSupportedException()
        }

        return TagQuery(
            tagType,
            platform,
            jettonAddress,
            address?.let { tryOrNull { Address.parse(it) } }
        )
    }

    override fun getTransactionRecordsFlow(
        token: Token?,
        transactionType: FilterTransactionType,
        address: String?,
    ): Flow<List<TransactionRecord>> = try {
        val tagQuery = getTagQuery(token, transactionType, address)

        tonKit
            .eventFlow(tagQuery)
            .map { eventInfo ->
                eventInfo.events.map {
                    tonTransactionConverter.createTransactionRecord(it)
                }
            }

    } catch (e: NotSupportedException) {
        emptyFlow()
    }

    // Unlike getTransactionRecordsFlow, also emits for an event of another tag: a sent transfer may finish as a swap.
    override fun getTransactionsReloadSignalFlow(): Flow<Unit> =
        tonKit.eventFlow(TagQuery(null, null, null, null)).map { }

    override val rescannedFlow: Flow<Unit>
        get() = tonKit.rescannedFlow

    override val historyRescanReadyFlow: Flow<Boolean>
        get() = tonKit.eventSyncStateFlow.map { it.toAdapterState() is AdapterState.Synced }.distinctUntilChanged()

    override fun canRescan(record: TransactionRecord): Boolean =
        record is TonTransactionRecord && !record.inProgress

    override suspend fun rescanTransaction(record: TransactionRecord): RescannedRecord? =
        tonKit.rescanEvent(record.transactionHash)?.let {
            RescannedRecord(tonTransactionConverter.createTransactionRecord(it.event), it.changed)
        }

    override suspend fun rescanHistory() = tonKit.rescanHistory()

    override fun getTransactionUrl(transactionHash: String): String {
        return "https://tonviewer.com/transaction/$transactionHash"
    }

    class NotSupportedException : Exception()
}
