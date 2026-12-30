package cash.p.terminal.modules.emergencytransfer

import cash.p.terminal.core.ICoinManager
import cash.p.terminal.core.TransactionMaybeSentException
import cash.p.terminal.core.managers.LocallyCreatedTransactionRepository
import cash.p.terminal.core.managers.NotBroadcastException
import cash.p.terminal.core.managers.PendingTransactionRegistrar
import cash.p.terminal.core.managers.broadcasting
import cash.p.terminal.entities.PendingTransactionDraft
import cash.p.terminal.wallet.AdapterState
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.entities.BalanceData
import cash.p.terminal.wallet.entities.nativeTokenQuery
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.withTimeoutOrNull
import java.math.BigDecimal
import kotlin.time.Duration.Companion.seconds

/** High fee level: the recommended price doubled, where the network lets the sender choose. */
internal const val HIGH_FEE_MULTIPLIER = 2

private val BALANCE_REFRESH_TIMEOUT = 60.seconds

/** For senders whose send needs nothing beyond the quote itself. */
internal data object NoSendParams : SendParams

/** Null when the adapter can quote now. */
internal fun AdapterState.skipReason(): SkipReason? = when (this) {
    AdapterState.Synced -> null
    AdapterState.Paused -> SkipReason.Offline
    is AdapterState.NotSynced -> SkipReason.NotSynced
    else -> SkipReason.Syncing
}

/** Coins the wallet holds but cannot spend now: time-locked, not relayed, unconfirmed. */
internal val BalanceData.lockedAmount: BigDecimal
    get() = total - available

/** Nothing spendable: [lockedReason] when everything there is held back, else too little to pay a fee. */
internal fun nothingToSend(spendable: BigDecimal, locked: BigDecimal, lockedReason: SkipReason = SkipReason.Locked) =
    AssetState.Skipped(if (spendable.signum() == 0 && locked.signum() > 0) lockedReason else SkipReason.BelowFee)

/** The coin that pays the wallet's fees: on TON, the native coin of the same wallet version. */
internal fun ICoinManager.feeToken(wallet: Wallet): Token? = getToken(wallet.token.nativeTokenQuery)

/** A token moves its whole balance; its fee is paid in the native coin, which must hold [Quote.Ready.nativeCost]. */
internal fun Quote.Ready.tokenQuote(nativeBalance: BigDecimal): Quote = when {
    amount.signum() <= 0 -> AssetState.Skipped(SkipReason.BelowFee)
    nativeBalance < nativeCost -> AssetState.Skipped(SkipReason.NotEnoughForFee, feeToken.coin.code)
    else -> this
}

/** [block]'s value or its failure; cancellation is never swallowed. Kits throw bare [Throwable]s too. */
internal suspend fun <T> outcomeOf(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Throwable) {
    Result.failure(e)
}

/** Null when [block] completed. */
internal suspend fun failureOf(block: suspend () -> Unit): Throwable? = outcomeOf(block).exceptionOrNull()

/** For steps that run before any byte reaches the network: their failure drops the pending row. */
internal suspend fun <T> beforeBroadcast(block: suspend () -> T): T =
    outcomeOf(block).getOrElse { throw NotBroadcastException(it) }

/** A node's error text may carry its URL and credentials: it is neither stored nor shown. */
internal fun errorOutcome() = AssetState.NotSent(SkipReason.Error)

/** A refusal that proves nothing was sent; [insufficientFunds] lets the engine quote a native coin once more. */
internal fun refusalOutcome(insufficientFunds: Boolean): AssetState.NotSent =
    if (insufficientFunds) AssetState.NotSent(SkipReason.InsufficientFunds) else errorOutcome()

/** The pending row the family's send screen registers; the fee is held back only when paid in this coin. */
internal fun Quote.Ready.pendingDraft(
    adapterManager: IAdapterManager,
    fromAddress: String,
    toAddress: String,
    txHash: String? = null,
) = PendingTransactionDraft(
    wallet = wallet,
    token = wallet.token,
    amount = amount,
    fee = fee.takeIf { feeToken == wallet.token },
    sdkBalanceAtCreation = adapterManager.getBalanceAdapterForWallet(wallet)?.balanceData?.available ?: amount,
    fromAddress = fromAddress,
    toAddress = toAddress,
    txHash = txHash,
)

/** A send held by a pending row: its [result], or a [failure] that left nothing on the network only if proven so. */
internal class TrackedSend<T : Any>(val result: T?, val failure: Throwable?, private val notBroadcast: Boolean) {
    fun failureOutcome(insufficientFunds: Boolean = false): SendOutcome = if (notBroadcast) {
        refusalOutcome(insufficientFunds)
    } else {
        AssetState.Unacknowledged(listOfNotNull((failure as? TransactionMaybeSentException)?.transactionHash))
    }
}

/** [send] marks failures that precede the broadcast with [NotBroadcastException]; any other one may hide a sent tx. */
internal suspend fun <T : Any> PendingTransactionRegistrar.trackedSend(
    draft: PendingTransactionDraft,
    txId: (T) -> String,
    send: suspend () -> T,
): TrackedSend<T> {
    var started = false
    var notBroadcast = false
    var result: T? = null
    val failure = failureOf {
        broadcasting(draft) {
            started = true
            val sent = try {
                send()
            } catch (e: NotBroadcastException) {
                notBroadcast = true
                throw e
            }
            result = sent
            txId(sent)
        }
    }
    return TrackedSend(result, failure, notBroadcast || !started)
}

/** History shows the transaction as ours; a bookkeeping failure must not change what the network got. */
internal suspend fun LocallyCreatedTransactionRepository.markSent(wallet: Wallet, txHash: String) {
    failureOf { markCreated(wallet, txHash) }
}

/** Waits, bounded, until [balance] leaves [before]: the next send of the account must see this one spent. */
internal suspend fun awaitBalanceChange(updates: Flow<Unit>, before: BigDecimal, balance: () -> BigDecimal): Boolean =
    awaitBalance(updates) { balance().compareTo(before) != 0 }

/** Waits, bounded, until a balance update makes [reached] true; true when it did. */
internal suspend fun awaitBalance(updates: Flow<Unit>, reached: () -> Boolean): Boolean =
    withTimeoutOrNull(BALANCE_REFRESH_TIMEOUT) { updates.onStart { emit(Unit) }.firstOrNull { reached() } } != null
