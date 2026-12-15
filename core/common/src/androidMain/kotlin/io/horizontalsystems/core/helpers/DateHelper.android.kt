package io.horizontalsystems.core.helpers

import android.text.format.DateFormat
import io.horizontalsystems.core.ApplicationHolder
import java.util.Locale

// Compose previews render without the app, so there is no Context to ask.
internal actual fun is24HourFormat(): Boolean =
    !ApplicationHolder.isInitialized || DateFormat.is24HourFormat(ApplicationHolder.application)

internal actual fun bestDateTimePattern(locale: Locale, skeleton: String): String =
    DateFormat.getBestDateTimePattern(locale, skeleton)
