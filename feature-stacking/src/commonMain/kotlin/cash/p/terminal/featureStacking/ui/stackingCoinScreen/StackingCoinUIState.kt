package cash.p.terminal.featureStacking.ui.stackingCoinScreen

import cash.p.terminal.featureStacking.ui.StakingChartDisplayMode
import cash.p.terminal.featureStacking.ui.staking.StackingType
import cash.p.terminal.network.pirate.domain.enity.MasternodeType
import cash.p.terminal.premium.domain.usecase.PremiumType
import cash.p.terminal.wallet.Token
import java.math.BigDecimal
import java.math.RoundingMode

internal const val HIDDEN_VALUE = "*****"

internal enum class StakingScreenKind { CONTENT, NO_COINS, DATA_UNAVAILABLE, NO_ADDRESS }

/** Everything the screen draws. Amounts, fiat and dates are display strings; hiding is already applied. */
internal data class StackingCoinUIState(
    val type: StackingType,
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val balanceHidden: Boolean = true,
    val isWatchAccount: Boolean = false,
    val token: Token? = null,
    val screen: StakingScreenKind = StakingScreenKind.CONTENT,
    val balance: StakingAmountUi? = null,
    val notice: StakingNoticeUi? = null,
    val summary: StakingSummaryUi? = null,
    val roi: StakingRoiUi = StakingRoiUi.Hidden,
    val premiumType: PremiumType = PremiumType.NONE,
    val daysPremiumLeft: Int = 0,
    val pool: StakingPoolUi? = null,
    val history: StakingHistoryUi = StakingHistoryUi(),
    val chart: StakingChartUi? = null,
    val showCalculator: Boolean = false,
    val calculatorPrefill: String = "",
) {
    val showPremium: Boolean
        get() = !balanceHidden && premiumType.isPremium() && type != StackingType.WDASH
}

internal data class StakingAmountUi(val coins: String, val fiat: String?)

/** Amounts are null while the balance is hidden: the screen then shows the text without numbers. */
internal sealed interface StakingNoticeUi {
    data class ToActivation(val remaining: String?, val balance: String?, val minimum: String) : StakingNoticeUi
    data class ToPayout(val remaining: String?, val accumulated: String?, val minimum: String) : StakingNoticeUi
    data object WaitingFirstAccrual : StakingNoticeUi
}

internal sealed interface StakingRoiUi {
    data class Percent(val text: String) : StakingRoiUi
    data object Calculating : StakingRoiUi
    data object Hidden : StakingRoiUi
}

/** [totalIncome] and [unpaid] are null for a balance below the minimum: the screen shows a dash. */
internal data class StakingSummaryUi(
    val totalIncome: StakingAmountUi?,
    val unpaid: StakingAmountUi?,
    val nextAccrualHours: Int?,
    val nextPayout: String?,
)

internal sealed interface StakingDay {
    data object Today : StakingDay
    data object Yesterday : StakingDay
    data class Date(val text: String) : StakingDay
}

internal enum class StakingHistoryKind { ACCRUAL, PAYOUT }

internal enum class StakingPayoutStage { QUEUED, PROCESSING, SENT, CONFIRMED, UNKNOWN }

/** [stage] is null for an accrual, a legacy payout and a payout without a status object. */
internal data class StakingHistoryRowUi(
    val id: Long,
    val kind: StakingHistoryKind,
    val day: StakingDay,
    val amount: String,
    val fiat: String?,
    val stage: StakingPayoutStage?,
    val createdTime: String,
    val sentTime: String?,
    val confirmedTime: String?,
    val stakedAmount: String?,
    val txId: String?,
    val explorerUrl: String?,
    val expandable: Boolean,
)

internal data class StakingHistoryUi(
    val rows: List<StakingHistoryRowUi> = emptyList(),
    val loading: Boolean = false,
    val canLoadMore: Boolean = false,
    val nextPage: Int = 1,
    val loadingMore: Boolean = false,
    val error: Boolean = false,
) {
    val isEmpty get() = rows.isEmpty() && !loading && !canLoadMore && !error
}

internal enum class ChartStatus { LOADING, ERROR, READY }

/** [points] keep their timestamps; with a hidden balance the values are scaled to 0..1 so only the shape is left. */
internal data class StakingChartWindowUi(
    val status: ChartStatus,
    val points: List<StakingChartPoint> = emptyList(),
    val noEstimate: Boolean = false,
)

internal data class StakingChartUi(
    val window: StakingChartWindow,
    val unit: StakingChartDisplayMode,
    val hidden: Boolean,
    val windows: Map<StakingChartWindow, StakingChartWindowUi>,
    val labels: StakingChartLabels,
) {
    val current: StakingChartWindowUi
        get() = windows[window] ?: StakingChartWindowUi(ChartStatus.LOADING)

    /** Change of the point at [index] since the first point of the window; null when hidden or undefined. */
    fun changePercent(index: Int, mode: StakingChartDisplayMode = unit): BigDecimal? {
        val points = current.points
        if (hidden || index !in points.indices) return null
        val first = points.first().valueFor(mode) ?: return null
        val value = points[index].valueFor(mode) ?: return null
        if (first.signum() == 0) return null
        return ((value - first) * BigDecimal(100)).divide(first, 2, RoundingMode.HALF_UP)
    }

    private fun StakingChartPoint.valueFor(mode: StakingChartDisplayMode) =
        if (mode == StakingChartDisplayMode.FIAT) fiat else coins
}

internal sealed interface StakingPoolUi {
    data object Loading : StakingPoolUi
    data object Error : StakingPoolUi

    /** [share] is the user's part of the pool; null with a zero or hidden balance, the screen shows [PoolCounts.total]. */
    data class Data(
        val nodes: List<PoolNodeUi>,
        val counts: PoolCounts,
        val status: PoolStatus,
        val locked: String?,
        val share: String?,
    ) : StakingPoolUi
}

internal data class PoolNodeUi(
    val type: MasternodeType,
    val number: Int?,
    val status: PoolNodeStatus,
    val locked: String?,
    val nextPayment: String?,
)
