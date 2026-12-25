package cash.p.terminal.featureStacking.ui.stackingCoinScreen

import cash.p.terminal.network.pirate.domain.enity.Stake
import java.math.BigDecimal
import java.math.RoundingMode

private const val SHAPE_SCALE = 8

internal fun StakingRaw.chartUi(format: StakingFormat, dates: StakingDateFormatter, nowMillis: Long) = StakingChartUi(
    window = chartWindow,
    unit = chartUnit,
    hidden = format.hidden,
    windows = StakingChartWindow.entries.associateWith { windowUi(it, format.hidden, nowMillis) },
    labels = StakingChartLabels(format.hidden, format.ticker, format.currency, format.numberFormatter, dates),
)

private fun StakingRaw.windowUi(window: StakingChartWindow, hidden: Boolean, nowMillis: Long): StakingChartWindowUi {
    val rates = usdRates
    val source = if (window == StakingChartWindow.DAY) history else days
    if (source is Remote.Failed) return StakingChartWindowUi(ChartStatus.ERROR)
    if (source !is Remote.Ready || rates is Remote.Loading) return StakingChartWindowUi(ChartStatus.LOADING)
    val rows: List<Stake> = history.valueOrNull()?.rows.orEmpty()
    val points = stakingChartPoints(
        window = window,
        nowMillis = nowMillis,
        history = rows,
        days = days.valueOrNull().orEmpty(),
        usdRates = rates.valueOrNull().orEmpty(),
        usdToBase = usdToBase,
    )
    return StakingChartWindowUi(
        status = ChartStatus.READY,
        points = if (hidden) points.shaped() else points,
        noEstimate = points.any { it.fiat == null },
    )
}

/** Scales each series to 0..1: the curve keeps its shape, the amounts are gone. */
private fun List<StakingChartPoint>.shaped(): List<StakingChartPoint> {
    val coins = map { it.coins }
    val fiats = mapNotNull { it.fiat }
    return map { StakingChartPoint(it.timestampSec, it.coins.scaledIn(coins), it.fiat?.scaledIn(fiats)) }
}

private fun BigDecimal.scaledIn(series: List<BigDecimal>): BigDecimal {
    val min = series.min()
    val range = series.max() - min
    if (range.signum() == 0) return BigDecimal("0.5")
    return (this - min).divide(range, SHAPE_SCALE, RoundingMode.HALF_UP)
}
