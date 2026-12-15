package cash.p.terminal.premium.domain.status

import cash.p.terminal.premium.domain.rule.Holdings
import cash.p.terminal.premium.domain.rule.PremiumCoin
import cash.p.terminal.premium.domain.rule.PremiumRule
import cash.p.terminal.premium.domain.rule.PremiumRuleStatus
import cash.p.terminal.premium.domain.rule.UNITS_PER_COIN
import java.math.BigDecimal
import java.math.BigInteger

/**
 * What the Premium page shows for one wallet. [status] and [holdings] are null while unknown and nothing is
 * stored; [beforeSnapshot] is null when the chain could not be read.
 */
data class PremiumOverview(
    val address: String?,
    val beforeSnapshot: Boolean?,
    val status: PremiumRuleStatus?,
    val holdings: Holdings?,
    val legacyPirateOk: Boolean,
    val legacyCosaOk: Boolean,
    val legacyLost: Boolean,
    val activatedDay: Long?,
    val trial: PremiumTrialView?,
    val today: PremiumDayPrices,
    val countdown: PromoCountdownInputs?,
    /** Its balance could not be read, so [holdings] has a zero for it that must not be shown. */
    val unreadCoin: PremiumCoin? = null,
)

/** [daysLeft] 0 is the "trial used" marker. */
data class PremiumTrialView(val daysLeft: Int, val checkedAtMillis: Long) {
    val used: Boolean get() = daysLeft == 0
}

/** USD prices at 00:00 UTC of [dayEpochSeconds]; a missing one is null. */
data class PremiumDayPrices(val dayEpochSeconds: Long, val prices: Map<PremiumCoin, BigDecimal?>) {
    /** Whole coins worth $100, null while the price is unknown. */
    fun requiredCoins(coin: PremiumCoin): BigInteger? = prices[coin]?.let(PremiumRule::requiredCoins)

    /** Whole coins still to buy for [coin]'s half of the new terms; null while the price is unknown. */
    fun missingCoins(coin: PremiumCoin, heldUnits: BigInteger): BigInteger? {
        val price = prices[coin] ?: return null
        if (PremiumRule.worthMinimum(heldUnits, price)) return BigInteger.ZERO
        return PremiumRule.requiredCoins(price) - heldUnits / UNITS_PER_COIN
    }
}

/** Inputs of the promo countdown: (snapshot − head) blocks of [averageBlockMillis] after [headTimestamp]. */
data class PromoCountdownInputs(
    val snapshotBlock: Long,
    val headBlock: Long,
    val finalizedBlock: Long,
    val headTimestamp: Long,
    val averageBlockMillis: Long,
) {
    val approximateSnapshotMillis: Long
        get() = headTimestamp * MILLIS_PER_SECOND + (snapshotBlock - headBlock).coerceAtLeast(0) * averageBlockMillis
}

private const val MILLIS_PER_SECOND = 1000L
