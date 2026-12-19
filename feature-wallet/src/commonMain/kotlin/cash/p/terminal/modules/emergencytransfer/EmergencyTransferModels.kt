package cash.p.terminal.modules.emergencytransfer

import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import io.horizontalsystems.core.entities.BlockchainType
import java.math.BigDecimal
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

enum class FeeLevel { Normal, High }

/** Why an asset is not moved; [retriable] decides whether "transfer the rest" can still help. */
enum class SkipReason(val retriable: Boolean) {
    NotEnoughForFee(true),
    BelowFee(false),
    Syncing(true),
    NotSynced(true),
    Unsupported(false),
    AddressCheckFailed(false),
    Locked(true),
    Offline(true),
    Error(true),
    SameAddress(false),
    Interrupted(true),
    AddressUnavailable(true),
    Busy(true),
    DestinationNotControlled(false),
    InsufficientFunds(true),

    /** The node had not counted the account's previous send yet; the engine sends once more after it has. */
    StaleSequence(true),

    /** The network now asks a higher fee than the user confirmed. */
    FeeIncreased(true),

    /** A retry found nothing left of the asset on the source. */
    NothingLeft(false),

    /** The transfer started before the network answered the quote. */
    NoResponse(true),

    /** The network keeps this part on the account for as long as the account exists. */
    NetworkReserve(false),

    /** The rest does not fit one transaction; the next run sends it. */
    TooManyCoins(true),
}

/** What the report asks the user to do with an asset left on the source. */
enum class ManualAction { RetryLater, TransferRest, SendManually, AvoidDestination }

/**
 * Where the destination itself is the problem, sending there by hand must never be suggested.
 * [canRetry]: "transfer the rest" is offered; without it, waiting does not help. Null: nothing the user can do.
 */
fun SkipReason.manualAction(canRetry: Boolean): ManualAction? = when (this) {
    SkipReason.NotEnoughForFee, SkipReason.Syncing, SkipReason.NotSynced, SkipReason.Locked, SkipReason.Offline,
    SkipReason.Error, SkipReason.Interrupted, SkipReason.Busy, SkipReason.InsufficientFunds,
    SkipReason.StaleSequence, SkipReason.FeeIncreased, SkipReason.NoResponse,
        -> if (canRetry) ManualAction.RetryLater else ManualAction.SendManually

    // Nothing to wait for but the sent part's confirmation.
    SkipReason.TooManyCoins -> if (canRetry) ManualAction.TransferRest else ManualAction.SendManually

    SkipReason.BelowFee, SkipReason.NothingLeft -> ManualAction.SendManually

    SkipReason.Unsupported, SkipReason.AddressCheckFailed, SkipReason.SameAddress, SkipReason.AddressUnavailable,
    SkipReason.DestinationNotControlled,
        -> ManualAction.AvoidDestination

    SkipReason.NetworkReserve -> null
}

sealed interface AssetState {
    /** [nativeCost]: what the send takes from the fee coin's balance, see [Quote.Ready.nativeCost]. */
    data class Planned(
        val amount: BigDecimal,
        val fee: BigDecimal,
        val feeToken: Token,
        val feeFiat: BigDecimal?,
        val nativeCost: BigDecimal = fee,
    ) : AssetState

    /** [detail]: the coin code for [SkipReason.NotEnoughForFee], the seconds left to wait for [SkipReason.Busy]. */
    data class Skipped(val reason: SkipReason, val detail: String? = null) : AssetState, Quote

    data object Sending : AssetState
    data class Sent(val txHashes: List<String>, val totals: SendTotals? = null) : SendOutcome
    data class Unacknowledged(val txHashes: List<String>, val totals: SendTotals? = null) : SendOutcome
    data class NotSent(val reason: SkipReason, val detail: String? = null) : SendOutcome
    data object Confirmed : AssetState
    data object NotConfirmed : AssetState

    /** A later TON message with seqno 0 took its place: only one of them can ever apply. */
    data object Replaced : AssetState
}

/** For [SkipReason.Busy]: how long until the network lets the asset be sent again. */
internal fun busyWait(reason: SkipReason, detail: String?): Duration? =
    detail?.takeIf { reason == SkipReason.Busy }?.toLongOrNull()?.seconds

