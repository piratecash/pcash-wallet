package cash.p.terminal.core.adapters

import cash.p.terminal.core.ICoinManager
import cash.p.terminal.core.ITransactionsAdapter
import cash.p.terminal.core.RescannedRecord
import cash.p.terminal.core.TransactionRescanAdapter
import cash.p.terminal.core.evmExplorerTransactionHash
import cash.p.terminal.core.managers.EvmKitWrapper
import cash.p.terminal.core.managers.EvmLabelManager
import cash.p.terminal.data.repository.EvmTransactionRepository
import cash.p.terminal.entities.LastBlockInfo
import cash.p.terminal.entities.transactionrecords.TransactionRecord
import cash.p.terminal.entities.transactionrecords.evm.EvmTransactionRecord
import cash.p.terminal.modules.transactions.FilterTransactionType
import cash.p.terminal.modules.transactions.TimestampRange
import cash.p.terminal.wallet.AdapterState
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.transaction.TransactionSource
import io.horizontalsystems.ethereumkit.core.EthereumKit.ForwardSyncState
import io.horizontalsystems.ethereumkit.core.EthereumKit.SyncState
import io.horizontalsystems.ethereumkit.core.hexStringToByteArray
import io.horizontalsystems.ethereumkit.core.hexStringToByteArrayOrNull
import io.horizontalsystems.ethereumkit.models.TransactionTag
import io.reactivex.Flowable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.reactive.asFlow
import kotlinx.coroutines.rx2.asFlowable
import kotlinx.coroutines.rx2.await
import kotlin.concurrent.Volatile

class EvmTransactionsAdapter(
    val evmKitWrapper: EvmKitWrapper,
    private val evmTransactionRepository: EvmTransactionRepository,
    baseToken: Token,
    coinManager: ICoinManager,
    source: TransactionSource,
    private val evmTransactionSource: io.horizontalsystems.ethereumkit.models.TransactionSource,
    evmLabelManager: EvmLabelManager
) : ITransactionsAdapter, TransactionRescanAdapter {

    private val evmKit = evmKitWrapper.evmKit
    private val transactionConverter = EvmTransactionConverter(
        coinManager,
        evmTransactionRepository,
        source,
        baseToken,
        evmLabelManager
    )

    override val explorerTitle: String
        get() = evmTransactionSource.name

    override fun getTransactionUrl(transactionHash: String): String =
        evmTransactionSource.transactionUrl(transactionHash.evmExplorerTransactionHash())

    override val lastBlockInfo: LastBlockInfo?
        get() = evmTransactionRepository.lastBlockHeight?.toInt()?.let { LastBlockInfo(it) }

    override val lastBlockUpdatedFlowable: Flowable<Unit>
        get() = evmTransactionRepository.lastBlockHeightFlowable.map { }

    override val transactionsState: AdapterState
        get() = evmTransactionRepository.transactionHistoryAdapterState

    override val transactionsStateUpdatedFlowable: Flowable<Unit>
        get() = Flowable.merge(
            evmTransactionRepository.transactionsSyncStateFlowable.map {},
            evmTransactionRepository.forwardSyncState.asFlowable().map {}
        )

    suspend fun release() = evmTransactionRepository.release()

    override suspend fun additionalTokenQueries(): List<TokenQuery> =
        evmTransactionRepository.getTagTokenContractAddresses().map { address ->
            TokenQuery.eip20(evmTransactionRepository.getBlockchainType(), address)
        }

    override suspend fun getOldestTransactionTimestamp(
        token: Token?,
        transactionType: FilterTransactionType,
        address: String?,
    ): Long? = evmTransactionRepository.getOldestTransactionTimestamp(
        getFilters(token, transactionType, address?.lowercase())
    )

    override suspend fun getTransactions(
        from: TransactionRecord?,
        token: Token?,
        limit: Int,
        transactionType: FilterTransactionType,
        address: String?,
        period: TimestampRange?,
    ): List<TransactionRecord> {
        return evmTransactionRepository.getFullTransactionsAsync(
            getFilters(token, transactionType, address?.lowercase()),
            from?.transactionHash?.hexStringToByteArray(),
            limit,
            period,
        ).map { tx ->
            transactionConverter.transactionRecord(tx)
        }
    }

    override suspend fun getTransactionsAfter(fromTransactionId: String?): List<TransactionRecord> {
        return evmKit.getFullTransactionsAfterSingle(fromTransactionId?.hexStringToByteArrayOrNull())
            .map {
                it.map { tx -> transactionConverter.transactionRecord(tx) }
            }.await()
    }

    override fun getTransactionRecordsFlow(
        token: Token?,
        transactionType: FilterTransactionType,
        address: String?,
    ): Flow<List<TransactionRecord>> {
        return evmTransactionRepository.getFullTransactionsFlowable(
            getFilters(
                token,
                transactionType,
                address
            )
        ).map {
            it.map { tx -> transactionConverter.transactionRecord(tx) }
        }
    }

    override val rescannedFlow: Flow<Unit>
        get() = evmKit.rescannedFlow

    @Volatile
    private var lastSyncSucceeded = false

    // The background token download is not waited for: it runs for hours, mostly when the explorer gave no tokens.
    override val historyRescanReadyFlow: Flow<Boolean>
        get() = combine(
            // Merged after the subscription, so a change between the two cannot be missed.
            evmTransactionRepository.transactionsSyncStateFlowable.map {}.mergeWith(Flowable.just(Unit)).asFlow(),
            evmTransactionRepository.forwardSyncState,
        ) { _, forwardSync ->
            updateLastSyncSucceeded()
            lastSyncSucceeded && forwardSync is ForwardSyncState.Idle
        }.distinctUntilChanged()

    // Every background poll passes through Syncing, so it keeps the outcome of the previous sync.
    private fun updateLastSyncSucceeded() {
        when (evmTransactionRepository.transactionsSyncState) {
            is SyncState.Synced -> lastSyncSucceeded = true
            is SyncState.NotSynced -> lastSyncSucceeded = false
            is SyncState.Syncing -> Unit
        }
    }

    override fun canRescan(record: TransactionRecord): Boolean =
        record is EvmTransactionRecord && record.blockHeight != null

    override suspend fun rescanTransaction(record: TransactionRecord): RescannedRecord? =
        evmKit.rescanTransaction(record.transactionHash.hexStringToByteArray())?.let {
            RescannedRecord(transactionConverter.transactionRecord(it.transaction), it.changed)
        }

    override suspend fun rescanHistory() = evmKit.rescanHistory()

    private fun coinTagName(token: Token) = when (val type = token.type) {
        TokenType.Native -> TransactionTag.EVM_COIN
        is TokenType.Eip20 -> type.address
        else -> ""
    }

    private fun getFilters(
        token: Token?,
        transactionType: FilterTransactionType,
        address: String?,
    ) = buildList {
        token?.let {
            add(listOf(coinTagName(it)))
        }

        val filterType = when (transactionType) {
            FilterTransactionType.All -> null
            FilterTransactionType.Incoming -> when {
                token != null -> TransactionTag.tokenIncoming(coinTagName(token))
                else -> TransactionTag.INCOMING
            }

            FilterTransactionType.Outgoing -> when {
                token != null -> TransactionTag.tokenOutgoing(coinTagName(token))
                else -> TransactionTag.OUTGOING
            }

            FilterTransactionType.Swap -> TransactionTag.SWAP
            FilterTransactionType.Approve -> TransactionTag.EIP20_APPROVE
        }

        filterType?.let {
            add(listOf(it))
        }

        if (!address.isNullOrBlank()) {
            add(listOf("from_$address", "to_$address"))
        }
    }
}
