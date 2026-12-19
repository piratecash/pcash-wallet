package cash.p.terminal.modules.multiswap

import cash.p.terminal.ui.compose.components.swapinput.AmountInputResult
import cash.p.terminal.ui.compose.components.swapinput.parseAmountInput
import java.math.BigDecimal
import java.math.RoundingMode

enum class SwapInputMode { Token, Fiat }

/** The field the user typed in, with the text exactly as typed. */
data class SwapInputSource(val direction: SwapAmountDirection, val mode: SwapInputMode, val text: String)

data class SwapAmountFormatError(val direction: SwapAmountDirection, val decimals: Int)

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

    fun onText(direction: SwapAmountDirection, mode: SwapInputMode, text: String, decimals: Int?): AmountInputResult {
        source = SwapInputSource(direction, mode, text)
        return reparse(decimals)
    }

    /** Without [decimals] (no coin yet) no format error is recorded: the text is checked again once a coin is set. */
    fun reparse(decimals: Int?): AmountInputResult {
        val source = source ?: return AmountInputResult.Empty
        val result = parseAmountInput(source.text, decimals)
        formatError = decimals
            ?.let { SwapAmountFormatError(source.direction, it) }
            ?.takeIf { result == AmountInputResult.Invalid }
        return result
    }

    fun replace(direction: SwapAmountDirection, mode: SwapInputMode, value: BigDecimal?) {
        source = SwapInputSource(direction, mode, value?.toAmountText().orEmpty())
        formatError = null
    }

    fun clear() {
        source = null
        formatError = null
    }

    /** Text typed on the receive side moves up as typed; anything else gives way to [value] in [mode]. */
    fun switchPairs(mode: SwapInputMode, value: BigDecimal?) {
        val source = source
        if (source?.direction == SwapAmountDirection.Out) {
            this.source = source.copy(direction = SwapAmountDirection.In)
            formatError = formatError?.copy(direction = SwapAmountDirection.In)
        } else {
            replace(SwapAmountDirection.In, mode, value)
        }
    }

    fun displayText(direction: SwapAmountDirection, mode: SwapInputMode, value: BigDecimal?): String =
        source?.takeIf { it.direction == direction && it.mode == mode }?.text ?: value?.toCalculatedText().orEmpty()
}

/** Only the shown text is cut to 8 decimals, so a calculated amount fits the field; the value stays exact. */
private fun BigDecimal.toCalculatedText(): String {
    val cut = setScale(minOf(scale(), 8), RoundingMode.DOWN)
    // A dust amount is not shown as 0
    return (if (cut.signum() == signum()) cut else this).toAmountText()
}

internal fun BigDecimal.toAmountText(): String = stripTrailingZeros().toPlainString()
