package cash.p.terminal.modules.market.converter

import cash.p.terminal.modules.market.converter.ConverterEvent.BalanceHidden
import cash.p.terminal.modules.market.converter.ConverterEvent.BalanceInserted
import cash.p.terminal.modules.market.converter.ConverterEvent.Input
import cash.p.terminal.modules.market.converter.ConverterEvent.NewQuote
import cash.p.terminal.modules.market.converter.ConverterEvent.SelectUnit
import cash.p.terminal.modules.market.converter.ConverterEvent.SwapSides
import cash.p.terminal.modules.market.converter.ConverterSide.Bottom
import cash.p.terminal.modules.market.converter.ConverterSide.Top
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.math.RoundingMode

class ConverterStateTest {

    private val usd = ConverterUnit.Fiat("USD")
    private val eur = ConverterUnit.Fiat("EUR")
    private val rub = ConverterUnit.Fiat("RUB")
    private val tether = mapOf("usd" to "1", "eur" to "0.92", "rub" to "92").mapValues { BigDecimal(it.value) }

    private fun quoteOf(first: ConverterUnit, second: ConverterUnit, serverTime: Long = 0) =
        buildConverterQuote(first, second, emptyMap(), tether, updatedAt = 0, serverTime = serverTime)

    private fun usdEur() = ConverterState(top = usd, bottom = eur, quote = quoteOf(usd, eur))

    private fun ConverterState.applyAll(vararg events: ConverterEvent) = events.fold(this) { state, event ->
        state.reduce(event)
    }

    private fun assertNumber(expected: String, actual: BigDecimal?) =
        assertEquals("$expected vs $actual", 0, BigDecimal(expected).compareTo(actual ?: BigDecimal("-1")))

    @Test
    fun reduce_inputOnTop_convertsToBottom() {
        val state = usdEur().reduce(Input(Top, "100"))

        assertNumber("92", state.output)
        assertEquals(Top, state.activeSide)
    }

    @Test
    fun reduce_inputOnBottom_convertsToTopAndBecomesActive() {
        val state = usdEur().reduce(Input(Top, "100")).reduce(Input(Bottom, "46"))

        assertNumber("50", state.output)
        assertEquals(Bottom, state.activeSide)
        assertEquals("46", state.input)
    }

    @Test
    fun reduce_swapTwice_keepsInputAndOutput() {
        val typed = usdEur().reduce(Input(Top, "100"))

        val swappedBack = typed.applyAll(SwapSides, SwapSides)

        assertEquals(typed.input, swappedBack.input)
        assertEquals(typed.activeSide, swappedBack.activeSide)
        assertNumber("92", swappedBack.output)
    }

    @Test
    fun reduce_swapOnce_unitsAndAmountsMoveTogether() {
        val state = usdEur().applyAll(Input(Top, "100"), SwapSides)

        assertEquals(eur, state.top)
        assertEquals(usd, state.bottom)
        assertEquals(Bottom, state.activeSide)
        assertEquals("100", state.input)
        assertNumber("92", state.output)
    }

    @Test
    fun reduce_replaceUnitOnInputSide_keepsOtherSideNumber() {
        val typed = usdEur().applyAll(Input(Bottom, "46"))

        val replaced = typed.applyAll(SelectUnit(Bottom, rub), NewQuote(quoteOf(usd, rub)))

        assertEquals(Top, replaced.activeSide)
        assertNumber("50", BigDecimal(replaced.input))
        assertNumber("4600", replaced.output)
    }

    @Test
    fun reduce_replaceTopUnit_topNumberStays() {
        val typed = usdEur().applyAll(Input(Top, "100"), SelectUnit(Top, rub))
        val counted = usdEur().applyAll(Input(Bottom, "46"), SelectUnit(Top, rub))

        assertEquals(listOf(Top to "100", Top to "50"), listOf(typed, counted).map { it.activeSide to it.input })
        assertNumber("1", typed.reduce(NewQuote(quoteOf(rub, eur))).output)
    }

    @Test
    fun reduce_replaceUnitWhileTheTopHasNoNumber_keepsTheTypedBottom() {
        val state = ConverterState(usd, eur).applyAll(Input(Bottom, "46"), SelectUnit(Top, rub))

        assertEquals(Bottom to "46", state.activeSide to state.input)
    }

    @Test
    fun reduce_replaceUnitWhileTheTopNumberIsLongerThanLimit_keepsTheTypedBottom() {
        val typed = "1" + "0".repeat(MAX_CONVERTER_INPUT_LENGTH - 1)
        val counted = ConverterState(rub, usd, quote = quoteOf(rub, usd)).reduce(Input(Bottom, typed))

        val state = counted.reduce(SelectUnit(Bottom, eur))

        assertEquals(Bottom to typed, state.activeSide to state.input)
    }

