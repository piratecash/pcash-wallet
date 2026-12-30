package io.horizontalsystems.core.helpers

import android.text.format.DateFormat
import io.horizontalsystems.core.ApplicationHolder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.time.Instant

// Compose previews render without the app, so there is no Context to ask.
internal actual fun is24HourFormat(): Boolean =
    !ApplicationHolder.isInitialized || DateFormat.is24HourFormat(ApplicationHolder.application)

internal actual fun bestDateTimePattern(locale: Locale, skeleton: String): String =
    DateFormat.getBestDateTimePattern(locale, skeleton)

actual fun formatUtcDay(instant: Instant, skeleton: String): String {
    val locale = Locale.getDefault()
    return SimpleDateFormat(bestDateTimePattern(locale, skeleton), locale)
        .apply { timeZone = TimeZone.getTimeZone("UTC") }
        .format(Date(instant.toEpochMilliseconds()))
}
