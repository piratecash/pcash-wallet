package cash.p.terminal.modules.market.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal

class HoldingsSummaryTest {

    private val btc = holding("bitcoin", "600")
    private val eth = holding("ethereum", "400")

    @Test
    fun total_excludedPartAndMissingPrice_sumsOnlyCountedValues() {
        val partlyExcluded = holding("tether", value = "50", countedValue = "20")
        val unpriced = holding("unknown", null)

        assertAmount("1020", holdings(btc, eth, partlyExcluded, unpriced).total())
    }

    @Test
    fun total_rowHiddenButTotalVisible_staysVisible() {
        assertAmount("1000", holdings(btc, eth.copy(isHidden = true)).total())
    }

    @Test
    fun total_hiddenOnBalanceScreen_isNull() {
        assertNull(holdings(btc, eth, isTotalHidden = true).total())
    }

    @Test
    fun subtotal_visibleRows_sumsOnlyFiltered() {
        assertAmount("400", holdings(btc, eth).subtotal(listOf(eth)))
    }

    @Test
    fun subtotal_hiddenCoinFound_isNull() {
        val hidden = eth.copy(isHidden = true)

        assertNull(holdings(btc, hidden).subtotal(listOf(btc, hidden)))
    }

    @Test
    fun subtotal_hiddenCoinNotFound_isVisible() {
        assertAmount("600", holdings(btc, eth.copy(isHidden = true)).subtotal(listOf(btc)))
    }

    @Test
    fun subtotal_totalHidden_isNull() {
        assertNull(holdings(btc, eth, isTotalHidden = true).subtotal(listOf(btc)))
    }

    @Test
    fun sharePercent_visibleRowAndTotal_returnsPartOfTotal() {
        assertAmount("60", holdings(btc, eth).sharePercent(btc))
    }

    @Test
    fun sharePercent_partlyExcludedCoin_countsOnlyItsCountedPart() {
        val partlyExcluded = holding("tether", value = "900", countedValue = "100")

        assertAmount("20", holdings(eth, partlyExcluded).sharePercent(partlyExcluded))
    }

    @Test
    fun sharePercent_totalHidden_isNullEvenForVisibleRow() {
        assertNull(holdings(btc, eth, isTotalHidden = true).sharePercent(btc))
    }

    @Test
    fun sharePercent_rowHidden_isNull() {
        val hidden = btc.copy(isHidden = true)

        assertNull(holdings(hidden, eth).sharePercent(hidden))
    }

    @Test
    fun sharePercent_noPriceOrZeroTotal_isNull() {
        val unpriced = holding("unknown", null)
        val empty = holding("empty", "0")

        assertNull(holdings(btc, unpriced).sharePercent(unpriced))
        assertNull(holdings(empty).sharePercent(empty))
    }

    @Test
    fun change_severalCoins_comparesWithValueAtTheStart() {
        // 600 was 500, 400 was 500.
        val rise = holdings(btc, eth).change(mapOf("bitcoin" to BigDecimal("20"), "ethereum" to BigDecimal("-20")))
        assertAmount("0", rise?.value)
        assertAmount("0", rise?.percent)

        val single = holdings(btc).change(mapOf("bitcoin" to BigDecimal("20")))
        assertAmount("100", single?.value)
        assertAmount("20", single?.percent)
    }

    @Test
    fun change_coinWithoutUsablePercent_isLeftOutOfBothSides() {
        val changes = mapOf("bitcoin" to BigDecimal("20"), "ethereum" to BigDecimal("-100"))

        val change = holdings(btc, eth, holding("tether", "70")).change(changes)

        assertAmount("100", change?.value)
        assertAmount("20", change?.percent)
    }

    @Test
    fun change_excludedPart_doesNotTakePart() {
        val partlyExcluded = holding("bitcoin", value = "900", countedValue = "600")

        assertAmount("100", holdings(partlyExcluded).change(mapOf("bitcoin" to BigDecimal("20")))?.value)
    }

    @Test
    fun change_nothingTakesPart_isNull() {
        assertNull(holdings(btc).change(emptyMap()))
        assertNull(holdings(btc).change(mapOf("bitcoin" to BigDecimal("-100"))))
        assertNull(holdings(holding("bitcoin", null)).change(mapOf("bitcoin" to BigDecimal("20"))))
        assertNull(holdings(holding("bitcoin", "0")).change(mapOf("bitcoin" to BigDecimal("20"))))
    }

    @Test
    fun change_totalHidden_isNull() {
        val changes = mapOf("bitcoin" to BigDecimal("20"))
        assertNotNull(holdings(btc).change(changes))

        assertNull(holdings(btc, isTotalHidden = true).change(changes))
    }

    private fun holdings(vararg items: MarketHolding, isTotalHidden: Boolean = false) = MarketHoldings(
        accountId = "account",
        currencyCode = "USD",
        isTotalHidden = isTotalHidden,
        items = items.toList(),
    )

    private fun holding(uid: String, value: String?, countedValue: String? = value) = MarketHolding(
        coinUid = uid,
        symbol = uid,
        name = uid,
        imageUrl = null,
        isCustom = false,
        amount = BigDecimal.ONE,
        price = value?.let(::BigDecimal),
        value = value?.let(::BigDecimal),
        countedValue = countedValue?.let(::BigDecimal),
        isPartlyExcluded = value != countedValue,
        isHidden = false,
    )

    private fun assertAmount(expected: String, actual: BigDecimal?) {
        assertEquals(BigDecimal(expected).stripTrailingZeros(), actual?.stripTrailingZeros())
    }
}
