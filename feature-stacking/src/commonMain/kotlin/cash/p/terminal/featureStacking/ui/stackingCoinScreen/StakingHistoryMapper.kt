package cash.p.terminal.featureStacking.ui.stackingCoinScreen

import cash.p.terminal.network.pirate.domain.enity.PayoutStatus
import cash.p.terminal.network.pirate.domain.enity.PayoutType
import cash.p.terminal.network.pirate.domain.enity.Stake
import cash.p.terminal.network.pirate.domain.enity.StakePayout

private const val EXPLORER_TX_URL = "https://bscscan.com/tx/"

/** Formatted rows of one screen: every state update would otherwise format the whole history again. */
internal class StakingRowCache {
    private var context: Any? = null
    private val rows = mutableMapOf<Stake, StakingHistoryRowUi?>()

    /** [context] is everything besides the stake that a row depends on. */
    fun rows(stakes: List<Stake>, context: Any, toRow: (Stake) -> StakingHistoryRowUi?): List<StakingHistoryRowUi> {
        if (context != this.context) rows.clear()
        this.context = context
        return stakes.mapNotNull { stake -> rows.getOrPut(stake) { toRow(stake) } }
    }
}

internal fun StakingRaw.historyUi(
    format: StakingFormat,
    dates: StakingDateFormatter,
    nowMillis: Long,
    cache: StakingRowCache,
): StakingHistoryUi {
    val loaded = history.valueOrNull()
    val rowContext = format to dates.key(nowMillis)
    return StakingHistoryUi(
        rows = cache.rows(loaded?.rows.orEmpty(), rowContext) { it.toRow(format, dates, nowMillis) },
        loading = history is Remote.Loading,
        canLoadMore = loaded?.reachedEnd == false,
        nextPage = loaded?.nextPage ?: 1,
        loadingMore = historyLoadingMore,
        error = history is Remote.Failed || historyMoreFailed,
    )
}

private fun Stake.toRow(format: StakingFormat, dates: StakingDateFormatter, nowMillis: Long): StakingHistoryRowUi? {
    val kind = when (type) {
        PayoutType.INCOME -> StakingHistoryKind.ACCRUAL
        PayoutType.WITHDRAWAL -> StakingHistoryKind.PAYOUT
        PayoutType.UNKNOWN -> return null
    }
    val visible = !format.hidden
    val stage = payout.takeIf { kind == StakingHistoryKind.PAYOUT && visible }?.stage()
    val txId = payout?.txId.takeIf { stage != null }
    return StakingHistoryRowUi(
        id = id,
        kind = kind,
        day = dates.day(createdAt, nowMillis),
        amount = shownAmount(kind, format),
        fiat = format.fiat(amount),
        stage = stage,
        createdTime = dates.time(createdAt),
        sentTime = payout?.sentAt?.takeIf { stage != null }?.let { dates.timeAfter(it, createdAt) },
        confirmedTime = payout?.confirmedAt?.takeIf { stage != null }
            ?.let { dates.timeAfter(it, payout?.sentAt ?: createdAt) },
        stakedAmount = balance.takeIf { kind == StakingHistoryKind.ACCRUAL && visible }?.let(format::coins),
        txId = txId,
        explorerUrl = txId?.let { EXPLORER_TX_URL + it },
        expandable = visible,
    )
}

private fun Stake.shownAmount(kind: StakingHistoryKind, format: StakingFormat): String = when {
    format.hidden -> HIDDEN_VALUE
    kind == StakingHistoryKind.PAYOUT -> "+" + format.number(amount)
    else -> format.number(amount)
}

/** Legacy payouts and payouts without a status object have no status line. */
private fun StakePayout.stage(): StakingPayoutStage? = when (status) {
    PayoutStatus.QUEUED -> StakingPayoutStage.QUEUED
    PayoutStatus.PROCESSING -> StakingPayoutStage.PROCESSING
    PayoutStatus.SENT -> StakingPayoutStage.SENT
    PayoutStatus.CONFIRMED -> StakingPayoutStage.CONFIRMED
    PayoutStatus.UNKNOWN -> StakingPayoutStage.UNKNOWN
    PayoutStatus.LEGACY -> null
}
