package cash.p.terminal.featureStacking.ui.calculatorScreen

import java.math.BigDecimal

internal val MAX_CALCULATOR_AMOUNT = BigDecimal(1_000_000_000)

internal sealed interface CalculatorInput {
    data object Empty : CalculatorInput
    data object Invalid : CalculatorInput
    data class Valid(val amount: BigDecimal) : CalculatorInput
}

/** Accepts `.` and `,` as the decimal separator; zero, negative, unparsable or above 1 000 000 000 is invalid. */
internal fun parseCalculatorInput(text: String): CalculatorInput {
    val normalized = text.trim().replace(',', '.')
    if (normalized.isEmpty()) return CalculatorInput.Empty
    if (!Regex("^(?:\\d+\\.?\\d*|\\.\\d+)$").matches(normalized)) return CalculatorInput.Invalid
    val amount = normalized.toBigDecimalOrNull() ?: return CalculatorInput.Invalid
    val inRange = amount.signum() > 0 && amount <= MAX_CALCULATOR_AMOUNT
    return if (inRange) CalculatorInput.Valid(amount) else CalculatorInput.Invalid
}
