package cash.p.terminal.modules.multiswap

import cash.p.terminal.wallet.amount.AmountUnit
import cash.p.terminal.wallet.amount.BitcoinUnit
import cash.p.terminal.wallet.amount.amountUnit
import io.horizontalsystems.core.AmountInputResult
import io.horizontalsystems.core.entities.BlockchainType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal

class SwapAmountInputTest {
    private val input = SwapAmountInput()
    private val sats = amountUnit(BlockchainType.Bitcoin, "BTC", 8, BitcoinUnit.Sats)

    @Test
    fun onText_validText_keepsTextAsTyped() {
        val result = input.onText(SwapAmountDirection.In, SwapInputMode.Token, "1,50", coin(18))

        assertEquals(AmountInputResult.Valid(BigDecimal("1.50")), result)
        assertEquals("1,50", input.displayText(SwapAmountDirection.In, SwapInputMode.Token, BigDecimal("1.5")))
        assertNull(input.formatError)
    }

    @Test
    fun onText_tooManyDecimals_formatErrorOnThatSide() {
        input.onText(SwapAmountDirection.Out, SwapInputMode.Token, "1,1234567", coin(6))

        assertEquals(SwapAmountFormatError(SwapAmountDirection.Out, 6), input.formatError)
        assertEquals("1,1234567", input.displayText(SwapAmountDirection.Out, SwapInputMode.Token, null))
    }

    @Test
    fun onText_malformedWithoutCoin_noFormatErrorUntilCoinSet() {
        input.onText(SwapAmountDirection.Out, SwapInputMode.Token, "-1", null)
        assertNull(input.formatError)

        input.changeUnit(coin(6))

        assertEquals(SwapAmountFormatError(SwapAmountDirection.Out, 6), input.formatError)
    }

    @Test
    fun changeUnit_newCoinTakesTheText_clearsFormatError() {
        input.onText(SwapAmountDirection.In, SwapInputMode.Token, "1,1234567", coin(6))

        assertEquals(AmountInputResult.Valid(BigDecimal("1.1234567")), input.changeUnit(coin(18)))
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
        input.onText(SwapAmountDirection.In, SwapInputMode.Token, "0.004544506016833221", coin(18))

        assertEquals("0.004544506016833221", input.displayText(SwapAmountDirection.In, SwapInputMode.Token, null))
    }

    @Test
    fun displayText_otherSideOrMode_formatsValueWithoutTrailingZeros() {
        input.onText(SwapAmountDirection.In, SwapInputMode.Token, "1", coin(18))

        assertEquals("119.9", input.displayText(SwapAmountDirection.In, SwapInputMode.Fiat, BigDecimal("119.900")))
        assertEquals("2", input.displayText(SwapAmountDirection.Out, SwapInputMode.Token, BigDecimal("2.000000")))
        assertEquals("", input.displayText(SwapAmountDirection.Out, SwapInputMode.Token, null))
    }

    @Test
    fun replace_afterFormatError_setsFormattedValueAndClearsError() {
        input.onText(SwapAmountDirection.In, SwapInputMode.Token, "abc", coin(18))

        input.replace(SwapAmountDirection.In, SwapInputMode.Token, BigDecimal("2.500"), coin(18))

        assertEquals("2.5", input.displayText(SwapAmountDirection.In, SwapInputMode.Token, null))
        assertNull(input.formatError)
    }

    @Test
    fun clear_typedText_dropsSourceAndError() {
        input.onText(SwapAmountDirection.In, SwapInputMode.Token, "abc", coin(18))

        input.clear()

        assertNull(input.source)
        assertNull(input.formatError)
    }

    @Test
    fun switchPairs_typedCoinOnReceiveSide_movesUpWithItsError() {
        input.onText(SwapAmountDirection.Out, SwapInputMode.Token, "1,1234567", coin(6))

        input.switchPairs(SwapInputMode.Token, null, coin(18))

        assertEquals(
            SwapInputSource(SwapAmountDirection.In, SwapInputMode.Token, "1,1234567", coin(6)),
            input.source,
        )
        assertEquals(SwapAmountFormatError(SwapAmountDirection.In, 6), input.formatError)
    }