/** The soonest a busy asset of the plan may be quoted again; null when none is busy. */
internal fun List<PlannedAsset>.busyWait(): Duration? =
    mapNotNull { (it.state as? AssetState.Skipped)?.let { skipped -> busyWait(skipped.reason, skipped.detail) } }
        .minOrNull()

/** How a send ended, by the evidence the network gave. */
sealed interface SendOutcome : AssetState

/** What the wallet built when it chose the inputs itself, as a Monero sweep does: it replaces the quoted values. */
data class SendTotals(val amount: BigDecimal, val fee: BigDecimal)

sealed interface Quote {
    /**
     * [amount] may be lowered by the engine before sending; [params] belong to the sender that quoted.
     * [nativeCost]: what the send takes from [feeToken]'s balance, a jetton's forward amount included.
     * [heldReason]: why [lockedAmount] stays; null derives it from the chain.
     */
    data class Ready(
        val wallet: Wallet,
        val address: String,
        val amount: BigDecimal,
        val fee: BigDecimal,
        val feeToken: Token,
        val lockedAmount: BigDecimal,
        val params: SendParams,
        val nativeCost: BigDecimal = fee,
        val heldReason: SkipReason? = null,
    ) : Quote
}

/** Family-specific data a sender needs to send what it quoted. */
interface SendParams

/** Lets the engine store a transaction id before the network can see the transaction. */
fun interface SignedTransactionRecorder {
    suspend fun recordSigned(txHash: String)
}

interface EmergencyAssetSender {
    fun supports(wallet: Wallet): Boolean

    /** [confirmed]: the params of the quote the user confirmed; its fee choice is kept, only amounts change. */
    suspend fun quote(wallet: Wallet, address: String, feeLevel: FeeLevel, confirmed: SendParams? = null): Quote
    suspend fun send(quote: Quote.Ready, recorder: SignedTransactionRecorder): SendOutcome
}

/**
 * One source wallet on the confirm screen: [state] is [AssetState.Planned] or [AssetState.Skipped].
 * [confirmedParams] are the planned quote's params, so the send keeps the fee the user saw.
 */
data class PlannedAsset(
    val wallet: Wallet,
    val destinationAddress: String?,
    val destinationTokenQueryId: String?,
    val destinationToken: Token?,
    val sourceAddress: String?,
    val state: AssetState,
    val lockedAmount: BigDecimal,
    val confirmedParams: SendParams? = null,
    val heldReason: SkipReason? = null,
) {
    /** Only Stellar holds a part back for good: its account reserve. */
    val lockedReason: SkipReason
        get() = heldReason ?: when (wallet.token.blockchainType) {
            BlockchainType.Stellar -> SkipReason.NetworkReserve
            else -> SkipReason.Locked
        }

    /** A size-capped send holds a part back even when its amount could not be computed. */
    val holdsPart: Boolean
        get() = lockedAmount.signum() > 0 || heldReason != null

    /** The asset pays its fee in itself: the native coin of its group. */
    val paysOwnFee: Boolean
        get() = (state as? AssetState.Planned)?.feeToken == wallet.token
}

/**
 * The plan so far, one asset per wallet in a stable order. A wallet in [quoting] has no quote yet, true once its
 * network has failed to answer: its asset is what a start records, not sent, for a later retry.
 * [answered]: the wallets whose quote this plan already has.
 */
data class PlanProgress(
    val assets: List<PlannedAsset>,
    val quoting: Map<Wallet, Boolean>,
    val answered: Set<Wallet> = emptySet(),
) {
    val complete: Boolean get() = quoting.isEmpty()
}

/** [transferId] is set when the rest of an earlier transfer is sent. */
data class EmergencyTransferPlan(
    val source: Account,
    val destination: Account,
    val isNewDestination: Boolean,
    val feeLevel: FeeLevel,
    val assets: List<PlannedAsset>,
    val transferId: String? = null,
)

/**
 * Assets by source token query id; [amounts] are what is being or was sent, once a send-time quote set them.
 * [preparationFailed]: the destination could not be prepared, nothing was sent or recorded.
 */
data class EmergencyTransferState(
    val transferId: String? = null,
    val assets: Map<String, AssetState> = emptyMap(),
    val amounts: Map<String, BigDecimal> = emptyMap(),
    val running: Boolean = false,
    val preparationFailed: Boolean = false,
)
