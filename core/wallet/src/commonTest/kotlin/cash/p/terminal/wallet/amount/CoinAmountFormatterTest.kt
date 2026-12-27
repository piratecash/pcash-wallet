package cash.p.terminal.wallet.amount

import cash.p.terminal.core.managers.NumberFormatter
import cash.p.terminal.resources.CoinPage_MarketCap_Million
import cash.p.terminal.resources.LargeNumberFormat
import cash.p.terminal.resources.Res
import io.horizontalsystems.core.Translator
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.math.BigDecimal
import java.util.Locale
import kotlin.test.assertEquals

class CoinAmountFormatterTest {

    private val bitcoinUnit = MutableStateFlow(BitcoinUnit.Sats)
    private val unitProvider = object : BitcoinUnitProvider {
        override val bitcoinUnitFlow = bitcoinUnit
    }
    private val numberFormatter = NumberFormatter(mockk { every { currentLocale } returns Locale.US })
    private val formatter = CoinAmountFormatter(numberFormatter, unitProvider)

    @Before
    fun setUp() {
        mockkObject(Translator)
        every { Translator.getString(Res.string.CoinPage_MarketCap_Million) } returns "M"
        every { Translator.getString(Res.string.LargeNumberFormat, *anyVararg()) } answers {
            secondArg<Array<Any>>().joinToString("")
        }
    }

    @After
    fun tearDown() {
        unmockkObject(Translator)
    }

    private fun bitcoin() = formatter.unit(BlockchainType.Bitcoin, "BTC", 8)

    @Test
    fun full_sats_convertsBeforeRounding() {
        assertEquals("384,304 sats", formatter.full(BigDecimal("0.00384304"), bitcoin()))
        assertEquals("1 sats", formatter.full(BigDecimal("0.00000001"), bitcoin()))
        assertEquals("2,100,000,000,000,000 sats", formatter.full(BigDecimal("21000000"), bitcoin()))
        assertEquals("0 sats", formatter.full(BigDecimal.ZERO, bitcoin()))
    }

    @Test
    fun short_sats_abbreviatesTheSatsNumber() {
        assertEquals("50M sats", formatter.short(BigDecimal("0.5"), bitcoin()))
    }

    @Test
    fun exact_sats_keepsEveryDigit() {
        assertEquals("123,456,789,012 sats", formatter.exact(BigDecimal("1234.56789012"), bitcoin()))
    }

    @Test
    fun withoutCode_onlySatsAreNamed() {
        val value = BigDecimal("0.0001")
        val litecoin = formatter.unit(BlockchainType.Litecoin, "LTC", 8)

        assertEquals("10,000 sats", formatter.full(value, bitcoin(), showCode = false))
        assertEquals("0.0001", formatter.full(value, litecoin, showCode = false))
    }

    @Test
    fun everyForm_btcChosen_equalsNumberFormatter() {
        bitcoinUnit.value = BitcoinUnit.Btc

        listOf("0", "0.00000001", "0.00384304", "1.23456789", "21000000", "-0.5").map(::BigDecimal).forEach {
            assertEquals(numberFormatter.formatCoinFull(it, "BTC", 8), formatter.full(it, bitcoin()))
            assertEquals(numberFormatter.formatCoinShort(it, "BTC", 8), formatter.short(it, bitcoin()))
            assertEquals(numberFormatter.formatCoinNotRounded(it, "BTC", 8), formatter.exact(it, bitcoin()))
            assertEquals(numberFormatter.formatCoinFull(it, null, 8), formatter.full(it, bitcoin(), showCode = false))
        }
    }

    @Test
    fun unit_changedLater_isReadAnew() {
        assertEquals("sats", bitcoin().code)

        bitcoinUnit.value = BitcoinUnit.Btc

        assertEquals("BTC", bitcoin().code)
    }
}
