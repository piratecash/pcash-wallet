package io.horizontalsystems.core.helpers

import java.util.Currency
import java.util.Locale

actual fun currencyName(code: String): String? = try {
    Currency.getInstance(code.uppercase()).getDisplayName(Locale.getDefault()).replaceFirstChar(Char::uppercase)
} catch (_: IllegalArgumentException) {
    null
}
