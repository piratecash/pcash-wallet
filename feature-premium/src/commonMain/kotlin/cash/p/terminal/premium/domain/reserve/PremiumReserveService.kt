package cash.p.terminal.premium.domain.reserve

import cash.p.terminal.premium.domain.rule.Holdings
import cash.p.terminal.premium.domain.rule.PremiumCoin
import cash.p.terminal.premium.domain.rule.PremiumRule
import cash.p.terminal.premium.domain.rule.PremiumRuleStatus
import cash.p.terminal.wallet.Account
import java.math.BigDecimal
import java.math.BigInteger

/** Before the snapshot: [PROMO_OFF] turns Premium off at once, [SNAPSHOT_AT_RISK] only risks the early terms (trial). */
enum class PremiumLossKind { PREMIUM_OFF, LEGACY_GONE, PROMO_OFF, SNAPSHOT_AT_RISK, UNKNOWN_PRICE, UNVERIFIED }

/** [units] of [coin] leave the sender; [returned] arrives at [receiver], null meaning the sender itself. */
data class PremiumSpend(
    val coin: PremiumCoin,
    val units: BigInteger,
    val returned: Holdings = Holdings.ZERO,
    val receiver: String? = null,
) {
    internal fun delta(sender: String?): Holdings {
        val toSender = receiver == null || (sender != null && receiver.equals(sender, ignoreCase = true))
        return Holdings.of(coin, units.negate()) + if (toSender) returned else Holdings.ZERO
    }

    companion object {
        /** No operation: the check then answers only the free amounts. */
        val NONE = PremiumSpend(PremiumCoin.PIRATE, BigInteger.ZERO)
    }
}

/**
 * [loss] is null when the spend keeps everything. [free] is, per coin, the largest debit that keeps the reserve: the
 * one number Max, the hint and the Reserve page show, missing when unknown. [live] is null when unverified;
 * [prices] (today's, a missing one null) are empty then, and before the snapshot unless both old thresholds are met.
 * [after] is [live] with the spend and its credit to the sender.
 */
data class PremiumReserveCheck(
    val loss: PremiumLossKind?,
    val free: Map<PremiumCoin, BigInteger>,
    val live: Holdings?,
    val prices: Map<PremiumCoin, BigDecimal?> = emptyMap(),
    val snapshotMillis: Long? = null,
    val after: Holdings? = null,
    val safeFree: Map<PremiumCoin, BigInteger> = free,
    val senderAddress: String? = null,
    val status: PremiumRuleStatus? = null,
    val promo: Boolean = false,
    val trialActive: Boolean = false,
) {
    /** Whether [spend] would turn off Premium (or lose legacy terms after snapshot) against this snapshot. */
    fun wouldLose(spend: PremiumSpend): Boolean {
        val currentLive = live ?: return false
        val currentStatus = status ?: return false
        val delta = spend.delta(senderAddress)
        val afterSpend = currentLive + delta
        return when (currentStatus) {
            PremiumRuleStatus.NONE -> false
            PremiumRuleStatus.LEGACY -> if (promo && trialActive) false else !afterSpend.meetsLegacy()
            PremiumRuleStatus.ACTIVE -> if (trialActive) {
                false
            } else {
                delta.hasDecrease() && PremiumRule.bothWorthMinimumSync(afterSpend, prices) != true
            }
        }
    }

    companion object {
        val UNVERIFIED = PremiumReserveCheck(PremiumLossKind.UNVERIFIED, free = emptyMap(), live = null)
    }
}

/** What a spend from one wallet does to the Premium of that wallet's own address. */
interface PremiumReserveService {
    /** Null when the account takes no part in Premium. */
    suspend fun check(
        account: Account,
        spend: PremiumSpend,
        budgetMs: Long = DEFAULT_CHECK_TIMEOUT_MS,
    ): PremiumReserveCheck?

    companion object {
        const val DEFAULT_CHECK_TIMEOUT_MS = 20_000L
    }
}

/** Transactions the account's BSC kit has sent from [address] and not yet seen mined. */
interface PremiumPendingTransactions {
    suspend fun hasUnminedSpend(accountId: String, address: String): Boolean

    /** Approve transaction hashes from [address] keyed by nonce for [nonces], pending or recently confirmed. */
    suspend fun approveTxHashes(accountId: String, address: String, nonces: LongRange): Map<Long, Set<String>>
}