    @Test
    fun reduce_replaceUnitOnOutputSide_keepsInputAndRecalculatesAfterNewQuote() {
        val replaced = usdEur().applyAll(Input(Top, "50"), SelectUnit(Bottom, rub))

        assertEquals("50", replaced.input)
        assertNull(replaced.output)
        assertNumber("4600", replaced.applyAll(NewQuote(quoteOf(usd, rub))).output)
    }

    @Test
    fun reduce_selectUnitAlreadyOnOtherSide_ignored() {
        val state = usdEur().applyAll(Input(Top, "1"))

        assertEquals(state, state.reduce(SelectUnit(Bottom, usd)))
    }

    @Test
    fun reduce_emptyOrLoneSeparator_clearsOutputWithoutError() {
        listOf("", " ", ".", ",").forEach { text ->
            val state = usdEur().applyAll(Input(Top, "100"), Input(Top, text))

            assertNull(text, state.output)
            assertFalse(text, state.isInputInvalid)
            assertEquals(text, state.input)
        }
    }

    @Test
    fun reduce_zero_isValidAndConvertsToZero() {
        val state = usdEur().reduce(Input(Top, "0"))

        assertFalse(state.isInputInvalid)
        assertNumber("0", state.output)
    }

    @Test
    fun reduce_notANumber_keepsInputMarksErrorAndClearsOutput() {
        listOf("abc", "-1", "+1", "1,2.3", "1e2").forEach { text ->
            val state = usdEur().applyAll(Input(Top, "100"), Input(Top, text))

            assertTrue(text, state.isInputInvalid)
            assertEquals(text, state.input)
            assertNull(text, state.output)
        }
    }

    @Test
    fun reduce_correctedInput_removesError() {
        val state = usdEur().applyAll(Input(Top, "1,2.3"), Input(Top, "1,2"))

        assertFalse(state.isInputInvalid)
        assertNumber("1.104", state.output)
    }

    @Test
    fun reduce_spacesInsideNumber_areIgnored() {
        val state = usdEur().reduce(Input(Top, "12 34"))

        assertFalse(state.isInputInvalid)
        assertNumber("1135.28", state.output)
    }

    @Test
    fun reduce_commaAndDot_giveSameValue() {
        val comma = usdEur().reduce(Input(Top, "1,5"))
        val dot = usdEur().reduce(Input(Top, "1.5"))

        assertNumber("1.38", comma.output)
        assertEquals(comma.output, dot.output)
    }

    @Test
    fun reduce_inputLongerThanLimit_isRejectedAndPreviousTextStays() {
        val typed = usdEur().reduce(Input(Top, "1".repeat(30)))

        val rejected = typed.reduce(Input(Top, "1".repeat(31)))

        assertEquals(typed, rejected)
    }

    @Test
    fun reduce_longFraction_convertsWithoutLosingDigits() {
        val text = "0.123456789012345678901234567"

        val state = usdEur().reduce(Input(Bottom, text))

        assertEquals(BigDecimal(text).divide(BigDecimal("0.92"), 34, RoundingMode.HALF_UP), state.output)
    }

    @Test
    fun reduce_missingPriceForUnit_noOutputAndUnitMarked() {
        val quote = buildConverterQuote(usd, rub, emptyMap(), mapOf("usd" to BigDecimal.ONE), 0, 0)
        val state = ConverterState(usd, rub, quote = quote).reduce(Input(Top, "100"))

        assertNull(state.output)
        assertEquals("100", state.input)
        assertTrue(state.hasNoRate(Bottom))
        assertFalse(state.hasNoRate(Top))
    }

    @Test
    fun canSelectUnit_otherSideHasNoRate_closedUntilItIsReplaced() {
        val quote = buildConverterQuote(usd, rub, emptyMap(), mapOf("usd" to BigDecimal.ONE), 0, 0)
        val state = ConverterState(usd, rub, quote = quote)

        assertFalse(state.canSelectUnit(Top))
        assertTrue(state.canSelectUnit(Bottom))
    }

    @Test
    fun canSelectUnit_quoteNotLoadedYet_open() {
        val state = ConverterState(usd, rub)

        assertTrue(state.canSelectUnit(Top))
        assertTrue(state.canSelectUnit(Bottom))
    }

    @Test
    fun reduce_zeroPriceInQuote_noOutputAndUnitMarked() {
        val quote = ConverterQuote(
            prices = mapOf(
                usd.key to UnitPrice(BigDecimal.ONE, BigDecimal.ONE),
                eur.key to UnitPrice(BigDecimal.ZERO, BigDecimal.ONE),
            ),
            updatedAt = 0,
            serverTime = 0,
        )

        val state = ConverterState(usd, eur, quote = quote).reduce(Input(Top, "5"))

        assertNull(state.output)
        assertTrue(state.hasNoRate(Bottom))
        assertNull(state.unitRate)
    }

