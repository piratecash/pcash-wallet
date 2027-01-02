package cash.p.terminal.core

import cash.p.terminal.core.adapters.BitcoinFeeInfo
import cash.p.terminal.core.adapters.zcash.ZcashAdapter
import cash.p.terminal.core.providers.FeeRates
import cash.p.terminal.entities.LastBlockInfo
import cash.p.terminal.entities.OfflineTransactionOutpoint
import cash.p.terminal.entities.TransactionDataSortMode
import cash.p.terminal.entities.transactionrecords.TransactionRecord
import cash.p.terminal.modules.transactions.FilterTransactionType
import cash.p.terminal.modules.transactions.TimestampRange
import cash.p.terminal.wallet.AdapterState
import cash.p.terminal.wallet.IBalanceAdapter
import cash.p.terminal.wallet.IReceiveAdapter
import cash.p.terminal.core.managers.MoneroSubaddressInfo
import cash.p.terminal.data.repository.EvmTransactionRepository
import io.horizontalsystems.bitcoincore.core.IPluginData
import io.horizontalsystems.bitcoincore.models.FeeRate
import io.horizontalsystems.bitcoincore.storage.UnspentOutputInfo
import io.horizontalsystems.ethereumkit.models.Address
import io.horizontalsystems.ethereumkit.models.GasPrice
import io.horizontalsystems.ethereumkit.models.TransactionData
import io.horizontalsystems.core.entities.BlockchainType
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.BalanceData
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.zcash.BroadcastResult
import io.horizontalsystems.bitcoincore.storage.UtxoFilters
import io.horizontalsystems.solanakit.models.FullTransaction
import io.horizontalsystems.tonkit.FriendlyAddress
import io.horizontalsystems.tonkit.models.RecipientCommentKey
import io.horizontalsystems.tonkit.models.SignedTonMessage
import io.horizontalsystems.tronkit.models.AccountResources
import io.horizontalsystems.tronkit.models.Contract
import io.horizontalsystems.tronkit.network.CreatedTransaction
import io.horizontalsystems.tronkit.network.NowBlock
import io.horizontalsystems.tronkit.transaction.Fee
import io.reactivex.Flowable
import com.piratecash.monero.signer.HardwareWalletErrorCode
import com.piratecash.monero.signer.HardwareWalletOperationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import org.ton.kotlin.crypto.PublicKeyEd25519
import java.math.BigDecimal
import java.math.BigInteger
import io.horizontalsystems.solanakit.models.Address as SolanaAddress
import io.horizontalsystems.tronkit.models.Address as TronAddress

interface IMwebAddressValidator {
    fun isMwebAddress(address: String): Boolean
}

interface ISendZcashAdapter : IBalanceAdapter, OfflineTransactionAdapter<SignedOfflineZcashTransaction> {
    // Start syncing the adapter
    fun start()

    // Stop the adapter (releases the session without erasing data)
    fun stop()

    val saplingPoolClosedFlow: StateFlow<Boolean>

    /**
     * This wallet can pay [address] only in public, into its transparent receiver. Every call below refuses such
     * a recipient unless it is told to `allowPublicOutput`, which takes a warning the user has seen.
     */
    fun paysPublicly(address: String): Boolean

