package cash.p.terminal.featureStacking.ui.calculatorScreen

import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigDecimal

class CalculatorInputTest {

    @Test
    fun parseCalculatorInput_blank_isEmpty() {
        assertEquals(CalculatorInput.Empty, parseCalculatorInput("  "))
    }

    @Test
    fun parseCalculatorInput_commaSeparator_isAccepted() {
        assertEquals(CalculatorInput.Valid(BigDecimal("1.5")), parseCalculatorInput("1,5"))
    }

    @Test
    fun parseCalculatorInput_leadingDot_isAccepted() {
        assertEquals(CalculatorInput.Valid(BigDecimal(".5")), parseCalculatorInput(".5"))
    }

    @Test
    fun parseCalculatorInput_zero_isInvalid() {
        assertEquals(CalculatorInput.Invalid, parseCalculatorInput("0"))
    }

    @Test
    fun parseCalculatorInput_negativeOrText_isInvalid() {
        assertEquals(CalculatorInput.Invalid, parseCalculatorInput("-1"))
        assertEquals(CalculatorInput.Invalid, parseCalculatorInput("1e5"))
        assertEquals(CalculatorInput.Invalid, parseCalculatorInput("1.2.3"))
    }

    @Test
    fun parseCalculatorInput_aboveMaximum_isInvalid() {
        assertEquals(CalculatorInput.Valid(BigDecimal(1_000_000_000)), parseCalculatorInput("1000000000"))
        assertEquals(CalculatorInput.Invalid, parseCalculatorInput("1000000001"))
    }
}
