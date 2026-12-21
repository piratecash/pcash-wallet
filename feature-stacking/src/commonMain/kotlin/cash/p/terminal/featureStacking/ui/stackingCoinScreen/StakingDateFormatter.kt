package cash.p.terminal.featureStacking.ui.stackingCoinScreen

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** The one place that turns timestamps into text. Zone and locale are open so tests can pin them. */
internal open class StakingDateFormatter {
    protected open val timeZone: TimeZone get() = TimeZone.getDefault()
    protected open val locale: Locale get() = Locale.getDefault()

    fun day(millis: Long, nowMillis: Long): StakingDay = when (millis.localDay() - nowMillis.localDay()) {
        0L -> StakingDay.Today
        -1L -> StakingDay.Yesterday
        else -> StakingDay.Date(format("d MMM yyyy", millis))
    }

    /** Changes whenever the same moment would be written differently. */
    fun key(nowMillis: Long): Any = Triple(nowMillis.localDay(), locale, timeZone.id)

    fun time(millis: Long): String = format("HH:mm:ss", millis)

    /** Time only on the same day as [previousMillis], otherwise with the date. */
    fun timeAfter(millis: Long, previousMillis: Long): String =
        if (millis.localDay() == previousMillis.localDay()) time(millis) else format("d MMM, HH:mm:ss", millis)

    fun nextPayout(millis: Long): String = format("yyyy-MM-dd HH:mm", millis, Locale.US)

    fun poolDate(millis: Long): String = format("d MMM, HH:mm", millis)

    fun chartDateTime(window: StakingChartWindow, millis: Long): String =
        format("d MMMM yyyy, HH:mm", millis, formatZone = window.zone())

    fun chartTick(window: StakingChartWindow, millis: Long): String = when (window) {
        StakingChartWindow.DAY -> format("HH:mm", millis, formatZone = window.zone())
        StakingChartWindow.WEEK, StakingChartWindow.MONTH -> format("d MMM", millis, formatZone = UTC)
        StakingChartWindow.YEAR -> format("MMM yyyy", millis, formatZone = UTC)
    }

    /** Single accruals are shown in local time like the history; longer windows are UTC days of the server. */
    private fun StakingChartWindow.zone(): TimeZone = if (this == StakingChartWindow.DAY) timeZone else UTC

    private fun Long.localDay(): Long = (this + timeZone.getOffset(this)).floorDiv(MILLIS_IN_DAY)

    private fun format(
        pattern: String,
        millis: Long,
        formatLocale: Locale = locale,
        formatZone: TimeZone = timeZone,
    ): String = SimpleDateFormat(pattern, formatLocale).apply { setTimeZone(formatZone) }.format(Date(millis))

    private companion object {
        val UTC: TimeZone = TimeZone.getTimeZone("UTC")
        const val MILLIS_IN_DAY = 86_400_000L
    }
}