    suspend fun validate(address: String, allowPublicOutput: Boolean = false): ZcashAdapter.ZCashAddressType
    /** The form of [address] the signing device will show, so the user can compare the two. */
    fun addressShownOnDevice(address: String): String
    /** A payment to [address] is two transactions (ZIP 320): no generic fee quote covers it. */
    fun paysInTwoSteps(address: String): Boolean
    /** Post-quantum inputs weigh kilobytes each, so no generic fee quote covers a payment from them either. */
    val spendsPostQuantum: Boolean
    /**
     * Tells a payment a node accepted from one the SDK only keeps and resends; its message is the txid.
     * [opReturn] is a public text for the transparent [address], put on chain or the payment fails; a memo is not.
     */
    suspend fun send(
        amount: BigDecimal,
        address: String,
        memo: String,
        allowPublicOutput: Boolean = false,
        opReturn: String? = null,
    ): BroadcastResult
    /** What [send] would charge. */
    suspend fun estimateFee(
        amount: BigDecimal,
        address: String,
        memo: String,
        allowPublicOutput: Boolean = false,
        opReturn: String? = null,
    ): ZcashFeeEstimate
    /** What [address] receives from the whole balance; null when it cannot be planned right now. */
    suspend fun maxSendable(
        address: String,
        memo: String,
        allowPublicOutput: Boolean = false,
        opReturn: String? = null,
    ): ZcashMaxSendable?
    suspend fun getOwnAddresses(): List<String>
    /** [address] is this account's post-quantum address and the server refused its history, so a payment there goes unseen. */
    suspend fun isUnseenOwnPostQuantum(address: String): Boolean
}

/** [limitedBySize]: the transaction size, not the balance, caps [amount]; more needs several sends. */
data class ZcashMaxSendable(val amount: BigDecimal, val limitedBySize: Boolean)

sealed interface ZcashFeeEstimate {
    data class Planned(val fee: BigDecimal) : ZcashFeeEstimate

    /** No selection of notes covers the amount and its fee, so [ISendZcashAdapter.send] would refuse it too. */
    data object InsufficientBalance : ZcashFeeEstimate

    /** [ISendZcashAdapter.send] would refuse this payment with [reason], e.g. too large for the signing device. */
    data class Refused(val reason: Exception) : ZcashFeeEstimate

    /** The plan failed for another reason, e.g. no server. */
    data object Unavailable : ZcashFeeEstimate
}

interface ITransactionsAdapter {
    val explorerTitle: String
    val transactionsState: AdapterState
    val transactionsStateUpdatedFlowable: Flowable<Unit>

    val lastBlockInfo: LastBlockInfo?
    val lastBlockUpdatedFlowable: Flowable<Unit>
    suspend fun additionalTokenQueries(): List<TokenQuery> = emptyList()

    suspend fun getTransactions(
        from: TransactionRecord?,
        token: Token?,
        limit: Int,
        transactionType: FilterTransactionType,
        address: String?,
        period: TimestampRange? = null,
    ): List<TransactionRecord>

    /** Seconds; null when no record matches or the source cannot tell. */
    suspend fun getOldestTransactionTimestamp(
        token: Token?,
        transactionType: FilterTransactionType,
        address: String?,
    ): Long?

    suspend fun getTransactionsAfter(
        fromTransactionId: String?
    ): List<TransactionRecord> = emptyList()

    fun getRawTransaction(transactionHash: String): String? = null

    suspend fun fetchMissingDetails(record: TransactionRecord) = Unit

    fun getTransactionRecordsFlow(
        token: Token?,
        transactionType: FilterTransactionType,
        address: String?
    ): Flow<List<TransactionRecord>>

    // Content-unfiltered reload signal (e.g. a stuck transaction expiring and being deleted).
    // Unlike getTransactionRecordsFlow, this is not filtered by list content, so it also
    // triggers a reload for filters (Incoming/Outgoing) that would otherwise drop empty emissions.
    fun getTransactionsReloadSignalFlow(): Flow<Unit> = emptyFlow()

    fun getTransactionUrl(transactionHash: String): String

    fun getTransactionExplorerData(record: TransactionRecord): List<TransactionExplorerData> =
        listOf(TransactionExplorerData(explorerTitle, getTransactionUrl(record.transactionHash)))
}

interface TransactionRescanAdapter {
    val rescannedFlow: Flow<Unit>

    /** Ordinary sync has caught up, so the stored history is complete enough to be read again. */
    val historyRescanReadyFlow: Flow<Boolean>

    fun canRescan(record: TransactionRecord): Boolean

    /** Re-reads a stored record from the network; null when the kit does not store it. */
    suspend fun rescanTransaction(record: TransactionRecord): RescannedRecord?

