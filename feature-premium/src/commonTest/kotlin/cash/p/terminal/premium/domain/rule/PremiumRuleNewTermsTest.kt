package cash.p.terminal.premium.domain.rule

import cash.p.terminal.premium.domain.rule.PremiumRuleStatus.ACTIVE
import cash.p.terminal.premium.domain.rule.PremiumRuleStatus.NONE
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.math.BigDecimal
import java.math.BigInteger
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class PremiumRuleNewTermsTest {

    private val twoDollars: Prices = "0.02" to "2"

    @Test
    fun evaluate_onlyOneCoinOrOneBelow99Usd_isNone() = runTest {
        assertEquals(NONE, status(blocks = listOf(B(p = "5000"))))
        assertEquals(NONE, status(blocks = listOf(B(c = "200"))))
        assertEquals(NONE, status(blocks = listOf(B(p = "5000", c = "164"))))
        assertEquals(NONE, status(blocks = listOf(B(p = ONE_UNIT, c = ONE_UNIT))))
        assertEquals(NONE, status(snapshot = "9999" to "99", now = USUAL))
    }

    @Test
    fun evaluate_bought100UsdInBoth_activeFromPurchaseDay() = runTest {
        val state = Scenario(blocks = listOf(BOUGHT), now = DOLLAR).state()
        assertEquals(ACTIVE, state.status)
        assertEquals(dayOf(CUTOFF + 1), state.activatedDay)
        assertFalse(state.legacyLost)
    }

    @Test
    fun evaluate_boughtInPortions_activatesWhenBothReach100Usd() = runTest {
        assertEquals(ACTIVE, status(blocks = listOf(B(p = "5000"), B(c = "200"))))
        assertEquals(ACTIVE, status(blocks = listOf(B(p = "5000"), B(c = "100"), B(c = "67"))))
    }

    @Test
    fun evaluate_valueAtTheBorder_activatesFrom99Usd() = runTest {
        assertEquals(ACTIVE, status(blocks = listOf(B(p = "5000", c = "50", price = twoDollars)), now = twoDollars))
        assertEquals(
            ACTIVE,
            status(blocks = listOf(B(p = coins("5000", ONE_UNIT), c = "100", price = DOLLAR)), now = DOLLAR),
        )
        assertEquals(ACTIVE, status(blocks = listOf(B(p = "4950", c = "99", price = DOLLAR)), now = DOLLAR))
    }

    @Test
    fun evaluate_oneUnitBelow99Usd_isNone() = runTest {
        assertEquals(
            NONE,
            status(blocks = listOf(B(p = coins("4950", ONE_UNIT), c = "99", price = DOLLAR)), now = DOLLAR),
        )
        assertEquals(
            NONE,
            status(blocks = listOf(B(p = "4950", c = coins("99", ONE_UNIT), price = DOLLAR)), now = DOLLAR),
        )
    }

    @Test
    fun evaluate_priceDropWithoutSale_staysActive() = runTest {
        assertEquals(ACTIVE, status(blocks = listOf(BOUGHT), now = "0.018" to "0.9"))
        assertEquals(ACTIVE, status(blocks = listOf(BOUGHT), now = "0.0001" to "0.0001"))
        val boughtMore = listOf(B(p = "5000", c = "300", price = DOLLAR), B(c = "10", price = "0.02" to "0.2"))
        assertEquals(ACTIVE, status(blocks = boughtMore, now = "0.02" to "0.2"))
    }

    @Test
    fun evaluate_sameBlockSellAndBuyBackAfterFall_isNotASale() = runTest {
        val blocks = listOf(BOUGHT, B(c = "-50 +50", price = "0.02" to "0.2"))
        assertEquals(ACTIVE, status(blocks = blocks, now = "0.02" to "0.2"))
    }

    @Test
    fun evaluate_saleKeeping99UsdAtSaleDayPrice_staysActive() = runTest {
        assertEquals(ACTIVE, status(blocks = listOf(BOUGHT, B(c = "-50", price = twoDollars)), now = twoDollars))
        assertEquals(ACTIVE, status(blocks = listOf(BOUGHT, B(c = "-50", price = twoDollars)), now = DOLLAR))
        assertEquals(ACTIVE, status(blocks = listOf(BOUGHT, B(c = "-50.5", price = twoDollars)), now = twoDollars))
    }

    @Test
    fun evaluate_saleLeavingLessThan99Usd_losesActive() = runTest {
        assertEquals(NONE, status(blocks = listOf(BOUGHT, B(c = "-51", price = twoDollars)), now = twoDollars))
        val oneUnitMore = B(c = "-50.50000001", price = twoDollars)
        assertEquals(NONE, status(blocks = listOf(BOUGHT, oneUnitMore), now = twoDollars))
    }

    @Test
    fun evaluate_saleAfterPriceFall_losesAtSaleDayPriceEvenIfRecovered() = runTest {
        val blocks = listOf(B(p = "5000", c = "300", price = DOLLAR), B(c = "-1", price = "0.02" to "0.2"))
        assertEquals(NONE, status(blocks = blocks, now = "0.02" to "0.2"))
        assertEquals(NONE, status(blocks = blocks, now = "0.02" to "0.33"))
    }

    @Test
    fun evaluate_saleWithOneCoinBelow99Usd_losesWhicheverCoinWasSold() = runTest {
        val soldRich = listOf(B(p = "20000", c = "300", price = DOLLAR), B(p = "-5000", price = "0.02" to "0.2"))
        assertEquals(NONE, status(blocks = soldRich, now = "0.02" to "0.2"))
        val soldPoor = listOf(B(p = "5000", c = "300", price = DOLLAR), B(p = "-51", price = DOLLAR))
        assertEquals(NONE, status(blocks = soldPoor, now = DOLLAR))
    }

    @Test
    fun evaluate_salesKeeping100UsdInBoth_staysActive() = runTest {
        val sold = listOf(B(p = "10000", c = "100", price = DOLLAR), B(p = "-5000", price = DOLLAR))
        assertEquals(ACTIVE, status(blocks = sold, now = DOLLAR))
        val withPurchase = listOf(
            B(p = "5000", c = "100", price = DOLLAR),
            B(p = "+5000", c = "-50", price = twoDollars),
        )
        assertEquals(ACTIVE, status(blocks = withPurchase, now = twoDollars))
        val several = listOf(B(p = "5000", c = "400", price = DOLLAR)) + List(3) { B(c = "-100", price = DOLLAR) }
        assertEquals(ACTIVE, status(blocks = several, now = DOLLAR))
        val both = listOf(B(p = "10000", c = "200", price = DOLLAR), B(p = "-5000", c = "-100", price = DOLLAR))
        assertEquals(ACTIVE, status(blocks = both, now = DOLLAR))
    }

    @Test
    fun evaluate_soldEverything_losesWithoutAskingAPrice() = runTest {
        assertEquals(NONE, status(blocks = listOf(BOUGHT, B(c = "-100", price = MISSING)), now = MISSING))
        assertEquals(NONE, status(blocks = listOf(BOUGHT, B(p = "-5000", c = "-100", price = DOLLAR)), now = DOLLAR))
    }

    @Test
    fun evaluate_priceMissingAtSale_isUnknownNamingTheDay() = runTest {
        val sales = listOf(
            B(c = "-1", price = null to "1", block = CUTOFF + 10),
            B(p = "-1", price = "0.02" to null, block = CUTOFF + 10),
            B(c = "-1", price = "0.02" to null, block = CUTOFF + 10),
            B(p = "-1", price = null to "1", block = CUTOFF + 10),
            B(c = "-1", price = "0.01" to null, block = CUTOFF + 10),
            B(p = "-1", price = null to "0.5", block = CUTOFF + 10),
        )
        sales.forEach { sale ->
            val result = Scenario(blocks = listOf(BOUGHT, sale), now = DOLLAR).check()
            assertEquals(dayOf(CUTOFF + 10), (result as PremiumRuleResult.PriceMissing).day)
        }
    }

    @Test
    fun evaluate_priceMissingWhenLegacyIsLost_isUnknown() = runTest {
        assertUnknown(Scenario(snapshot = "0" to "100", blocks = listOf(B(p = "1", c = "-1", price = MISSING))).check())
    }

    @Test
    fun evaluate_largeSales_keepActiveOnlyAbove99Usd() = runTest {
        val million = "1000000"
        val bought = B(p = million, c = million, price = DOLLAR)
        assertEquals(ACTIVE, status(blocks = listOf(bought, B(c = "-999900", price = DOLLAR)), now = DOLLAR))
        assertEquals(NONE, status(blocks = listOf(bought, B(c = "-999902", price = DOLLAR)), now = DOLLAR))
        val cheap = "0.00001" to "0.00001"
        assertEquals(NONE, status(blocks = listOf(B(p = million, c = million, price = cheap)), now = cheap))
    }

    @Test
    fun evaluate_buyAndSellSequences_followEachBlock() = runTest {
        val lostThenTopUp = listOf(BOUGHT, B(c = "-51", price = twoDollars), B(c = "+1", price = twoDollars))
        assertEquals(ACTIVE, status(blocks = lostThenTopUp, now = twoDollars))
        val lostThenTooLittle = listOf(BOUGHT, B(c = "-51", price = DOLLAR), B(c = "+1", price = DOLLAR))
        assertEquals(NONE, status(blocks = lostThenTooLittle, now = DOLLAR))
        val lostThenOtherSale = listOf(BOUGHT, B(c = "-51", price = DOLLAR), B(p = "-1", price = DOLLAR))
        assertEquals(NONE, status(blocks = lostThenOtherSale, now = DOLLAR))
        val flipFlop = listOf(BOUGHT) + listOf("-2", "+2", "-2").map { B(c = it, price = DOLLAR) }
        assertEquals(NONE, status(blocks = flipFlop, now = DOLLAR))
        val boughtALotSoldMost = listOf(BOUGHT, B(c = "+10000", price = DOLLAR), B(c = "-10000", price = DOLLAR))
        assertEquals(ACTIVE, status(blocks = boughtALotSoldMost, now = DOLLAR))
        val fellThenSold = listOf(BOUGHT, B(c = "+400", price = DOLLAR), B(c = "-1", price = "0.02" to "0.1"))
        assertEquals(NONE, status(blocks = fellThenSold, now = "0.02" to "0.1"))
    }

    @Test
    fun evaluate_severalBuysAndSells_endsNoneAfterTheLastSale() = runTest {
        val blocks = listOf("5000" to "100", "0" to "+100", "0" to "-150", "0" to "+60", "-51" to "0")
            .map { (p, c) -> B(p = p, c = c, price = DOLLAR) }
        val state = Scenario(blocks = blocks, now = DOLLAR).state()
        assertEquals(NONE, state.status)
        assertEquals(null, state.activatedDay)
    }

    @Test
    fun evaluate_transferToSelf_changesNothing() = runTest {
        val scenario = Scenario(snapshot = "0" to "100")
        scenario.transfers += TokenTransfer(
            CUTOFF + 1,
            timeOf(CUTOFF + 1),
            PremiumCoin.COSA,
            ADDRESS,
            ADDRESS,
            units("100"),
        )
        assertEquals(PremiumRuleStatus.LEGACY, scenario.state().status)
    }

    @Test
    fun blockDeltas_recipientInOtherCase_countsForAddress() = runTest {
        val transfer = TokenTransfer(
            CUTOFF,
            timeOf(CUTOFF),
            PremiumCoin.COSA,
            OTHER,
            ADDRESS.uppercase().replace("0X", "0x"),
            units("100"),
        )
        val deltas = PremiumRule.blockDeltas(ADDRESS, listOf(transfer))
        assertEquals(listOf(BlockDelta(CUTOFF, timeOf(CUTOFF), holdings("0", "100"))), deltas)
    }

    @Test
    fun evaluate_purchaseAtLastSecondOfDay_asksPriceOf0000Utc() = runTest {
        val lastSecond = dayOf(CUTOFF + 1) + PremiumRule.DAY_SECONDS - 1
        val transfers = listOf(
            TokenTransfer(CUTOFF + 1, lastSecond, PremiumCoin.PIRATE, OTHER, ADDRESS, units("5000")),
            TokenTransfer(CUTOFF + 1, lastSecond, PremiumCoin.COSA, OTHER, ADDRESS, units("100")),
        )
        val prices = FakePrices().apply { set(dayOf(CUTOFF + 1), DOLLAR) }
        val result = PremiumRule.evaluate(
            checkpoint = null,
            deltas = PremiumRule.blockDeltas(ADDRESS, transfers),
            snapshot = moment(CUTOFF),
            finalized = ChainMoment(CUTOFF + 1, lastSecond),
            finalizedBalances = holdings("5000", "100"),
            prices = prices,
        )
        assertEquals(ACTIVE, result.evaluatedState().status)
        assertEquals(List(2) { dayOf(CUTOFF + 1) }, prices.asked)
    }

    @Test
    fun dayStart_anyMoment_is0000Utc() {
        val day = PremiumRule.DAY_SECONDS
        mapOf(
            0L to 0L,
            day - 1 to 0L,
            day to day,
            1_765_238_400L + 45_296 to 1_765_238_400L,
        ).forEach { (timestamp, expected) ->
            assertEquals(expected, PremiumRule.dayStart(timestamp))
        }
    }

    @Test
    fun requiredCoins_price_wholeCoinsRoundedUpOnlyWhenNotExact() {
        mapOf(
            "0.021" to 4762, "0.6" to 167, "3" to 34, "7" to 15, "0.019999999999999999" to 5001,
            "0.02" to 5000, "1" to 100, "0.5" to 200, "0.00001" to 10_000_000, "100" to 1,
        ).forEach { (price, coins) ->
            assertEquals(
                BigInteger.valueOf(coins.toLong()),
                PremiumRule.requiredCoins(BigDecimal(price)),
                "price $price",
            )
        }
    }
}
