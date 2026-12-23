package cash.p.terminal.featureStacking.ui.stackingCoinScreen

import cash.p.terminal.featureStacking.ui.MILLIS_IN_DAY
import cash.p.terminal.featureStacking.ui.epochDay
import cash.p.terminal.network.pirate.domain.enity.PayoutType
import cash.p.terminal.network.pirate.domain.enity.PricePoint
import cash.p.terminal.network.pirate.domain.enity.Stake
import java.math.BigDecimal

/** Time windows ending now: last 24 hours, 7 days, 30 days, 12 months. */
internal enum class StakingChartWindow { DAY, WEEK, MONTH, YEAR }

/** [fiat] is null when any day of the point has no rate, not even a recent one: a partial sum would understate it. */
internal data class StakingChartPoint(
    val timestampSec: Long,
    val coins: BigDecimal,
    val fiat: BigDecimal?,
)

private const val HOURS_IN_DAY = 24L
private const val MAX_RATE_AGE_DAYS = 7L
private const val MONTHS_IN_YEAR = 12
private const val MILLIS_IN_HOUR = 3_600_000L

/** Income per interval, oldest first. Fiat is income x that day's USD rate x the current USD -> base rate. */
internal fun stakingChartPoints(
    window: StakingChartWindow,
    nowMillis: Long,
    history: List<Stake>,
    days: List<PricePoint>,
    usdRates: Map<Long, BigDecimal>,
    usdToBase: BigDecimal?,
): List<StakingChartPoint> {
    fun fiat(coins: BigDecimal, day: Long): BigDecimal? {
        if (coins.signum() == 0) return BigDecimal.ZERO
        val rate = usdRates.lastKnownOn(day) ?: return null
        return usdToBase?.let { coins * rate * it }
    }
    return when (window) {
        StakingChartWindow.DAY -> history.dayWindowPoints(nowMillis, ::fiat)
        StakingChartWindow.WEEK -> days.dailyPoints(nowMillis, 7, ::fiat)
        StakingChartWindow.MONTH -> days.dailyPoints(nowMillis, 30, ::fiat)
        StakingChartWindow.YEAR -> days.monthlyPoints(nowMillis, ::fiat)
    }
}

/** The server skips a day now and then: the rate of the closest earlier day stands in. */
private fun Map<Long, BigDecimal>.lastKnownOn(day: Long): BigDecimal? =
    (day downTo day - MAX_RATE_AGE_DAYS).firstNotNullOfOrNull { this[it] }

private fun List<Stake>.dayWindowPoints(
    nowMillis: Long,
    fiat: (BigDecimal, Long) -> BigDecimal?,
): List<StakingChartPoint> {
    val since = nowMillis - HOURS_IN_DAY * MILLIS_IN_HOUR
    return filter { it.type == PayoutType.INCOME && it.createdAt > since }
        .sortedBy { it.createdAt }
        .map { StakingChartPoint(it.createdAt / 1000, it.amount, fiat(it.amount, epochDay(it.createdAt))) }
}

/** The day still in progress is dropped unless it is the only one. */
private fun List<PricePoint>.dailyPoints(
    nowMillis: Long,
    dayCount: Int,
    fiat: (BigDecimal, Long) -> BigDecimal?,
): List<StakingChartPoint> {
    val today = epochDay(nowMillis)
    val inWindow = filter { epochDay(it.from) in (today - dayCount)..today }
    val finished = inWindow.filter { epochDay(it.from) != today }
    return finished.ifEmpty { inWindow }
        .sortedBy { it.from }
        .map { StakingChartPoint(it.from / 1000, it.value, fiat(it.value, epochDay(it.from))) }
}

/** Days summed by UTC month, the month in progress included. */
private fun List<PricePoint>.monthlyPoints(
    nowMillis: Long,
    fiat: (BigDecimal, Long) -> BigDecimal?,
): List<StakingChartPoint> {
    val currentMonth = utcMonthIndex(epochDay(nowMillis))
    return filter { utcMonthIndex(epochDay(it.from)) in (currentMonth - MONTHS_IN_YEAR + 1)..currentMonth }
        .groupBy { utcMonthIndex(epochDay(it.from)) }
        .toSortedMap()
        .map { (month, monthDays) ->
            val coins = monthDays.fold(BigDecimal.ZERO) { sum, day -> sum + day.value }
            val fiats = monthDays.map { fiat(it.value, epochDay(it.from)) }
            StakingChartPoint(
                timestampSec = utcMonthStartDay(month) * MILLIS_IN_DAY / 1000,
                coins = coins,
                fiat = if (null in fiats) null else fiats.filterNotNull().fold(BigDecimal.ZERO, BigDecimal::add),
            )
        }
}

/** Months since year 0, so a plain subtraction walks across year borders. */
private fun utcMonthIndex(epochDay: Long): Int {
    val (year, month) = civilYearMonth(epochDay)
    return year * MONTHS_IN_YEAR + (month - 1)
}

private fun utcMonthStartDay(monthIndex: Int): Long {
    val year = monthIndex.floorDiv(MONTHS_IN_YEAR)
    val month = monthIndex.mod(MONTHS_IN_YEAR) + 1
    return daysFromCivil(year, month)
}

// Howard Hinnant's civil-date algorithms; kotlinx-datetime is not a dependency of the module.
private fun civilYearMonth(epochDay: Long): Pair<Int, Int> {
    val z = epochDay + 719_468
    val era = z.floorDiv(146_097L)
    val dayOfEra = z - era * 146_097
    val yearOfEra = (dayOfEra - dayOfEra / 1_460 + dayOfEra / 36_524 - dayOfEra / 146_096) / 365
    val dayOfYear = dayOfEra - (365 * yearOfEra + yearOfEra / 4 - yearOfEra / 100)
    val shifted = (5 * dayOfYear + 2) / 153
    val month = (if (shifted < 10) shifted + 3 else shifted - 9).toInt()
    val year = (yearOfEra + era * 400 + if (month <= 2) 1 else 0).toInt()
    return year to month
}

private fun daysFromCivil(year: Int, month: Int): Long {
    val y = if (month <= 2) year - 1 else year
    val era = y.floorDiv(400)
    val yearOfEra = y - era * 400
    val shiftedMonth = if (month > 2) month - 3 else month + 9
    val dayOfYear = (153 * shiftedMonth + 2) / 5
    val dayOfEra = yearOfEra * 365 + yearOfEra / 4 - yearOfEra / 100 + dayOfYear
    return era * 146_097L + dayOfEra - 719_468
}
