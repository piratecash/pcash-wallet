package cash.p.terminal.premium.domain.rule

import cash.p.terminal.premium.domain.rule.PremiumRuleStatus.ACTIVE
import cash.p.terminal.premium.domain.rule.PremiumRuleStatus.LEGACY
import cash.p.terminal.premium.domain.rule.PremiumRuleStatus.NONE
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PremiumRuleDayScanTest {

    private val low: Prices = "0.02" to "0.5"
    private val high: Prices = DOLLAR
    private val veryLow: Prices = "0.02" to "0.1"

    @Test
    fun evaluate_priceRiseBetweenTransfers_activatesOnThatDayAndLaterFallKeepsIt() = runTest {
        val blocks = listOf(B(p = "5000", c = "100", price = low), B(p = "+1", price = veryLow, block = CUTOFF + 10))
        val state = Scenario(
            blocks = blocks,
            now = veryLow,
            dayPrices = mapOf(CUTOFF + 5 to high, CUTOFF + 6 to low),
        ).state()
        assertEquals(ACTIVE, state.status)
        assertEquals(dayOf(CUTOFF + 5), state.activatedDay)
    }

    @Test
    fun evaluate_priceRiseWithoutTransfers_activatesOnFinalizedDay() = runTest {
        val scenario = Scenario(blocks = listOf(B(p = "5000", c = "100", price = low)), now = high)
        assertEquals(dayOf(scenario.finalizedBlock), scenario.state().activatedDay)
        assertEquals(NONE, status(blocks = listOf(B(p = "5000", c = "100", price = low)), now = low))
        val heldBelowOldThresholds = Scenario(snapshot = "9999" to "99", now = "0.02" to "2")
        assertEquals(dayOf(heldBelowOldThresholds.finalizedBlock), heldBelowOldThresholds.state().activatedDay)
    }

    @Test
    fun evaluate_snapshotDay_isScannedButNotTheDayBefore() = runTest {
        val onSnapshotDay = Scenario(
            snapshot = "9999" to "99",
            dayPrices = mapOf(CUTOFF to high, CUTOFF + 1 to low),
        ).state()
        assertEquals(ACTIVE to dayOf(CUTOFF), onSnapshotDay.status to onSnapshotDay.activatedDay)
        val dayBefore = Scenario(
            snapshot = "9999" to "99",
            dayPrices = mapOf(CUTOFF - 1 to high, CUTOFF to low),
        ).state()
        assertEquals(NONE to null, dayBefore.status to dayBefore.activatedDay)
    }

    @Test
    fun evaluate_scanAfterAnEvent_startsOnTheNextDay() = runTest {
        val scenario = Scenario(blocks = listOf(B(p = "5000", c = "100", price = low)), now = low, headGap = 23)
        scenario.check()
        assertEquals(listOf(1001L, 1001, 1002, 1002, 1003, 1003, 1004, 1004).map(::dayOf), scenario.prices.asked)
    }

    @Test
    fun evaluate_priceRiseOnTheDayOfASale_activatesBeforeTheSaleIsChecked() = runTest {
        val blocks = listOf(B(p = "5000", c = "100", price = low), B(c = "-1", price = "0.02" to "2"))
        val state = Scenario(blocks = blocks, now = low).state()
        assertEquals(ACTIVE to dayOf(CUTOFF + 2), state.status to state.activatedDay)
    }

    @Test
    fun evaluate_saleAfterPriceActivation_isCheckedAtSaleDayPrice() = runTest {
        mapOf(low to NONE, high to ACTIVE).forEach { (salePrice, expected) ->
            val blocks = listOf(
                B(p = "5000", c = "100", price = low),
                B(c = "-1", price = salePrice, block = CUTOFF + 10),
            )
            val scenario = Scenario(
                blocks = blocks,
                now = low,
                dayPrices = mapOf(CUTOFF + 5 to high, CUTOFF + 6 to low),
            )
            assertEquals(expected, scenario.state().status)
        }
    }

    @Test
    fun evaluate_activeLostOnSale_returnsOnTheDayThePriceRecovered() = runTest {
        val blocks = listOf(B(p = "5000", c = "300", price = DOLLAR), B(c = "-1", price = "0.02" to "0.2"))
        val scenario = Scenario(blocks = blocks, now = DOLLAR)
        val state = scenario.state()
        assertEquals(ACTIVE to dayOf(scenario.finalizedBlock), state.status to state.activatedDay)
    }

    @Test
    fun evaluate_activation_stopsTheScan() = runTest {
        val scenario = Scenario(
            blocks = listOf(B(p = "5000", c = "100", price = low)),
            now = low,
            dayPrices = mapOf(CUTOFF + 3 to high, CUTOFF + 5 to MISSING),
        )
        assertEquals(dayOf(CUTOFF + 3), scenario.state().activatedDay)
        assertFalse(dayOf(CUTOFF + 4) in scenario.prices.asked)
    }

    @Test
    fun evaluate_missingPriceOnAScannedDay_isUnknownNamingTheDay() = runTest {
        listOf(MISSING, null to "0.5", "0.02" to null).forEach { missing ->
            val scenario = Scenario(
                blocks = listOf(B(p = "5000", c = "100", price = low)),
                dayPrices = mapOf(CUTOFF + 3 to missing),
            )
            assertEquals(dayOf(CUTOFF + 3), (scenario.check() as PremiumRuleResult.PriceMissing).day)
        }
        val finalizedDayMissing = Scenario(blocks = listOf(B(p = "1", c = "1")), now = MISSING)
        assertEquals(
            dayOf(finalizedDayMissing.finalizedBlock),
            (finalizedDayMissing.check() as PremiumRuleResult.PriceMissing).day,
        )
    }

    @Test
    fun evaluate_zeroBalance_neverAsksAPrice() = runTest {
        val scan = Scenario(blocks = listOf(B(c = "500", price = "1" to "1")), dayPrices = mapOf(CUTOFF + 3 to MISSING))
        assertEquals(NONE, scan.state().status)
        val purchase = Scenario(blocks = listOf(B(c = "1", price = MISSING)), now = MISSING)
        assertEquals(NONE, purchase.state().status)
        assertEquals(emptyList(), scan.prices.asked + purchase.prices.asked)
    }

    @Test
    fun evaluate_legacyHolder_isNotScanned() = runTest {
        val scenario = Scenario(
            snapshot = "0" to "100",
            blocks = listOf(B(p = "1", block = CUTOFF + 10)),
            now = "1" to "1",
        )
        val state = scenario.state()
        assertEquals(LEGACY to null, state.status to state.activatedDay)
        assertEquals(emptyList(), scenario.prices.asked)
    }

    @Test
    fun evaluate_finality_onlyBlocksUpToFinalizedCount() = runTest {
        assertEquals(
            LEGACY,
            status(snapshot = "0" to "100", blocks = listOf(B(c = "-1", block = CUTOFF + 50)), headGap = 5),
        )
        assertEquals(NONE, status(snapshot = "0" to "100", blocks = listOf(B(c = "-1")), headGap = 20))
        assertEquals(LEGACY, status(snapshot = "0" to "100", headGap = 20))
        val recent = Scenario(blocks = listOf(B(p = "5000"), B(c = "200", block = CUTOFF + 50)), headGap = 5)
        assertEquals(NONE to null, recent.state().let { it.status to it.activatedDay })
        recent.head = CUTOFF + 70
        assertEquals(ACTIVE, recent.state().status)
    }

    @Test
    fun evaluate_transfersAboveTheFinalizedBlock_areIgnored() = runTest {
        val arrival = CUTOFF + 50
        assertEquals(
            LEGACY,
            status(snapshot = "0" to "100", blocks = listOf(B(c = "-1", block = arrival)), headGap = 19),
        )
        val sale = listOf(BOUGHT, B(c = "-51", price = "0.02" to "2", block = arrival))
        assertEquals(ACTIVE, status(blocks = sale, headGap = 19, now = DOLLAR))
        val purchase = listOf(B(p = "5000", price = DOLLAR), B(c = "100", price = DOLLAR, block = arrival))
        assertEquals(NONE, status(blocks = purchase, headGap = 19, now = DOLLAR))
        val atHead = listOf(B(p = "5000", c = "100", price = DOLLAR, block = arrival))
        assertEquals(NONE, status(blocks = atHead, headGap = 0, now = DOLLAR))
        val atFinalized = Scenario(blocks = atHead, headGap = 20, now = DOLLAR).state()
        assertEquals(ACTIVE to dayOf(arrival), atFinalized.status to atFinalized.activatedDay)
    }

    @Test
    fun evaluate_activationBelowAnUnfinalizedSale_isFoundAgainOnceTheSaleIsFinal() = runTest {
        listOf(veryLow to (NONE to null), high to (ACTIVE to dayOf(CUTOFF + 35))).forEach { (salePrice, second) ->
            val saleBlock = CUTOFF + 50
            val blocks = listOf(
                B(p = "5000", c = "300", price = veryLow),
                B(c = "-100", price = salePrice, block = saleBlock),
            )
            val scenario = Scenario(blocks = blocks, now = high, headGap = 5)
            val first = scenario.check()
            assertEquals(ACTIVE to dayOf(CUTOFF + 35), first.evaluatedState().let { it.status to it.activatedDay })
            assertEquals(CUTOFF + 35, (first as PremiumRuleResult.Evaluated).asOfBlock)

            scenario.head = saleBlock + 100
            scenario.prices.set(dayOf(scenario.finalizedBlock), veryLow)
            assertEquals(second, scenario.state().let { it.status to it.activatedDay })
        }
    }

    @Test
    fun evaluate_historyNotMatchingFinalizedBalances_isUnknown() = runTest {
        val scenario = Scenario(snapshot = "0" to "100")
        val result = PremiumRule.evaluate(
            checkpoint = null,
            deltas = PremiumRule.blockDeltas(ADDRESS, scenario.transfers),
            snapshot = moment(CUTOFF),
            finalized = moment(scenario.finalizedBlock),
            finalizedBalances = scenario.balancesAt(scenario.finalizedBlock) + holdings("0", "1"),
            prices = scenario.prices,
        )
        assertEquals(PremiumRuleResult.HistoryMismatch, result)
    }

    @Test
    fun nextStatus_legacyLostWithOneCoinAtZero_needsNoPrice() = runTest {
        val legacy = Scenario(snapshot = "10000" to "0").state()
        val next = PremiumRule.nextStatus(legacy, holdings("-1", "0"), dayOf(CUTOFF + 200), FakePrices())
        assertEquals(NONE, next?.status)
        assertTrue(next?.legacyLost == true)
    }

    @Test
    fun nextStatus_saleWithoutDayPrice_isNull() = runTest {
        val active = Scenario(blocks = listOf(BOUGHT), now = DOLLAR).state()
        assertEquals(null, PremiumRule.nextStatus(active, holdings("0", "-1"), dayOf(CUTOFF + 200), FakePrices()))
    }

    @Test
    fun nextStatus_saleKeeping99Usd_staysActive() = runTest {
        val active = Scenario(blocks = listOf(BOUGHT), now = DOLLAR).state()
        val prices = FakePrices().apply { set(dayOf(CUTOFF + 200), DOLLAR) }
        assertEquals(ACTIVE, PremiumRule.nextStatus(active, holdings("-50", "-1"), dayOf(CUTOFF + 200), prices)?.status)
        assertEquals(NONE, PremiumRule.nextStatus(active, holdings("-51", "0"), dayOf(CUTOFF + 200), prices)?.status)
    }
}
