package cash.p.terminal.modules.transactionInfo

import cash.p.terminal.core.TransactionDeliveryInfo
import cash.p.terminal.core.TransactionDeliveryInfo.Stage
import cash.p.terminal.core.managers.TransactionAdapterManager
import org.jetbrains.compose.resources.StringResource
import org.koin.core.scope.Scope
import cash.p.terminal.core.adapters.EvmTransactionsAdapter
import io.horizontalsystems.core.entities.CurrencyValue
import cash.p.terminal.entities.LastBlockInfo
import cash.p.terminal.entities.SwapDuration
import cash.p.terminal.entities.transactionrecords.TransactionRecord
import cash.p.terminal.entities.transactionrecords.bitcoin.BitcoinTransactionRecord
import cash.p.terminal.modules.offline.walletFor
import cash.p.terminal.modules.transactions.AmlStatus
import cash.p.terminal.modules.transactions.poison_status.PoisonStatus
import cash.p.terminal.modules.transactions.TransactionItem
import cash.p.terminal.modules.transactions.TransactionStatus
import cash.p.terminal.network.changenow.domain.entity.TransactionStatusEnum
import cash.p.terminal.modules.swapprogress.SupportContact
import cash.p.terminal.modules.swapprogress.SwapProgressSummary
import cash.p.terminal.network.swaprepository.SwapProvider
import cash.p.terminal.ui_compose.ColoredValue
import cash.p.terminal.wallet.IWalletManager
import io.horizontalsystems.core.entities.BlockchainType
import java.math.BigDecimal
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Transactions_Completed
import cash.p.terminal.resources.Transactions_Failed
import cash.p.terminal.resources.Transactions_Pending
import cash.p.terminal.resources.Transactions_Processing

object TransactionInfoModule {

    data class ExplorerData(
        val title: String,
        val url: String?,
    )
}

sealed class TransactionStatusViewItem(val name: StringResource) {
    object Pending : TransactionStatusViewItem(Res.string.Transactions_Pending)

    //progress in 0.0 .. 1.0
    class Processing(val progress: Float) : TransactionStatusViewItem(Res.string.Transactions_Processing)
    object Completed : TransactionStatusViewItem(Res.string.Transactions_Completed)
    object Failed : TransactionStatusViewItem(Res.string.Transactions_Failed)
}

data class TransactionInfoItem(
    val record: TransactionRecord,
    val externalStatus: TransactionStatus?,
    val lastBlockInfo: LastBlockInfo?,
    val explorerData: List<TransactionInfoModule.ExplorerData>,
    val rates: Map<String, CurrencyValue>,
    val hideAmount: Boolean,
    val transactionStatusUrl: Pair<String, String>? = null,
    // Swap provider amount fields
    val swapAmountOut: BigDecimal? = null,
    val swapAmountOutReal: BigDecimal? = null,
    val swapAmountIn: BigDecimal? = null,
    val swapCoinCodeOut: String? = null,
    val swapCoinCodeIn: String? = null,
    val swapCoinUidOut: String? = null,
    val swapCoinUidIn: String? = null,
    val swapBlockchainTypeOut: BlockchainType? = null,
    // AML status
    val amlStatus: AmlStatus? = null,
    val swapProvider: SwapProvider? = null,
    // Unstoppable sub-provider api id, so the details screen shows the concrete provider (e.g. Near)
    // instead of the aggregator name.
    val swapSubProviderId: String? = null,
    val swapTransactionId: String? = null,
    // The provider's own order id behind our backend: the one its support knows.
    val swapExternalId: String? = null,
    val fixedRate: Boolean = false,
    val swapTransactionStatus: TransactionStatusEnum? = null,
    val swapDuration: SwapDuration? = null,
    val swapDate: Long? = null,
    val swapProgress: SwapProgressSummary? = null,
    val swapSupportContacts: List<SupportContact> = emptyList(),
    val poisonStatus: PoisonStatus = PoisonStatus.BLOCKCHAIN,
    val offlineStatus: ColoredValue? = null,
    // Record equality identifies the transaction, not changes to its status or details.
    val recordRevision: Long = 0,
    /** Null hides the rescan row: this network cannot re-read a transaction. */
    val rescanState: TransactionRescanState? = null,
    /** Live kit state; refreshed apart from [record], which it never replaces. */
    val delivery: TransactionDeliveryInfo? = null,
) {
    private val bitcoinRecord: BitcoinTransactionRecord? get() = record as? BitcoinTransactionRecord

    val canRebroadcast: Boolean
        get() = bitcoinRecord?.canRebroadcast == true && delivery?.stage == Stage.Pending && !delivery.replaced

    val canSendOffline: Boolean
        get() = bitcoinRecord?.showRawTransaction == true && delivery?.replaced == false &&
            (delivery.stage == Stage.Pending || delivery.stage == Stage.Invalid)

    val removedFromWallet: Boolean
        get() = delivery?.stage == Stage.NotFound

    /** From this moment an unfinished fixed-rate swap counts as delayed; null for any other transaction. */
    val fixedRateDelayedFrom: Instant?
        get() = swapDate?.takeIf { fixedRate }?.let { Instant.fromEpochMilliseconds(it) + FIXED_RATE_USUAL_DURATION }
}

private val FIXED_RATE_USUAL_DURATION = 30.minutes

enum class TransactionRescanState { Available, Running, AwaitingConfirmation, Offline }

enum class TransactionRescanResult { Updated, Unchanged, Failed }

val BlockchainType.resendable: Boolean
    get() =
        when (this) {
            BlockchainType.Optimism,
            BlockchainType.Base,
            BlockchainType.ZkSync,
            BlockchainType.RobinhoodChain,
            BlockchainType.ArbitrumOne -> false
            else -> true
        }

fun Scope.transactionInfoViewModel(transactionItem: TransactionItem): TransactionInfoViewModel {
    val transactionSource = transactionItem.record.source
    val adapter = get<TransactionAdapterManager>().getAdapter(transactionSource)
    val service = TransactionInfoService(
        initialTransactionRecord = transactionItem.record,
        userSwapTransactionId = transactionItem.changeNowTransactionId,
        walletUid = transactionItem.walletUid,
        adapter = adapter,
        marketKit = get(),
        currencyManager = get(),
        updateSwapProviderTransactionsStatusUseCase = get(),
        swapProviderTransactionsStorage = get(),
        unstoppableRepository = get(),
        dispatcherProvider = get(),
        transactionStatusUrl = transactionItem.transactionStatusUrl,
        offlineStatus = transactionItem.offlineStatus,
    )
    val wallet = get<IWalletManager>().walletFor(transactionSource.blockchain.type)
    val factory = TransactionInfoViewItemFactory(
        offlineOperationGate = get(),
        wallet = wallet,
        blockchainType = transactionSource.blockchain.type,
        evmKitWrapper = (adapter as? EvmTransactionsAdapter)?.evmKitWrapper,
        platformOperationSupport = get(),
        unstoppableProviderTitles = get(),
        walletUid = transactionItem.walletUid,
    )

    return TransactionInfoViewModel(
        service = service,
        factory = factory,
        contactsRepository = get(),
        balanceHiddenManager = get(),
        pendingTransactionRepository = get(),
        poisonAddressManager = get(),
        addressLabelManager = get(),
        offlineOperationGate = get(),
        transactionSettings = get(),
        wallet = wallet,
    )
}
