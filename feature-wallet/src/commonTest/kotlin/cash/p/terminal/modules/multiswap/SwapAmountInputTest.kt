package cash.p.terminal.modules.multiswap

import cash.p.terminal.ui.compose.components.swapinput.AmountInputResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal

class SwapAmountInputTest {
    private val input = SwapAmountInput()

    @Test
    fun onText_validText_keepsTextAsTyped() {
        val result = input.onText(SwapAmountDirection.In, SwapInputMode.Token, "1,50", 18)

        assertEquals(AmountInputResult.Valid(BigDecimal("1.50")), result)
        assertEquals("1,50", input.displayText(SwapAmountDirection.In, SwapInputMode.Token, BigDecimal("1.5")))
        assertNull(input.formatError)
    }

    @Test
    fun onText_tooManyDecimals_formatErrorOnThatSide() {
        input.onText(SwapAmountDirection.Out, SwapInputMode.Token, "1,1234567", 6)

        assertEquals(SwapAmountFormatError(SwapAmountDirection.Out, 6), input.formatError)
        assertEquals("1,1234567", input.displayText(SwapAmountDirection.Out, SwapInputMode.Token, null))
    }

    @Test
    fun onText_malformedWithoutCoin_noFormatErrorUntilCoinSet() {
        input.onText(SwapAmountDirection.Out, SwapInputMode.Token, "-1", null)
        assertNull(input.formatError)

        input.reparse(6)

        assertEquals(SwapAmountFormatError(SwapAmountDirection.Out, 6), input.formatError)
    }

    @Test
    fun reparse_newCoinTakesTheText_clearsFormatError() {
        input.onText(SwapAmountDirection.In, SwapInputMode.Token, "1,1234567", 6)

        assertEquals(AmountInputResult.Valid(BigDecimal("1.1234567")), input.reparse(18))
        assertNull(input.formatError)
    }

    @Test
    fun displayText_calculatedAmountWith18Decimals_showsEightDecimalsRoundedDown() {
        assertEquals(
            "0.0045445",
            input.displayText(SwapAmountDirection.In, SwapInputMode.Token, BigDecimal("0.004544506016833221")),
        )
    }

    @Test
    fun displayText_calculatedAmountBelowEightDecimals_isShownInFull() {
        assertEquals(
            "0.000000009",
            input.displayText(SwapAmountDirection.In, SwapInputMode.Token, BigDecimal("0.000000009")),
        )
    }

    @Test
    fun displayText_typedAmountWith18Decimals_isShownAsTyped() {
        input.onText(SwapAmountDirection.In, SwapInputMode.Token, "0.004544506016833221", 18)

        assertEquals("0.004544506016833221", input.displayText(SwapAmountDirection.In, SwapInputMode.Token, null))
    }

    @Test
    fun displayText_otherSideOrMode_formatsValueWithoutTrailingZeros() {
        input.onText(SwapAmountDirection.In, SwapInputMode.Token, "1", 18)

        assertEquals("119.9", input.displayText(SwapAmountDirection.In, SwapInputMode.Fiat, BigDecimal("119.900")))
        assertEquals("2", input.displayText(SwapAmountDirection.Out, SwapInputMode.Token, BigDecimal("2.000000")))
        assertEquals("", input.displayText(SwapAmountDirection.Out, SwapInputMode.Token, null))
    }

    @Test
    fun replace_afterFormatError_setsFormattedValueAndClearsError() {
        input.onText(SwapAmountDirection.In, SwapInputMode.Token, "abc", 18)

        input.replace(SwapAmountDirection.In, SwapInputMode.Token, BigDecimal("2.500"))

        assertEquals("2.5", input.displayText(SwapAmountDirection.In, SwapInputMode.Token, null))
        assertNull(input.formatError)
    }

    @Test
    fun clear_typedText_dropsSourceAndError() {
        input.onText(SwapAmountDirection.In, SwapInputMode.Token, "abc", 18)

        input.clear()

        assertNull(input.source)
        assertNull(input.formatError)
    }

    @Test
    fun switchPairs_typedCoinOnReceiveSide_movesUpWithItsError() {
        input.onText(SwapAmountDirection.Out, SwapInputMode.Token, "1,1234567", 6)

        input.switchPairs(SwapInputMode.Token, null)

        assertEquals(SwapInputSource(SwapAmountDirection.In, SwapInputMode.Token, "1,1234567"), input.source)
        assertEquals(SwapAmountFormatError(SwapAmountDirection.In, 6), input.formatError)
    }

    @Test
    fun switchPairs_typedOnPaySide_replacedByMovedAmount() {
        input.onText(SwapAmountDirection.In, SwapInputMode.Fiat, "100", 2)

        input.switchPairs(SwapInputMode.Token, BigDecimal("0.0300"))

        assertEquals(SwapInputSource(SwapAmountDirection.In, SwapInputMode.Token, "0.03"), input.source)
    }

    @Test
    fun switchPairs_typedFiatOnReceiveSide_movesUpAsTyped() {
        input.onText(SwapAmountDirection.Out, SwapInputMode.Fiat, "100,5", 2)

        input.switchPairs(SwapInputMode.Token, BigDecimal("3"))

        assertEquals(SwapInputSource(SwapAmountDirection.In, SwapInputMode.Fiat, "100,5"), input.source)
    }

    @Test
    fun switchPairs_fiatValueForPaySide_replacesTextInFiat() {
        input.onText(SwapAmountDirection.In, SwapInputMode.Fiat, "100", 2)

        input.switchPairs(SwapInputMode.Fiat, BigDecimal("246.900"))

        assertEquals(SwapInputSource(SwapAmountDirection.In, SwapInputMode.Fiat, "246.9"), input.source)
    }
}
