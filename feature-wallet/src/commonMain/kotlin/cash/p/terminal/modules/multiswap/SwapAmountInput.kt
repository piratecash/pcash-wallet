package cash.p.terminal.modules.multiswap

import cash.p.terminal.wallet.amount.AmountUnit
import io.horizontalsystems.core.AmountInputResult
import io.horizontalsystems.core.parseAmountInput
import java.math.BigDecimal
import java.math.RoundingMode

enum class SwapInputMode { Token, Fiat }

/** The field the user typed in, with the text exactly as typed. */
data class SwapInputSource(
    val direction: SwapAmountDirection,
    val mode: SwapInputMode,
    val text: String,
    /** How the text is read; null while the side has no coin. */
    val unit: AmountUnit? = null,
    /** The amount the text stands for, never in sats; null without a unit or when the typed text is invalid. */
    val value: BigDecimal? = null,
)

data class SwapAmountFormatError(
    val direction: SwapAmountDirection,
    val decimals: Int,
    val wholeSats: Boolean = false,
)

data class SwapInputSideState(
    val coinText: String = "",
    val fiatText: String = "",
    /** The field of this side the user typed in; null on the calculated side. */
    val source: SwapInputMode? = null,
    val fiatEditable: Boolean = false,
    /** Fiat price of one coin; null without a rate. */
    val price: BigDecimal? = null,
    val formatError: Boolean = false,
    val highlight: Boolean = false,
    val pending: Boolean = false,
    /** Calculated side: the entered amount got no quote and none is on its way. */
    val unavailable: Boolean = false,
    /** The unit [coinText] is written in. */
    val unit: AmountUnit? = null,
) {
    fun text(mode: SwapInputMode): String = when (mode) {
        SwapInputMode.Token -> coinText
        SwapInputMode.Fiat -> fiatText
    }
}

/** Holds the only text the user writes; every other field is formatted from numbers. */
class SwapAmountInput {
    var source: SwapInputSource? = null
        private set
    var formatError: SwapAmountFormatError? = null
        private set

    /** Without a [unit] a field still labelled "sats" (its coin moved to the other side) keeps reading sats. */
    fun onText(
        direction: SwapAmountDirection,
        mode: SwapInputMode,
        text: String,
        unit: AmountUnit?,
    ): AmountInputResult {
        val shownSats = source?.takeIf { it.direction == direction && it.mode == mode }?.unit?.takeIf { it.isSats }
        source = SwapInputSource(direction, mode, text, unit ?: shownSats)
        return parse()
    }

    /** The text stays as typed, unless one of the two units is sats: then the same amount is written in [unit]. */
    fun changeUnit(unit: AmountUnit): AmountInputResult {
        val source = source ?: return AmountInputResult.Empty
        val keepsText = source.unit == null || source.unit.isSats == unit.isSats
        this.source = source.copy(
            text = if (keepsText) source.text else source.value.toUnitText(unit),
            unit = unit,
        )
        return parse()
    }

    /** Without a unit (no coin yet) no format error is recorded: the text is checked again once a coin is set. */
    private fun parse(): AmountInputResult {
        val source = source ?: return AmountInputResult.Empty
        val unit = source.unit
        if (unit == null) {
            formatError = null
            return parseAmountInput(source.text, null)
        }
        val result = unit.parse(source.text)
        formatError = SwapAmountFormatError(source.direction, unit.decimals, unit.isSats)
            .takeIf { result == AmountInputResult.Invalid }
        // An amount the new coin cannot hold is kept, so the previous coin gets it back intact
        this.source = source.copy(value = (result as? AmountInputResult.Valid)?.value ?: source.value)
        return result
    }

    fun replace(direction: SwapAmountDirection, mode: SwapInputMode, value: BigDecimal?, unit: AmountUnit?) {
        source = SwapInputSource(direction, mode, value.toUnitText(unit), unit, value)
        formatError = null
    }

    fun clear() {
        source = null
        formatError = null
    }

    /** Text typed on the receive side moves up as typed; anything else gives way to [value] in [mode] and [unit]. */
    fun switchPairs(mode: SwapInputMode, value: BigDecimal?, unit: AmountUnit?) {
        val source = source
        if (source?.direction == SwapAmountDirection.Out) {
            this.source = source.copy(direction = SwapAmountDirection.In)
            formatError = formatError?.copy(direction = SwapAmountDirection.In)
        } else {
            replace(SwapAmountDirection.In, mode, value, unit)
        }
    }

    fun displayText(
        direction: SwapAmountDirection,
        mode: SwapInputMode,
        value: BigDecimal?,
        unit: AmountUnit? = null,
    ): String = source?.takeIf { it.direction == direction && it.mode == mode }?.text
        ?: value?.toCalculatedText(unit).orEmpty()
}

private fun BigDecimal?.toUnitText(unit: AmountUnit?): String =
    this?.let { unit?.fromCoin(it) ?: it }?.toAmountText().orEmpty()

/** Only the shown text is cut to 8 decimals (sats: to a whole one) to fit the field; the value stays exact. */
private fun BigDecimal.toCalculatedText(unit: AmountUnit?): String {
    if (unit?.isSats == true) return unit.fromCoin(this).setScale(0, RoundingMode.DOWN).toAmountText()
    val cut = setScale(minOf(scale(), 8), RoundingMode.DOWN)
    // A dust amount is not shown as 0
    return (if (cut.signum() == signum()) cut else this).toAmountText()
}

internal fun BigDecimal.toAmountText(): String = stripTrailingZeros().toPlainString()