    suspend fun rescanHistory()
}

class RescannedRecord(val record: TransactionRecord, val changed: Boolean)

data class TransactionExplorerData(val title: String, val url: String?)

class UnsupportedFilterException : Exception()

interface ISendBitcoinAdapter {
    val unspentOutputs: List<UnspentOutputInfo>
    val balanceData: BalanceData
    val blockchainType: BlockchainType
    fun availableBalance(
        feeRate: FeeRate,
        address: String?,
        memo: String?,
        unspentOutputs: List<UnspentOutputInfo>?,
        pluginData: Map<Byte, IPluginData>?,
        changeToFirstInput: Boolean,
        utxoFilters: UtxoFilters
    ): BigDecimal

    fun minimumSendAmount(address: String?): BigDecimal?
    fun bitcoinFeeInfo(
        amount: BigDecimal,
        feeRate: FeeRate,
        address: String?,
        memo: String?,
        unspentOutputs: List<UnspentOutputInfo>?,
        pluginData: Map<Byte, IPluginData>?,
        changeToFirstInput: Boolean,
        filters: UtxoFilters
    ): BitcoinFeeInfo?

    fun validate(address: String, pluginData: Map<Byte, IPluginData>?)

    suspend fun send(
        amount: BigDecimal,
        address: String,
        memo: String?,
        feeRate: FeeRate,
        unspentOutputs: List<UnspentOutputInfo>?,
        pluginData: Map<Byte, IPluginData>?,
        transactionSorting: TransactionDataSortMode?,
        rbfEnabled: Boolean,
        changeToFirstInput: Boolean,
        utxoFilters: UtxoFilters
    ): BitcoinSendResult

    /** [transactionHash] is the canonical hash ([BitcoinSendResult.canonicalHashReversedHex]). */
    fun isTransactionInSendQueue(transactionHash: String): Boolean

    fun satoshiToBTC(value: Long): BigDecimal
}

interface OfflineSignRequest

interface OfflineTransactionAdapter<out T> {
    suspend fun signOffline(request: OfflineSignRequest): T

    suspend fun broadcastRawTransaction(
        rawTransactionHex: String,
        metadata: OfflineBroadcastMetadata? = null,
    ): BroadcastRawTransactionResult
}

interface OfflineTransactionStatusAdapter {
    suspend fun transactionExists(txHash: String): Boolean
}

data class BroadcastRawTransactionResult(
    val txHash: String,
    val status: BroadcastRawTransactionStatus,
)

enum class BroadcastRawTransactionStatus {
    // OutcomeUnknown: the node may or may not have received the transaction.
    Submitted, Queued, AlreadyKnown, SeqnoConsumed, OutcomeUnknown
}

sealed interface OfflineBroadcastMetadata {
    data class Solana(
        val blockHash: String,
        val lastValidBlockHeight: Long,
    ) : OfflineBroadcastMetadata

    data class Ton(
        val validUntil: Long,
        val senderAddress: String,
        val seqno: Int,
    ) : OfflineBroadcastMetadata

    data class Tron(
        val expiration: Long,
    ) : OfflineBroadcastMetadata

    data class Stellar(
        val sourceAccountId: String,
        val sequenceNumber: Long,
        val validUntil: Long,
    ) : OfflineBroadcastMetadata

    data class Zcash(
        val txHash: String,
    ) : OfflineBroadcastMetadata
}

data class OfflineBitcoinSignRequest(
    val amount: BigDecimal,
    val address: String,
    val memo: String?,
    val feeRate: FeeRate,
    val unspentOutputs: List<UnspentOutputInfo>?,
    val pluginData: Map<Byte, IPluginData>?,
    val transactionSorting: TransactionDataSortMode?,
    val rbfEnabled: Boolean,
    val changeToFirstInput: Boolean,
    val utxoFilters: UtxoFilters,
) : OfflineSignRequest

