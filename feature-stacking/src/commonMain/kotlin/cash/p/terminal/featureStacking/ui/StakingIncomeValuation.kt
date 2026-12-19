package cash.p.terminal.featureStacking.ui

import cash.p.terminal.network.pirate.domain.enity.CoinPriceChart
import java.math.BigDecimal

enum class StakingChartDisplayMode { COINS, FIAT, BOTH }

internal const val MILLIS_IN_DAY = 86_400_000L

internal fun epochDay(timestampMillis: Long): Long = timestampMillis.floorDiv(MILLIS_IN_DAY)

/** One rate per UTC day; the earliest point wins so today's rate does not drift intraday. A rate <= 0 is missing. */
fun dailyRates(rates: List<CoinPriceChart>): Map<Long, BigDecimal> = rates
    .filter { it.price.signum() > 0 }
    .sortedBy { it.timestamp }
    .groupBy({ epochDay(it.timestamp) }, { it.price })
    .mapValues { it.value.first() }
