package cash.p.terminal.ui.compose.components.swapinput

import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigDecimal

class AmountInputParserTest {

    @Test
    fun parseAmountInput_dotCommaAndSpaces_valid() {
        listOf("0.1", "0,1", " 0,1 ").forEach {
            assertEquals(it, AmountInputResult.Valid(BigDecimal("0.1")), parseAmountInput(it, 6))
        }
    }

    @Test
    fun parseAmountInput_notANumber_invalid() {
        listOf("1,2.4", "1e2", "-1", "abc", ".").forEach {
            assertEquals(it, AmountInputResult.Invalid, parseAmountInput(it, 6))
        }
    }

    @Test
    fun parseAmountInput_spacesGroupingThousands_valid() {
        assertEquals(AmountInputResult.Valid(BigDecimal("1234567.5")), parseAmountInput("1 234 567.5", 6))
        assertEquals(AmountInputResult.Valid(BigDecimal("1234")), parseAmountInput("1\u00A0234", 6))
    }

    @Test
    fun parseAmountInput_spacesSplittingNumber_invalid() {
        listOf("1 2.50", "12 34", "1 234.5 6", "1  234", "1234 567").forEach {
            assertEquals(it, AmountInputResult.Invalid, parseAmountInput(it, 6))
        }
    }

    @Test
    fun parseAmountInput_moreFractionDigitsThanDecimals_invalid() {
        assertEquals(AmountInputResult.Invalid, parseAmountInput("80.1234567", 6))
    }

    @Test
    fun parseAmountInput_fractionDigitsWithinDecimals_valid() {
        assertEquals(AmountInputResult.Valid(BigDecimal("80.123456")), parseAmountInput("80.123456", 6))
        assertEquals(AmountInputResult.Valid(BigDecimal("1.50")), parseAmountInput("1.50", 2))
    }

    @Test
    fun parseAmountInput_trailingZerosBeyondDecimals_valueWithinDecimals() {
        assertEquals(AmountInputResult.Valid(BigDecimal("80.123456")), parseAmountInput("80.1234560", 6))
        assertEquals(AmountInputResult.Valid(BigDecimal("1.5")), parseAmountInput("1.50", 1))
        assertEquals(AmountInputResult.Valid(BigDecimal("100")), parseAmountInput("100.00", 0))
    }

    @Test
    fun parseAmountInput_noDecimalsLimit_checksSyntaxOnly() {
        assertEquals(AmountInputResult.Valid(BigDecimal("1.1234567890")), parseAmountInput("1.1234567890", null))
        assertEquals(AmountInputResult.Invalid, parseAmountInput("-1", null))
    }

    @Test
    fun parseAmountInput_blank_empty() {
        assertEquals(AmountInputResult.Empty, parseAmountInput("", 6))
        assertEquals(AmountInputResult.Empty, parseAmountInput("  ", 6))
    }
}