data class SignedOfflineBitcoinTransaction(
    val rawHex: String,
    val txHash: String,
    val inputOutpoints: List<OfflineTransactionOutpoint>,
)

data class OfflineEvmSignRequest(
    val transactionData: TransactionData,
    val gasPrice: GasPrice,
    val gasLimit: Long,
    val nonce: Long?,
) : OfflineSignRequest

data class SignedOfflineEvmTransaction(
    val rawHex: String,
    val txHash: String,
)

data class OfflineSolanaSignRequest(
    val amount: BigDecimal,
    val address: String,
) : OfflineSignRequest

data class SignedOfflineSolanaTransaction(
    val rawHex: String,
    val txHash: String,
    val fee: BigDecimal,
    val blockHash: String,
    val lastValidBlockHeight: Long,
)

data class OfflineTonSignRequest(
    val amount: BigDecimal,
    val address: FriendlyAddress,
    val memo: String?,
    val encryptFor: PublicKeyEd25519?,
    val seqno: Int,
    val validUntil: Long, // unix seconds
    val fee: BigDecimal,
) : OfflineSignRequest

data class TonOfflineAnchor(
    val seqno: Int,
    val unixTimeSeconds: Long,
)

data class SignedOfflineTonTransaction(
    val rawHex: String,
    val txHash: String,
    val fee: BigDecimal,
    val validUntil: Long,
    val senderAddress: String,
    val seqno: Int,
)

data class OfflineTronSignRequest(
    val createdTransaction: CreatedTransaction,
) : OfflineSignRequest

data class SignedOfflineTronTransaction(
    val rawHex: String,
    val txHash: String,
    val expiration: Long,
)

data class OfflineStellarSignRequest(
    val amount: BigDecimal,
    val address: String,
    val memo: String?,
) : OfflineSignRequest

interface SignedOfflineMemoTransaction {
    val rawHex: String
    val txHash: String
    val fee: BigDecimal
}

data class SignedOfflineStellarTransaction(
    override val rawHex: String,
    override val txHash: String,
    override val fee: BigDecimal,
    val sourceAccountId: String,
    val sequenceNumber: Long,
    val validUntil: Long,
) : SignedOfflineMemoTransaction

data class OfflineThorchainSignRequest(
    val amount: BigDecimal,
    val address: String,
    val memo: String?,
) : OfflineSignRequest

data class SignedOfflineThorchainTransaction(
    override val rawHex: String,
    override val txHash: String,
    override val fee: BigDecimal,
) : SignedOfflineMemoTransaction

data class OfflineMoneroSignRequest(
    val amount: BigDecimal,
    val address: String,
    val memo: String?,
) : OfflineSignRequest

data class SignedOfflineMoneroTransaction(
    val rawHex: String,
    val txHash: String,
    val fee: BigDecimal,
)

data class OfflineZcashSignRequest(
    val amount: BigDecimal,
    val address: String,
    val memo: String,
    val allowPublicOutput: Boolean = false,
) : OfflineSignRequest

data class SignedOfflineZcashTransaction(
    val rawHex: String,
    val txHash: String,
    val fee: BigDecimal,
)
/** [uid] matches the history record; [canonicalHashReversedHex] identifies the transaction in the kit and the network. */
data class BitcoinSendResult(val uid: String, val canonicalHashReversedHex: String)

data class TransactionDeliveryInfo(
    val stage: Stage,
    val connectedPeers: Int,
    val readyPeers: Int,
    /** A live local replacement (speed-up or cancel) supersedes this transaction. */
    val replaced: Boolean = false,
) {
    enum class Stage { NotFound, Pending, InNetwork, Confirmed, Invalid }
}

sealed interface RebroadcastOutcome {
    /** [recipients] is the number of peers offered the transaction; null when the API accepted it. */
    data class Submitted(val recipients: Int?) : RebroadcastOutcome

    /** Nothing sent now; the kit retries automatically while the network is active. */
    data object NoRecipients : RebroadcastOutcome

