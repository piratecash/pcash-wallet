package cash.p.terminal.featureStacking.ui.stackingCoinScreen

import cash.p.terminal.network.pirate.domain.enity.Masternode
import cash.p.terminal.network.pirate.domain.enity.MasternodeReserves
import java.math.BigDecimal
import java.math.RoundingMode

private const val SHARE_SCALE = 4
private const val COLLATERAL_DIGITS = 8

internal fun Remote<MasternodeReserves>.poolUi(
    format: StakingFormat,
    dates: StakingDateFormatter,
    balance: BigDecimal,
): StakingPoolUi = when (this) {
    Remote.Loading -> StakingPoolUi.Loading
    Remote.Failed -> StakingPoolUi.Error
    is Remote.Ready -> {
        val counts = poolCounts(value.nodes)
        StakingPoolUi.Data(
            nodes = value.nodes.map { it.toUi(format, dates) },
            counts = counts,
            status = poolStatus(counts),
            locked = value.lockedTotal?.let(format::collateral),
            share = poolShare(format, balance, value.lockedTotal),
        )
    }
}

private fun StakingFormat.collateral(value: BigDecimal): String =
    numberFormatter.format(value, 0, COLLATERAL_DIGITS, suffix = " DASH")

private fun poolShare(format: StakingFormat, balance: BigDecimal, locked: BigDecimal?): String? {
    if (format.hidden || balance.signum() <= 0) return null
    if (locked == null || locked.signum() <= 0) return null
    val percent = (balance * BigDecimal(100)).divide(locked, SHARE_SCALE, RoundingMode.HALF_UP)
    return format.numberFormatter.format(percent, 0, SHARE_SCALE, suffix = "%")
}

private fun Masternode.toUi(format: StakingFormat, dates: StakingDateFormatter): PoolNodeUi {
    val poolStatus = status.toPoolStatus()
    return PoolNodeUi(
        type = type,
        number = number(),
        status = poolStatus,
        locked = collateral?.let(format::collateral),
        nextPayment = nextPayment.takeIf { poolStatus == PoolNodeStatus.QUEUED }
            ?.let { dates.poolDate(it.toEpochMilliseconds()) },
    )
}
