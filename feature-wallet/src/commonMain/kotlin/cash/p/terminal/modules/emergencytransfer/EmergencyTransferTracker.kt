package cash.p.terminal.modules.emergencytransfer

import cash.p.terminal.core.TransactionDeliveryInfo
import cash.p.terminal.core.adapters.BitcoinBaseAdapter
import cash.p.terminal.core.canonicalTransactionHash
import cash.p.terminal.core.managers.tonRawAddressOrNull
import cash.p.terminal.core.managers.TransactionAdapterManager
import cash.p.terminal.core.tryOrNull
import cash.p.terminal.core.usecase.receivedAmount
import cash.p.terminal.core.usecase.recentTransactions
import cash.p.terminal.entities.EmergencyTransferAsset
import cash.p.terminal.entities.EmergencyTransferAttempt
import cash.p.terminal.entities.TransactionValue
import cash.p.terminal.entities.transactionrecords.TransactionRecord
import cash.p.terminal.entities.transactionrecords.ton.TonTransactionRecord
import cash.p.terminal.modules.emergencytransfer.EmergencyTransferMapper.withState
import cash.p.terminal.modules.transactions.FilterTransactionType
import cash.p.terminal.modules.transactions.TransactionStatus
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.IWalletManager
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TonAsset
import cash.p.terminal.wallet.entities.tonAsset
import cash.p.terminal.wallet.isLitecoinMweb
import cash.p.terminal.wallet.tokenQueryId
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.tonkit.Address
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * Confirms or refutes what the engine handed to the network, from the active account's own history: as the
 * destination it sees the transfer arrive, as the source it sees a bitcoin-kit transaction replaced.
 * Without evidence an attempt keeps waiting; there is no timeout.
 */