    data object InNetwork : RebroadcastOutcome

    data object NotPending : RebroadcastOutcome

    data class Failed(val error: Throwable) : RebroadcastOutcome
}

interface ISendEthereumAdapter : IBalanceAdapter {
    val evmTransactionRepository: EvmTransactionRepository

    fun getTransactionData(amount: BigDecimal, address: Address): TransactionData
}

interface ISendSolanaAdapter: IBalanceAdapter {
    suspend fun send(amount: BigDecimal, to: SolanaAddress): FullTransaction
    suspend fun send(rawTransaction: ByteArray): FullTransaction
    fun estimateFee(rawTransaction: ByteArray): BigDecimal
}

interface IMoneroHardwareWalletAdapter {
    val hardwareWallet: Boolean
    val spendReadiness: StateFlow<MoneroSpendReadiness>

    suspend fun refreshHardwareKeyImages()
    suspend fun fullWalletRecovery()
}

fun Throwable.isEligibleForMoneroFullWalletRecovery(): Boolean =
    this is HardwareWalletOperationException && error == HardwareWalletErrorCode.Protocol

interface ISendMoneroAdapter :
    IBalanceAdapter,
    OfflineTransactionAdapter<SignedOfflineMoneroTransaction>,
    IMoneroHardwareWalletAdapter {

    suspend fun send(amount: BigDecimal, address: String, memo: String?): String
    suspend fun estimateFee(amount: BigDecimal, address: String, memo: String?): BigDecimal

    /** Reads wallet history: call off the main thread. Null when nothing awaits confirmations. */
    fun unlockProgress(): MoneroUnlockProgress?
}

/** Progress of the awaiting funds that unlock last. */
data class MoneroUnlockProgress(val confirmations: Int, val requiredConfirmations: Int) {
    val remainingBlocks: Int get() = requiredConfirmations - confirmations
    val minutesLeft: Int get() = remainingBlocks * MONERO_BLOCK_MINUTES

    private companion object {
        const val MONERO_BLOCK_MINUTES = 2
    }
}

interface IMoneroReceiveAdapter : IReceiveAdapter, IMoneroHardwareWalletAdapter {
    suspend fun getSubaddresses(): List<MoneroSubaddressInfo>
    suspend fun createNewSubaddress(): String
    suspend fun displayAddressOnDevice(addressIndex: Int)
}

/**
 * [requiredTon] is all TON the transaction debits: the attached value plus every fee.
 * [nftNotTransferred] is set when the emulated NFT transfer does not hand the item to the recipient.
 */
data class TonFeeEstimate(
    val fee: BigDecimal,
    val requiredTon: BigDecimal,
    val nftNotTransferred: Boolean = false,
)

/**
 * [broadcast] holds the addresses whose transaction was handed to the node; [error] stopped the rest.
 * The outcome of the transaction that failed is unknown: the node may have accepted it.
 */
data class NftBroadcastResult(val broadcast: List<String>, val error: Throwable?)

interface ISendTonAdapter : IBalanceAdapter {
    /** False for wallets without a local private key (Ledger, Tangem card, watch-only). */
    val canEncryptComments: Boolean

    /** Transport errors are thrown. */
    suspend fun recipientCommentKey(address: FriendlyAddress): RecipientCommentKey

