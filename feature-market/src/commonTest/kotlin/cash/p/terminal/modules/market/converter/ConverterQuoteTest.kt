package cash.p.terminal.modules.market.converter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.math.RoundingMode

class ConverterQuoteTest {

    private val usd = ConverterUnit.Fiat("USD")
    private val eur = ConverterUnit.Fiat("EUR")
    private val rub = ConverterUnit.Fiat("RUB")
    private val bitcoin = ConverterUnit.Coin("bitcoin", "BTC")
    private val ethereum = ConverterUnit.Coin("ethereum", "ETH")
    private val tether = mapOf("usd" to "1", "eur" to "0.92", "rub" to "92").mapValues { BigDecimal(it.value) }

    private fun buildQuote(
        first: ConverterUnit,
        second: ConverterUnit,
        coinPrices: Map<String, Map<String, String>> = emptyMap(),
        tetherPrices: Map<String, BigDecimal> = tether,
        updatedAt: Long = 0,
        serverTime: Long = 0,
    ) = buildConverterQuote(
        first, second,
        coinPrices.mapValues { (_, prices) -> prices.mapValues { BigDecimal(it.value) } },
        tetherPrices, updatedAt, serverTime,
    )

    private fun assertNumber(expected: String, actual: BigDecimal?) =
        assertEquals("$expected vs $actual", 0, BigDecimal(expected).compareTo(actual ?: BigDecimal("-1")))

    @Test
    fun convert_rubToUsdAt92_returnsExactAmount() {
        val result = buildQuote(rub, usd).convert(BigDecimal("9203.22"), rub, usd)

        assertNumber("100.035", result)
    }

    @Test
    fun convert_eurToUsdAndRub_matchesMockRates() {
        val quoteEurUsd = buildQuote(eur, usd)
        val quoteEurRub = buildQuote(eur, rub)

        assertNumber("100", quoteEurUsd.convert(BigDecimal("92"), eur, usd))
        assertNumber("9200", quoteEurRub.convert(BigDecimal("92"), eur, rub))
        assertNumber("92", quoteEurUsd.convert(BigDecimal("100"), usd, eur))
    }

    @Test
    fun convert_tetherCoinPricedAt99Cents_usesCoinPriceNotOneDollar() {
        val usdt = ConverterUnit.Coin("tether", "USDT")
        val quote = buildQuote(usdt, usd, coinPrices = mapOf("tether" to mapOf("usd" to "0.99")))

        assertNumber("99", quote.convert(BigDecimal("100"), usdt, usd))
    }

    @Test
    fun convert_coinToFiat_usesDirectPriceInThatFiat() {
        val quote = buildQuote(
            bitcoin, rub,
            coinPrices = mapOf("bitcoin" to mapOf("usd" to "50000", "rub" to "4500000")),
        )

        assertNumber("2250000", quote.convert(BigDecimal("0.5"), bitcoin, rub))
    }

    @Test
    fun convert_fiatToCoin_usesDirectPriceOfTheCoin() {
        val quote = buildQuote(
            rub, bitcoin,
            coinPrices = mapOf("bitcoin" to mapOf("usd" to "50000", "rub" to "4500000")),
        )

        assertNumber("0.5", quote.convert(BigDecimal("2250000"), rub, bitcoin))
    }

    @Test
    fun convert_coinToCoinWithDirectPrice_usesIt() {
        val quote = buildQuote(
            ethereum, bitcoin,
            coinPrices = mapOf(
                "ethereum" to mapOf("usd" to "3000", "btc" to "0.07"),
                "bitcoin" to mapOf("usd" to "50000"),
            ),
        )

        assertNumber("0.14", quote.convert(BigDecimal("2"), ethereum, bitcoin))
    }

