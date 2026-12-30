package io.horizontalsystems.core.helpers

import java.text.DateFormat
import java.text.SimpleDateFormat
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.time.Instant
import kotlin.time.toJavaInstant

internal actual fun is24HourFormat(): Boolean {
    val pattern = (DateFormat.getTimeInstance(DateFormat.SHORT, Locale.getDefault()) as? SimpleDateFormat)?.toPattern()
    return pattern?.contains('a') != true
}

// java.text has no skeleton API: the skeleton is already a valid pattern, SimpleDateFormat localizes names.
internal actual fun bestDateTimePattern(locale: Locale, skeleton: String): String = skeleton

actual fun formatUtcDay(instant: Instant, skeleton: String): String =
    DateTimeFormatter.ofLocalizedPattern(skeleton)
        .withLocale(Locale.getDefault())
        .withZone(ZoneOffset.UTC)
        .format(instant.toJavaInstant())