    /**
     * Signs without sending. A non-null [encryptFor] makes [memo] an encrypted comment readable only by that key's
     * owner and us; without a [seqno] the current one is requested.
     */
    suspend fun sign(
        amount: BigDecimal,
        address: FriendlyAddress,
        memo: String?,
        encryptFor: PublicKeyEd25519? = null,
        seqno: Int? = null,
    ): SignedTonMessage
    suspend fun signWithPayload(amount: BigInteger, address: String, payload: String): SignedTonMessage
    suspend fun send(message: SignedTonMessage)
    suspend fun estimateFee(
        amount: BigDecimal,
        address: FriendlyAddress,
        memo: String?,
        encryptFor: PublicKeyEd25519? = null,
    ): TonFeeEstimate
    suspend fun estimateFeeWithPayload(amount: BigInteger, address: String, payload: String): TonFeeEstimate
    suspend fun fetchOfflineAnchor(): TonOfflineAnchor
    suspend fun sendNftTransfer(
        nftAddress: String,
        address: FriendlyAddress,
        comment: String?,
        encryptFor: PublicKeyEd25519? = null,
    )
    suspend fun estimateNftTransferFee(
        nftAddress: String,
        address: FriendlyAddress,
        comment: String?,
        encryptFor: PublicKeyEd25519? = null,
    ): TonFeeEstimate
    suspend fun estimateDomainRenewalFee(nftAddresses: List<String>): TonFeeEstimate

    /** Sends one renewal message per domain, batched per transaction; stops at the first failure. */
    suspend fun renewDomains(nftAddresses: List<String>): NftBroadcastResult

    /** Blocking network call: run off the main thread. */
    fun resolveDomain(domain: String): FriendlyAddress?
}

interface ISendMemoAdapter : IBalanceAdapter {
    val sendFee: BigDecimal
    val sendFeeUpdatedFlow: Flow<Unit>
        get() = emptyFlow()
    fun validate(address: String)
    suspend fun getMinimumSendAmount(address: String) : BigDecimal?
    suspend fun send(amount: BigDecimal, address: String, memo: String?): String?
}

/** A native coin adapter whose balance is a default zero until its kit holds a balance. */
interface IBalanceFetchState {
    val balanceFetched: Boolean
}

interface INativeBalanceProvider {
    val nativeBalanceData: BalanceData
    val nativeBalanceUpdatedFlow: Flow<Unit>

    /** False while [nativeBalanceData] is a default zero: the native balance has not been fetched yet. */
    val nativeBalanceLoaded: Boolean
        get() = true
}

/** What sending this token costs in the chain's native coin. */
interface ITokenTransferCostEstimator {
    /** False where a transfer can be free (TRON: energy sponsored by the contract, free bandwidth). */
    val transferAlwaysCostsNative: Boolean
        get() = true

    suspend fun estimateTransferCost(): TokenTransferCost
}

/** [fee] is kept by the network; [requiredBalance] must be on the native balance to send. */
data class TokenTransferCost(val fee: BigDecimal, val requiredBalance: BigDecimal)

/** Balance as last read from the wallet store; null until it has been read, which is not zero. */
interface ILastKnownBalanceAdapter {
    val lastKnownBalanceData: BalanceData?
}

interface ISendTronAdapter : IBalanceAdapter {
    val trxBalanceData: BalanceData
    val accountResourcesFlow: StateFlow<AccountResources?>

    suspend fun refreshAccountResources()
    fun accountActivationFees(): List<Fee>

    suspend fun estimateFee(amount: BigDecimal, to: TronAddress): List<Fee>
    suspend fun estimateFee(transaction: CreatedTransaction): List<Fee>
    suspend fun estimateFee(contract: Contract): List<Fee>
    fun memoFee(transaction: CreatedTransaction): Fee.Memo?
    suspend fun send(amount: BigDecimal, to: TronAddress, feeLimit: Long?): String
    suspend fun send(contract: Contract, feeLimit: Long?): String
    suspend fun send(createdTransaction: CreatedTransaction): String
    fun isOwnAddress(address: TronAddress): Boolean

    suspend fun getNowBlock(): NowBlock
    fun buildOfflineTransaction(
        amount: BigDecimal,
        to: TronAddress,
        feeLimit: Long?,
        block: NowBlock,
        timestamp: Long,
        expiration: Long,
    ): CreatedTransaction
}
interface IFeeRateProvider {
    val feeRateChangeable: Boolean get() = false
    suspend fun getFeeRates() : FeeRates
}


interface ICoinManager {
    fun getToken(query: TokenQuery): Token?
}