class EmergencyTransferTracker(
    private val accountManager: IAccountManager,
    private val walletManager: IWalletManager,
    private val transactionAdapterManager: TransactionAdapterManager,
    private val adapterManager: IAdapterManager,
    private val storage: EmergencyTransferStorage,
    private val engine: EmergencyTransferEngine,
    private val dispatcherProvider: DispatcherProvider,
) {
    private val logger = Logger.withTag("EmergencyTransferTracker")

    @OptIn(ExperimentalAtomicApi::class)
    private val started = AtomicBoolean(false)

    private class Tracked(val attempt: EmergencyTransferAttempt, val asset: EmergencyTransferAsset) {
        private val query = TokenQuery.fromId(attempt.tokenQueryId)
        val isTon = query?.tonAsset != null
        private val isBeam = query?.blockchainType == BlockchainType.Beam
        val byAmount = attempt.matchedByAmount

        // MWEB records the id of one of its outputs, which may be the change: the amount decides then.
        val amountFallback = query?.isLitecoinMweb == true

        // The receiver of a Max send gets the quote give or take the fee; a token or BEAM gets it exactly.
        private val tolerance: BigDecimal = when {
            isBeam || attempt.feeTokenQueryId != attempt.tokenQueryId -> BigDecimal.ZERO
            else -> attempt.fee ?: BigDecimal.ZERO
        }

        fun amountMatches(received: BigDecimal?): Boolean {
            val amount = attempt.amount ?: return false
            return received != null && (received - amount).abs() <= tolerance
        }

        // A block's time may precede the phone's clock at the send; BEAM estimates it, off by more the later it looks.
        private val startSlack = if (isBeam) BEAM_TIME_SLACK else BLOCK_TIME_SLACK

        fun isAfterStart(record: TransactionRecord) =
            record.timestamp >= (attempt.startedAt - startSlack.inWholeMilliseconds) / MS_IN_SECOND
    }

    /** What the history proved; a [receipt] found by amount is kept on the attempt, so no later pass reuses it. */
    private class Evidence(val state: AssetState, val receipt: String? = null)

    private fun EmergencyTransferAttempt.withEvidence(evidence: Evidence) =
        withState(evidence.state).copy(txHashes = (txHashes + listOfNotNull(evidence.receipt)).distinct())

    /** Once per process; the engine it holds normalises a restart's unfinished transfers on creation. */
    @OptIn(ExperimentalAtomicApi::class)
    fun start() {
        if (!started.compareAndSet(expectedValue = false, newValue = true)) return
        dispatcherProvider.applicationScope.launch(dispatcherProvider.io) {
            transactionAdapterManager.adaptersReadyFlow.collectLatest {
                while (true) {
                    failureOf { track() }?.let { logger.w(it) { "Tracking pass failed" } }
                    delay(POLL_INTERVAL)
                }
            }
        }
    }

    internal suspend fun track() {
        accountManager.activeAccount?.let { active ->
            confirmReceived(active.id)
            refuteReplaced(active.id)
        }
        // Every pass, not only after an update: a dismissed record must go once its 30 days are over.
        engine.cleanup()
    }

    // Attempts with an id claim their records first: an amount match must not take another attempt's receipt.
    private suspend fun confirmReceived(destinationId: String) {
        val transfers = storage.transfersForAccount(destinationId)
        // A receipt an earlier pass gave to an attempt stays that attempt's.
        val claimed = transfers.flatMapTo(mutableSetOf()) { it.claimedReceipts() }
        transfers
            .flatMap { transfer ->
                transfer.attempts.filter { it.state in EmergencyTransferMapper.TRACKED }.mapNotNull { attempt ->
                    transfer.assets.find { it.tokenQueryId == attempt.tokenQueryId }?.let { Tracked(attempt, it) }
                }
            }
            .sortedWith(compareBy<Tracked> { it.byAmount }.thenBy { it.attempt.startedAt })
            .forEach { item ->
                perAttempt {
                    val found = evidence(destinationId, item, claimed) ?: return@perAttempt
                    storage.updateAttempt(destinationId, item.attempt.withEvidence(found))
                }
            }
    }

    private suspend fun evidence(destinationId: String, item: Tracked, claimed: MutableSet<String>): Evidence? {
        val wallet = destinationWallet(destinationId, item.asset) ?: return null
        return when {
            item.isTon -> history(wallet, FilterTransactionType.Incoming)?.tonEvidence(item, wallet.token, claimed)
            item.byAmount -> history(wallet, FilterTransactionType.Incoming)?.amountEvidence(item, claimed)
            else -> hashEvidence(wallet, item, claimed)
        }
    }

    /** The active account's own record of one of [txHashes]: its wallet of the asset on its side of the transfer. */
    suspend fun record(
        sourceAccountId: String,
        asset: EmergencyTransferAsset,
        txHashes: List<String>,
    ): TransactionRecord? = withContext(dispatcherProvider.io) {
        val wallet = walletManager.activeWallets.find {
            it.tokenQueryId == if (it.account.id == sourceAccountId) asset.tokenQueryId else asset.destinationQueryId
        } ?: return@withContext null
        val records = history(wallet, FilterTransactionType.All)?.records ?: return@withContext null
        txHashes.firstNotNullOfOrNull { hash -> records.find { it.hasHash(hash) } }
    }

    private fun destinationWallet(destinationId: String, asset: EmergencyTransferAsset): Wallet? {
        return walletManager.activeWallets.find {
            it.account.id == destinationId && it.tokenQueryId == asset.destinationQueryId
        }
    }

    private class History(val records: List<TransactionRecord>, val lastBlockHeight: Int?)

    private suspend fun history(wallet: Wallet, type: FilterTransactionType): History? {
        val adapter = transactionAdapterManager.getAdapter(wallet.transactionSource) ?: return null
        return History(adapter.recentTransactions(wallet.token, type).toList(), adapter.lastBlockInfo?.height)
    }

    /** Every id must arrive; one failed or replaced is enough to refute the attempt. */
    private suspend fun hashEvidence(wallet: Wallet, item: Tracked, claimed: MutableSet<String>): Evidence? {
        val history = history(wallet, FilterTransactionType.All) ?: return null
        val found = item.attempt.txHashes.map { hash -> history.records.find { it.hasHash(hash) } }
        if (item.amountFallback && found.all { it == null }) {
            return history(wallet, FilterTransactionType.Incoming)?.amountEvidence(item, claimed)
        }
        found.filterNotNull().forEach { claimed += it.uid }
        return when {
            found.any { it?.failed == true } -> Evidence(AssetState.NotConfirmed)
            found.all { it != null && it.isCompleted(history.lastBlockHeight) } -> Evidence(AssetState.Confirmed)
            else -> null
        }
    }

    private fun History.amountEvidence(item: Tracked, claimed: MutableSet<String>): Evidence? {
        val record = records.filter {
            !claimed.claims(it) && item.isAfterStart(it) && it.isCompleted(lastBlockHeight) &&
                item.amountMatches(it.receivedAmount())
        }.minByOrNull { it.timestamp } ?: return null
        claimed += record.uid
        return Evidence(AssetState.Confirmed, record.uid)
    }

    // TON returns no hash: the receipt must come from the source, after the start, for about the quoted amount.
    private fun History.tonEvidence(item: Tracked, token: Token, claimed: MutableSet<String>): Evidence? {
        val (record, action) = records.asSequence()
            .filter { !claimed.claims(it) && item.isAfterStart(it) }
            .sortedBy { it.timestamp }
            .firstNotNullOfOrNull { record -> record.receiptFrom(item, token)?.let { record to it } } ?: return null
        claimed += record.uid
        return when (action.status) {
            TransactionStatus.Completed -> Evidence(AssetState.Confirmed, record.uid)
            TransactionStatus.Failed -> Evidence(AssetState.NotConfirmed, record.uid)
            else -> null
        }
    }

    // An NFT or another jetton from the same source is not this payment, whatever its amount.
    private fun TransactionRecord.receiptFrom(item: Tracked, token: Token): TonTransactionRecord.Action? =
        (this as? TonTransactionRecord)?.actions?.find { action ->
            val receive = action.type as? TonTransactionRecord.Action.Type.Receive ?: return@find false
            sameTonAddress(receive.from, item.asset.sourceAddress) && item.amountMatches(receive.value.amountOf(token))
        }

    // Retry flow: the source's bitcoin-kit knows when its own transaction was replaced or rejected.
    private suspend fun refuteReplaced(sourceId: String) {
        storage.transfersFromSource(sourceId).forEach { transfer ->
            transfer.attempts.filter { it.state in EmergencyTransferMapper.TRACKED }.forEach { attempt ->
                perAttempt {
                    val adapter = sourceBitcoinAdapter(sourceId, attempt.tokenQueryId) ?: return@perAttempt
                    if (attempt.txHashes.none { adapter.isRefuted(it) }) return@perAttempt
                    storage.updateAttempt(transfer.transfer.accountId, attempt.withState(AssetState.NotConfirmed))
                }
            }
        }
    }

    // MWEB records an output id, which the kit's delivery info does not know.
    private fun sourceBitcoinAdapter(sourceId: String, tokenQueryId: String): BitcoinBaseAdapter? {
        val wallet = walletManager.activeWallets.find {
            it.account.id == sourceId && it.tokenQueryId == tokenQueryId &&
                it.token.blockchainType in BITCOIN_FAMILY && !it.token.isLitecoinMweb
        } ?: return null
        // The manager's generic cast is unchecked: the adapter type is checked here.
        return adapterManager.getAdapterForWallet<Any>(wallet) as? BitcoinBaseAdapter
    }

    // One attempt's failure must not keep the others of the pass from their evidence.
    private suspend fun perAttempt(block: suspend () -> Unit) {
        failureOf(block)?.let { logger.w(it) { "Tracking an attempt failed" } }
    }

    private fun BitcoinBaseAdapter.isRefuted(hash: String): Boolean {
        val info = tryOrNull { deliveryInfo(hash) } ?: return false
        return info.replaced || info.stage == TransactionDeliveryInfo.Stage.Invalid
    }

    private companion object {
        val POLL_INTERVAL = 30.seconds
        val BEAM_TIME_SLACK = 30.minutes
        val BLOCK_TIME_SLACK = 5.minutes
        const val MS_IN_SECOND = 1000
    }
}