    @Test
    fun convert_coinToCoinWithoutDirectPrice_goesThroughUsd() {
        val quote = buildQuote(
            ethereum, bitcoin,
            coinPrices = mapOf(
                "ethereum" to mapOf("usd" to "3000"),
                "bitcoin" to mapOf("usd" to "50000"),
            ),
        )

        assertNumber("0.06", quote.convert(BigDecimal.ONE, ethereum, bitcoin))
        assertNumber(
            BigDecimal("50000").divide(BigDecimal("3000"), 34, RoundingMode.HALF_UP).toPlainString(),
            quote.convert(BigDecimal.ONE, bitcoin, ethereum),
        )
    }

    @Test
    fun convert_cheapAsset_keepsPrecision() {
        val cheapCoin = ConverterUnit.Coin("cheap", "CHEAP")
        val quote = buildQuote(cheapCoin, usd, coinPrices = mapOf("cheap" to mapOf("usd" to "0.000000000012345")))

        assertNumber("12.345", quote.convert(BigDecimal("1000000000000"), cheapCoin, usd))
        assertNumber("0.000000000012345", quote.convert(BigDecimal.ONE, cheapCoin, usd))
    }

    @Test
    fun convert_incompleteTetherAnswer_hasNoPriceForMissingFiat() {
        val quote = buildQuote(rub, usd, tetherPrices = mapOf("usd" to BigDecimal.ONE))

        assertFalse(quote.hasPrice(rub))
        assertTrue(quote.hasPrice(usd))
        assertNull(quote.convert(BigDecimal.TEN, rub, usd))
    }

    @Test
    fun convert_emptyTetherAnswer_noPriceForAnyFiat() {
        val quote = buildQuote(eur, rub, tetherPrices = emptyMap())

        assertNull(quote.convert(BigDecimal.TEN, eur, rub))
    }

    @Test
    fun convert_zeroCoinPrice_hasNoPrice() {
        val quote = buildQuote(bitcoin, usd, coinPrices = mapOf("bitcoin" to mapOf("usd" to "0")))

        assertFalse(quote.hasPrice(bitcoin))
        assertNull(quote.convert(BigDecimal.ONE, bitcoin, usd))
    }

    @Test
    fun convert_zeroPriceOfTargetUnit_returnsNullNotInfinity() {
        val quote = ConverterQuote(
            prices = mapOf(
                usd.key to UnitPrice(BigDecimal.ONE, BigDecimal.ONE),
                bitcoin.key to UnitPrice(BigDecimal.ZERO, BigDecimal.ONE),
            ),
            updatedAt = 0,
            serverTime = 0,
        )

        assertNull(quote.convert(BigDecimal.ONE, usd, bitcoin))
    }

    @Test
    fun buildConverterQuote_sameTickerDifferentId_isNotMixedUp() {
        val wrapped = ConverterUnit.Coin("wrapped-bitcoin", "BTC")
        val quote = buildQuote(
            wrapped, usd,
            coinPrices = mapOf(
                "bitcoin" to mapOf("usd" to "50000"),
                "wrapped-bitcoin" to mapOf("usd" to "49000"),
            ),
        )

        assertNumber("49000", quote.convert(BigDecimal.ONE, wrapped, usd))
        assertFalse(quote.hasPrice(bitcoin))
    }

    @Test
    fun buildConverterQuote_targetSharesBitcoinTicker_ignoresDirectBitcoinPrice() {
        val fakeBitcoin = ConverterUnit.Coin("fake-bitcoin", "BTC")
        val quote = buildQuote(
            ethereum, fakeBitcoin,
            coinPrices = mapOf(
                "ethereum" to mapOf("usd" to "3000", "btc" to "0.06"),
                "fake-bitcoin" to mapOf("usd" to "2"),
            ),
        )

        assertNumber("1500", quote.convert(BigDecimal.ONE, ethereum, fakeBitcoin))
    }

    @Test
    fun isStale_olderThanThirtyMinutes_true() {
        val minute = 60_000L

        assertTrue(buildQuote(eur, usd, updatedAt = 0, serverTime = 30 * minute + 1).isStale)
        assertFalse(buildQuote(eur, usd, updatedAt = 0, serverTime = 30 * minute).isStale)
    }
}
