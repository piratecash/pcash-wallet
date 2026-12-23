package cash.p.terminal.modules.market.converter

import io.horizontalsystems.core.AmountInputResult
import io.horizontalsystems.core.parseAmountInput
import java.math.BigDecimal
import java.math.RoundingMode

const val MAX_CONVERTER_INPUT_LENGTH = 30

enum class ConverterSide {
    Top, Bottom;

    val opposite get() = if (this == Top) Bottom else Top
}

sealed interface ConverterEvent {
    data class Input(val side: ConverterSide, val text: String) : ConverterEvent
    data class SelectUnit(val side: ConverterSide, val unit: ConverterUnit) : ConverterEvent
    data object SwapSides : ConverterEvent
    data class NewQuote(val quote: ConverterQuote) : ConverterEvent
    data class BalanceInserted(val side: ConverterSide, val amount: BigDecimal) : ConverterEvent
    data object BalanceHidden : ConverterEvent
}

/** [input] is the user's text on [activeSide]; [output] is the converted amount shown on the other side. */
data class ConverterState(
    val top: ConverterUnit,
    val bottom: ConverterUnit,
    val activeSide: ConverterSide = ConverterSide.Top,
    val input: String = "",
    val isInputInvalid: Boolean = false,
    val isInputFromBalance: Boolean = false,
    val quote: ConverterQuote? = null,
    val output: BigDecimal? = null,
) {
    /** Price of one top unit in bottom units; not used by [output]. */
    val unitRate get() = quote?.convert(BigDecimal.ONE, top, bottom)

    val isRateStale get() = quote?.isStale == true

    fun unitAt(side: ConverterSide) = if (side == ConverterSide.Top) top else bottom

    /** A loaded quote that has no usable price for the unit on [side]. */
    fun hasNoRate(side: ConverterSide) = quote?.hasPrice(unitAt(side)) == false

    fun canSelectUnit(side: ConverterSide) = !hasNoRate(side.opposite)

    fun reduce(event: ConverterEvent): ConverterState = when (event) {
        is ConverterEvent.Input -> typeInput(event.side, event.text)
        is ConverterEvent.SelectUnit -> selectUnit(event.side, event.unit)
        ConverterEvent.SwapSides ->
            copy(top = bottom, bottom = top, activeSide = activeSide.opposite).withInput(input, isInputFromBalance)
        is ConverterEvent.NewQuote -> copy(quote = event.quote).withInput(input, isInputFromBalance)
        is ConverterEvent.BalanceInserted -> insertBalance(event.side, event.amount)
        ConverterEvent.BalanceHidden -> if (isInputFromBalance) withInput("") else this
    }

    private fun typeInput(side: ConverterSide, text: String) =
        if (text.fitsInput()) copy(activeSide = side).withInput(text) else this

    /** The number on top stays whichever unit is replaced; the quote of the old pair no longer applies. */
    private fun selectUnit(side: ConverterSide, unit: ConverterUnit): ConverterState {
        if (unit.key == top.key || unit.key == bottom.key) return this
        val kept = if (activeSide == ConverterSide.Bottom) withTopAsInput() else this
        val replaced = if (side == ConverterSide.Top) kept.copy(top = unit) else kept.copy(bottom = unit)
        return replaced.copy(quote = null).withInput(replaced.input, replaced.isInputFromBalance)
    }

    /** A number counted from a balance is still the balance: it goes away when the balance is hidden. */
    private fun withTopAsInput() = output?.toInputText()?.takeIf { it.fitsInput() }?.let {
        copy(activeSide = ConverterSide.Top).withInput(it, isInputFromBalance)
    } ?: this

    private fun insertBalance(side: ConverterSide, amount: BigDecimal): ConverterState {
        val text = amount.toInputText()
        return if (text.fitsInput()) copy(activeSide = side).withInput(text, true) else this
    }

    private fun withInput(text: String, fromBalance: Boolean = false): ConverterState {
        val compact = text.filterNot(Char::isWhitespace)
        val isLoneSeparator = compact == "." || compact == ","
        val parsed = if (isLoneSeparator) AmountInputResult.Empty else parseAmountInput(compact, null)
        val amount = (parsed as? AmountInputResult.Valid)?.value
        return copy(
            input = text,
            isInputInvalid = parsed is AmountInputResult.Invalid,
            isInputFromBalance = fromBalance,
            output = amount?.let { quote?.convert(it, unitAt(activeSide), unitAt(activeSide.opposite)) },
        )
    }
}

private const val MAX_AMOUNT_DECIMALS = 20

private fun String.fitsInput() = length <= MAX_CONVERTER_INPUT_LENGTH

/** Fraction digits that keep a cheap amount readable: 4 significant digits of a currency, 7 of a coin. */
fun BigDecimal.amountDecimals(unit: ConverterUnit): Int {
    val (least, significant) = if (unit is ConverterUnit.Fiat) 2 to 4 else 6 to 7
    if (signum() == 0) return least
    val exponent = precision() - scale() - 1
    return (significant - exponent).coerceIn(least, MAX_AMOUNT_DECIMALS)
}

/** Plain text that fits the input limit; fraction digits are cut, never rounded up. */
fun BigDecimal.toInputText(): String {
    val plain = stripTrailingZeros().toPlainString()
    if (plain.length <= MAX_CONVERTER_INPUT_LENGTH) return plain
    val fractionDigits = MAX_CONVERTER_INPUT_LENGTH - plain.substringBefore('.').length - 1
    return setScale(fractionDigits.coerceAtLeast(0), RoundingMode.DOWN).stripTrailingZeros().toPlainString()
}
