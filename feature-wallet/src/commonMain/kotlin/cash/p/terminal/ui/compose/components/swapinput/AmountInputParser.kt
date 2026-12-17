package cash.p.terminal.ui.compose.components.swapinput

import io.horizontalsystems.core.toBigDecimalOrNullExt
import java.math.BigDecimal

sealed interface AmountInputResult {
    data object Empty : AmountInputResult
    data class Valid(val value: BigDecimal) : AmountInputResult
    data object Invalid : AmountInputResult
}

/**
 * Digits with one `.` or `,` separator; spaces only between thousands of the integer part.
 * Signs, exponents and more than [decimals] fraction digits are invalid.
 * Null [decimals]: no coin yet, so no fraction limit. Excess trailing zeros are dropped from the value.
 */
fun parseAmountInput(text: String, decimals: Int?): AmountInputResult {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return AmountInputResult.Empty
    if (!Regex("""(\d{1,3}([ \u00A0\u202F]\d{3})+|\d*)([.,]\d*)?""").matches(trimmed)) {
        return AmountInputResult.Invalid
    }
    val value = trimmed.filterNot(Char::isWhitespace).toBigDecimalOrNullExt() ?: return AmountInputResult.Invalid
    if (decimals == null) return AmountInputResult.Valid(value)
    return if (value.stripTrailingZeros().scale() > decimals) {
        AmountInputResult.Invalid
    } else {
        AmountInputResult.Valid(value.setScale(minOf(value.scale(), decimals)))
    }
}