internal val EmergencyTransferAsset.destinationQueryId: String get() = destinationTokenQueryId ?: tokenQueryId

private fun TransactionRecord.hasHash(hash: String): Boolean {
    val wanted = hash.canonicalTransactionHash()
    return transactionHash.canonicalTransactionHash() == wanted || uid.canonicalTransactionHash() == wanted
}

private fun Set<String>.claims(record: TransactionRecord) = any { record.hasHash(it) }

private fun TransactionRecord.isCompleted(lastBlockHeight: Int?) =
    !failed && status(lastBlockHeight) is TransactionStatus.Completed

private fun sameTonAddress(a: String, b: String?): Boolean =
    b != null && tryOrNull { Address.parse(a) == Address.parse(b) } == true

// A custom jetton may be stored as UQ… while history spells its master EQ…: masters are compared parsed.
// History drops the master of a jetton it cannot resolve; the wallet's history is already filtered by it.
private fun TransactionValue.amountOf(token: Token): BigDecimal? = when (this) {
    is TransactionValue.CoinValue -> value.takeIf { this.token.isSameTonAsset(token) }
    is TransactionValue.JettonValue ->
        value.takeIf { token.tonAsset is TonAsset.Jetton && symbol == token.coin.code && decimals == token.decimals }

    else -> null
}

private fun Token.isSameTonAsset(other: Token): Boolean {
    val asset = tonAsset
    val otherAsset = other.tonAsset
    if (asset !is TonAsset.Jetton || otherAsset !is TonAsset.Jetton) return tokenQuery == other.tokenQuery
    val master = tonRawAddressOrNull(asset.masterAddress) ?: return false
    return asset.version == otherAsset.version && master == tonRawAddressOrNull(otherAsset.masterAddress)
}

/** TON, BEAM and an attempt without an id are matched by amount: a receipt they take must stay theirs. */
internal val EmergencyTransferAttempt.matchedByAmount: Boolean
    get() {
        val query = TokenQuery.fromId(tokenQueryId)
        return query?.tonAsset != null || query?.blockchainType == BlockchainType.Beam || txHashes.isEmpty()
    }