    @Test
    fun reduce_newQuote_recalculatesTheSideTheUserDidNotType() {
        val typed = usdEur().reduce(Input(Bottom, "46"))
        val doubled = ConverterQuote(
            prices = mapOf(
                usd.key to UnitPrice(BigDecimal.ONE, BigDecimal.ONE),
                eur.key to UnitPrice(BigDecimal.ONE, BigDecimal("1.84")),
            ),
            updatedAt = 0,
            serverTime = 0,
        )

        val updated = typed.reduce(NewQuote(doubled))

        assertEquals("46", updated.input)
        assertNumber("25", updated.output)
    }

    @Test
    fun reduce_newQuoteAfterMissingPrice_restoresOutput() {
        val broken = buildConverterQuote(usd, eur, emptyMap(), emptyMap(), 0, 0)
        val state = ConverterState(usd, eur, quote = broken).reduce(Input(Top, "100"))

        val recovered = state.reduce(NewQuote(quoteOf(usd, eur)))

        assertNull(state.output)
        assertNumber("92", recovered.output)
    }

    @Test
    fun unitRate_oneTopUnit_inBottomUnitsIndependentOfInput() {
        val state = usdEur().reduce(Input(Top, "1000"))

        assertNumber("0.92", state.unitRate)
    }

    @Test
    fun isRateStale_quoteOlderThanThirtyMinutes_true() {
        val stale = ConverterState(usd, eur, quote = quoteOf(usd, eur, serverTime = 31 * 60_000L))

        assertTrue(stale.isRateStale)
        assertFalse(usdEur().isRateStale)
    }

    @Test
    fun reduce_balanceInserted_fillsSideAndMarksInputAsFromBalance() {
        val state = usdEur().reduce(BalanceInserted(Top, BigDecimal("0.012")))

        assertEquals("0.012", state.input)
        assertTrue(state.isInputFromBalance)
        assertNumber("0.01104", state.output)
    }

    @Test
    fun reduce_balanceInsertedWithLongFraction_roundsDownToLimit() {
        val state = usdEur().reduce(BalanceInserted(Top, BigDecimal("1." + "9".repeat(32))))

        assertEquals("1." + "9".repeat(28), state.input)
        assertEquals(MAX_CONVERTER_INPUT_LENGTH, state.input.length)
    }

    @Test
    fun reduce_balanceHiddenAfterBalanceInserted_clearsAmountAndResult() {
        val state = usdEur().applyAll(BalanceInserted(Top, BigDecimal("5")), BalanceHidden)

        assertEquals("", state.input)
        assertNull(state.output)
        assertFalse(state.isInputFromBalance)
    }

    @Test
    fun reduce_balanceHiddenAfterTyping_keepsTypedAmount() {
        val state = usdEur().applyAll(Input(Top, "5"), BalanceHidden)

        assertEquals("5", state.input)
        assertNumber("4.6", state.output)
    }

    @Test
    fun reduce_balanceEditedByUser_isTypedAmountAndSurvivesHiding() {
        val state = usdEur().applyAll(BalanceInserted(Top, BigDecimal("5")), Input(Top, "6"), BalanceHidden)

        assertEquals("6", state.input)
    }

    @Test
    fun reduce_replaceUnitOfBalanceAmount_topNumberIsStillClearedOnHide() {
        val inserted = usdEur().applyAll(BalanceInserted(Top, BigDecimal("5")), SelectUnit(Top, rub))
        val counted = usdEur().applyAll(BalanceInserted(Bottom, BigDecimal("4.6")), SelectUnit(Bottom, rub))

        for (state in listOf(inserted, counted)) {
            assertEquals(Top to "5", state.activeSide to state.input)
            assertEquals("", state.reduce(BalanceHidden).input)
        }
    }

    @Test
    fun reduce_replaceUnitOfBalanceAmountWithoutRate_topNumberIsStillClearedOnHide() {
        val state = ConverterState(usd, eur).applyAll(BalanceInserted(Top, BigDecimal("5")), SelectUnit(Top, rub))

        assertEquals("5", state.input)
        assertEquals("", state.reduce(BalanceHidden).input)
    }

    @Test
    fun amountDecimals_cheapAndExpensiveAmounts_keepReadableDigits() {
        val btc = ConverterUnit.Coin("bitcoin", "BTC")
        val expected = mapOf("47642" to 2, "154.1875" to 2, "0.02467" to 6, "0.000000123" to 11, "0" to 2)
        assertEquals(expected, expected.mapValues { BigDecimal(it.key).amountDecimals(usd) })
        assertEquals(listOf(6, 14), listOf("12.5", "0.00000051782").map { BigDecimal(it).amountDecimals(btc) })
    }
}