    @Test
    fun switchPairs_typedOnPaySide_replacedByMovedAmount() {
        input.onText(SwapAmountDirection.In, SwapInputMode.Fiat, "100", coin(2))

        input.switchPairs(SwapInputMode.Token, BigDecimal("0.0300"), coin(18))

        assertEquals(
            SwapInputSource(SwapAmountDirection.In, SwapInputMode.Token, "0.03", coin(18), BigDecimal("0.0300")),
            input.source,
        )
    }

    @Test
    fun switchPairs_typedFiatOnReceiveSide_movesUpAsTyped() {
        input.onText(SwapAmountDirection.Out, SwapInputMode.Fiat, "100,5", coin(2))

        input.switchPairs(SwapInputMode.Token, BigDecimal("3"), coin(18))

        assertEquals(
            SwapInputSource(SwapAmountDirection.In, SwapInputMode.Fiat, "100,5", coin(2), BigDecimal("100.5")),
            input.source,
        )
    }

    @Test
    fun switchPairs_fiatValueForPaySide_replacesTextInFiat() {
        input.onText(SwapAmountDirection.In, SwapInputMode.Fiat, "100", coin(2))

        input.switchPairs(SwapInputMode.Fiat, BigDecimal("246.900"), coin(2))

        assertEquals(
            SwapInputSource(SwapAmountDirection.In, SwapInputMode.Fiat, "246.9", coin(2), BigDecimal("246.900")),
            input.source,
        )
    }

    @Test
    fun onText_satsWithSeparator_formatErrorAsksForWholeSats() {
        listOf("1,000", "0.005").forEach { text ->
            assertEquals(AmountInputResult.Invalid, input.onText(In, Token, text, sats))
            assertEquals(true, input.formatError?.wholeSats)
        }
    }

    @Test
    fun displayText_calculatedSats_cutDownToWholeSat() {
        assertEquals("4544", input.displayText(In, Token, BigDecimal("0.000045449999"), sats))
        assertEquals("0", input.displayText(In, Token, BigDecimal("0.000000009"), sats))
    }

    @Test
    fun changeUnit_betweenBtcAndEth_rewritesTheSameAmount() {
        input.onText(In, Token, "300000", sats)

        assertEquals(AmountInputResult.Valid(BigDecimal("0.003")), input.changeUnit(coin(18)))
        assertEquals("0.003", input.source?.text)
        assertEquals(AmountInputResult.Valid(BigDecimal("0.003")), input.changeUnit(sats))
        assertEquals("300000", input.source?.text)
    }

    @Test
    fun changeUnit_ethAmountSmallerThanSat_errorInSatsAndIntactBackInEth() {
        input.onText(In, Token, "0.123456789", coin(18))

        assertEquals(AmountInputResult.Invalid, input.changeUnit(sats))
        assertEquals("12345678.9", input.source?.text)
        assertEquals(true, input.formatError?.wholeSats)

        assertEquals(AmountInputResult.Valid(BigDecimal("0.123456789")), input.changeUnit(coin(18)))
        assertEquals("0.123456789", input.source?.text)
        assertNull(input.formatError)
    }

    @Test
    fun changeUnit_invalidTextAndOtherUnit_clearsText() {
        input.onText(In, Token, "1,000", sats)

        assertEquals(AmountInputResult.Empty, input.changeUnit(coin(18)))
        assertEquals("", input.source?.text)
        assertNull(input.formatError)
    }

    @Test
    fun changeUnit_noCoinBefore_textStaysAndIsReadInSats() {
        input.onText(In, Token, "1000", null)

        assertEquals(AmountInputResult.Valid(BigDecimal("0.00001")), input.changeUnit(sats))
        assertEquals("1000", input.source?.text)
    }

    private fun coin(decimals: Int) = AmountUnit("TST", decimals)

    private companion object {
        val In = SwapAmountDirection.In
        val Token = SwapInputMode.Token
    }
}
