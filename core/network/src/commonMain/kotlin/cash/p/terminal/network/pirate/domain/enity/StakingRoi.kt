package cash.p.terminal.network.pirate.domain.enity

import java.math.BigDecimal

enum class StakingRoiStatus { AVAILABLE, NOT_CALCULATED, UNAVAILABLE }

data class StakingRoi(
    val percent: BigDecimal?,
    val status: StakingRoiStatus,
)

/** The API omits a coin it has no ROI for. */
fun Map<String, StakingRoi>.roiFor(uid: String): StakingRoi =
    this[uid] ?: StakingRoi(percent = null, status = StakingRoiStatus.UNAVAILABLE)
