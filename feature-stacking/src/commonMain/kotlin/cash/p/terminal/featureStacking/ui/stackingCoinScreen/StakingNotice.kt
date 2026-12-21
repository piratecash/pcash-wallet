package cash.p.terminal.featureStacking.ui.stackingCoinScreen

import cash.p.terminal.featureStacking.ui.staking.StackingType
import cash.p.terminal.network.pirate.domain.enity.InvestmentData
import java.math.BigDecimal

private const val INSUFFICIENT_BALANCE_REASON = "insufficient_balance"

internal sealed interface StakingNotice {
    data class ToActivation(val remaining: BigDecimal, val balance: BigDecimal) : StakingNotice
    data class ToPayout(val remaining: BigDecimal, val accumulated: BigDecimal) : StakingNotice

    /** Staking is on, or its state is not recognised, and nothing has been accrued yet. */
    data object WaitingFirstAccrual : StakingNotice
}

/** An address the server has never seen: its balance is blank, the adapter's one is the only known. */
internal fun unseenAddressData() = InvestmentData(
    balance = "", unrealizedValue = "0", unpaidBalance = "0", mint = "0", stakingActive = false,
)

/** [balance] is the screen balance: the server one lags behind a fresh transfer and would contradict the screen. */
internal fun stakingNotice(type: StackingType, compact: InvestmentData?, balance: BigDecimal?): StakingNotice? {
    compact ?: return null
    if (!compact.stakingActive) return compact.activationNotice(type, balance) ?: StakingNotice.WaitingFirstAccrual
    val unpaid = compact.unpaidBalance.toBigDecimalOrNull() ?: BigDecimal.ZERO
    val minimum = type.minStackingAmount.toBigDecimal()
    if (type == StackingType.WDASH && unpaid.signum() > 0 && unpaid < minimum) {
        return StakingNotice.ToPayout(minimum - unpaid, unpaid)
    }
    val income = compact.mint.toBigDecimalOrNull() ?: BigDecimal.ZERO
    val hasBalance = balance != null && balance.signum() > 0
    return StakingNotice.WaitingFirstAccrual.takeIf { hasBalance && income.signum() == 0 && unpaid.signum() == 0 }
}

private fun InvestmentData.activationNotice(type: StackingType, shown: BigDecimal?): StakingNotice.ToActivation? {
    if (shown == null || stakingInactiveReason !in listOf(null, INSUFFICIENT_BALANCE_REASON)) return null
    val remaining = type.minStackingAmount.toBigDecimal() - shown
    return StakingNotice.ToActivation(remaining, shown).takeIf { remaining.signum() > 0 }
}
