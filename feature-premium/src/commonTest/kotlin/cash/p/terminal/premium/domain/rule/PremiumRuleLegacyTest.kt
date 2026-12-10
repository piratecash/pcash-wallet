package cash.p.terminal.premium.domain.rule

import cash.p.terminal.premium.domain.rule.PremiumRuleStatus.ACTIVE
import cash.p.terminal.premium.domain.rule.PremiumRuleStatus.LEGACY
import cash.p.terminal.premium.domain.rule.PremiumRuleStatus.NONE
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.math.BigInteger
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PremiumRuleLegacyTest {

    @Test
    fun evaluate_thresholdsAtSnapshot_legacyFromEitherCoinExactlyAtThreshold() = runTest {
        assertEquals(LEGACY, status(snapshot = "10000" to "100"))
        assertEquals(LEGACY, status(snapshot = "10000" to "0"))
        assertEquals(LEGACY, status(snapshot = "0" to "100"))
        assertEquals(NONE, status(snapshot = coins("10000", ONE_UNIT) to coins("100", ONE_UNIT)))
    }

    @Test
    fun evaluate_legacyAndPriceCollapse_staysLegacy() = runTest {
        assertEquals(LEGACY, status(snapshot = "0" to "100", now = "0.001" to "0.001"))
    }

    @Test
    fun evaluate_legacyWithSale_asksNoPrice() = runTest {
        val scenario = Scenario(snapshot = "10000" to "100", blocks = listOf(B(p = "-1000")))
        assertEquals(LEGACY, scenario.state().status)
        assertEquals(emptyList(), scenario.prices.asked)
    }

    @Test
    fun evaluate_transferInsideSnapshotBlock_countsForSnapshot() = runTest {
        assertEquals(LEGACY, status(blocks = listOf(B(c = "100", block = CUTOFF))))
    }

    @Test
    fun evaluate_chainUnitsHaveEightDecimals_legacy() = runTest {
        val transfer = TokenTransfer(
            CUTOFF,
            timeOf(CUTOFF),
            PremiumCoin.COSA,
            OTHER,
            ADDRESS,
            BigInteger("10000000000"),
        )
        val result = PremiumRule.evaluate(
            checkpoint = null,
            deltas = PremiumRule.blockDeltas(ADDRESS, listOf(transfer)),
            snapshot = moment(CUTOFF),
            finalized = moment(CUTOFF + 80),
            finalizedBalances = Holdings(BigInteger.ZERO, BigInteger("10000000000")),
            prices = FakePrices(),
        )
        assertEquals(LEGACY, result.evaluatedState().status)
    }

    @Test
    fun evaluate_saleKeepingOneCoinAtThreshold_staysLegacy() = runTest {
        assertEquals(LEGACY, status(snapshot = "20000" to "0", blocks = listOf(B(p = "-5000"))))
        assertEquals(LEGACY, status(snapshot = "10000" to "100", blocks = listOf(B(p = "-1000"))))
        assertEquals(LEGACY, status(snapshot = "10000" to "100", blocks = listOf(B(c = "-1"))))
        assertEquals(LEGACY, status(snapshot = "0" to "150", blocks = listOf(B(c = "-50"))))
    }

    @Test
    fun evaluate_bothBelowThresholds_losesLegacy() = runTest {
        assertEquals(NONE, status(snapshot = "10000" to "100", blocks = listOf(B(p = "-1"), B(c = "-1"))))
        assertEquals(NONE, status(snapshot = "10000" to "100", blocks = listOf(B(p = "-1", c = "-1"))))
        assertEquals(NONE, status(snapshot = "10000" to "0", blocks = listOf(B(p = "-$ONE_UNIT"))))
        assertEquals(NONE, status(snapshot = "10000" to "100", blocks = listOf(B(p = "-10000", c = "-100"))))
    }

    @Test
    fun evaluate_lostLegacy_recordsLegacyLost() = runTest {
        val state = Scenario(snapshot = "9000" to "100", blocks = listOf(B(c = "-1"))).state()
        assertEquals(NONE, state.status)
        assertTrue(state.legacyLost)
        assertFalse(state.legacyCosaOk)
    }

    @Test
    fun evaluate_legacyCoinsMeetingNow_reportsEachCoin() = runTest {
        val state = Scenario(snapshot = "10000" to "100", blocks = listOf(B(p = "-1"))).state()
        assertEquals(LEGACY, state.status)
        assertFalse(state.legacyPirateOk)
        assertTrue(state.legacyCosaOk)
        assertFalse(state.legacyLost)
    }

    @Test
    fun evaluate_coinRebuiltWhileOtherHolds_staysLegacy() = runTest {
        val blocks = listOf(B(p = "-5000"), B(p = "+5000"), B(c = "-50"))
        assertEquals(LEGACY, status(snapshot = "10000" to "100", blocks = blocks))
    }

    @Test
    fun evaluate_sameBlockSwapOrSellAndBuyBack_staysLegacy() = runTest {
        assertEquals(LEGACY, status(snapshot = "0" to "100", blocks = listOf(B(c = "-100", p = "+10000"))))
        assertEquals(LEGACY, status(snapshot = "0" to "100", blocks = listOf(B(c = "-100 +100"))))
    }

    @Test
    fun evaluate_rebuyAfterLoss_doesNotRestoreLegacy() = runTest {
        assertEquals(NONE, status(snapshot = "9000" to "100", blocks = listOf(B(c = "-1"), B(c = "+1"))))
        val cheapRebuy = B(c = "+50000", price = "0.02" to "0.0001")
        assertEquals(NONE, status(snapshot = "0" to "100", blocks = listOf(B(c = "-1"), cheapRebuy)))
    }

    @Test
    fun evaluate_legacyLostWith100UsdInBoth_becomesActiveWithoutActivationDay() = runTest {
        val state = Scenario(snapshot = "10000" to "99", blocks = listOf(B(p = "-5000", price = "0.03" to "2"))).state()
        assertEquals(ACTIVE, state.status)
        assertEquals(null, state.activatedDay)
        assertTrue(state.legacyLost)
    }

    @Test
    fun evaluate_legacyLostThenRebuyTo100Usd_becomesActive() = runTest {
        assertEquals(ACTIVE, status(snapshot = "9000" to "100", blocks = listOf(B(c = "-1"), B(c = "+200"))))
        val thenSold = listOf(B(c = "-1"), B(c = "+200"), B(c = "-200"))
        assertEquals(NONE, status(snapshot = "9000" to "100", blocks = thenSold))
    }

    @Test
    fun evaluate_notHeldAtSnapshot_isNotLegacy() = runTest {
        assertEquals(NONE, status())
        assertEquals(NONE, status(blocks = listOf(B(c = "100", block = CUTOFF - 50), B(c = "-1", block = CUTOFF - 10))))
        assertEquals(NONE, status(blocks = listOf(B(c = "100"))))
        assertEquals(NONE, status(snapshot = "9000" to "0", blocks = listOf(B(p = "1000"))))
    }

    @Test
    fun evaluate_boughtToOldThresholdAfterSnapshotWith100UsdInBoth_isActiveNotLegacy() = runTest {
        val blocks = listOf(B(p = "1000", price = "0.02" to "2"))
        assertEquals(ACTIVE, status(snapshot = "9000" to "99", blocks = blocks, now = "0.02" to "2"))
    }

    @Test
    fun evaluate_legacyMovedBetweenCoinsAcrossBlocks_staysLegacy() = runTest {
        val blocks = listOf(B(p = "+10000"), B(c = "-100"), B(c = "+100"), B(p = "-10000"))
        assertEquals(LEGACY, status(snapshot = "0" to "100", blocks = blocks))
    }

    @Test
    fun evaluate_legacyAddedALotAndSoldIt_dependsOnRemainder() = runTest {
        assertEquals(LEGACY, status(snapshot = "0" to "100", blocks = listOf(B(c = "+1000000"), B(c = "-1000000"))))
        assertEquals(NONE, status(snapshot = "0" to "100", blocks = listOf(B(c = "+1000000"), B(c = "-1000001"))))
    }

    @Test
    fun evaluate_legacyLostAmongBuysAndSells_thenNewTermsApply() = runTest {
        val blocks = listOf(B(p = "+10000"), B(c = "-100"), B(p = "-1"), B(c = "+200"))
        val state = Scenario(snapshot = "0" to "100", blocks = blocks).state()
        assertEquals(ACTIVE, state.status)
        assertEquals(dayOf(CUTOFF + 4), state.activatedDay)
        assertTrue(state.legacyLost)
    }

    @Test
    fun evaluate_legacyThenActiveThenNoneThenActive_endsActiveFromLastPurchase() = runTest {
        val blocks = listOf(
            B(p = "-5000", price = "0.03" to "2"),
            B(c = "-50", price = "0.03" to "1"),
            B(c = "+100", price = "0.03" to "1"),
        )
        val state = Scenario(snapshot = "10000" to "99", blocks = blocks, now = "0.03" to "1").state()
        assertEquals(ACTIVE, state.status)
        assertEquals(dayOf(CUTOFF + 3), state.activatedDay)
    }

    @Test
    fun evaluate_cutoffPositionWithPirateBelow100UsdAtSale_matchesOracleTable() = runTest {
        val blocks = listOf(
            B(p = "6000", c = "100", price = DOLLAR, block = 500),
            B(c = "-1", price = "0.01" to "2", block = 600),
            B(c = "+1", price = "0.01" to "2", block = 800),
        )
        val expected = mapOf(
            499L to NONE,
            500L to NONE,
            599L to NONE,
            600L to NONE,
            700L to NONE,
            799L to NONE,
            800L to LEGACY,
            2000L to LEGACY,
        )
        expected.forEach { (cutoff, final) ->
            assertEquals(final, status(blocks = blocks, now = "0.01" to "2", cutoff = cutoff), "cutoff $cutoff")
        }
    }

    @Test
    fun evaluate_cutoffPositionWith100UsdInBothAtSale_matchesOracleTable() = runTest {
        val blocks = listOf(
            B(p = "6000", c = "100", price = DOLLAR, block = 500),
            B(c = "-1", price = "0.02" to "2", block = 600),
            B(c = "+1", price = "0.02" to "2", block = 800),
        )
        val expected = mapOf(499L to ACTIVE, 500L to ACTIVE, 600L to ACTIVE, 800L to LEGACY)
        expected.forEach { (cutoff, final) ->
            assertEquals(final, status(blocks = blocks, now = "0.02" to "2", cutoff = cutoff), "cutoff $cutoff")
        }
    }

    @Test
    fun evaluate_cutoffWhileCoinsWereGone_isNotLegacy() = runTest {
        val blocks = listOf(B(c = "100", block = 500), B(c = "-100", block = 900), B(c = "100", block = 950))
        val expected = mapOf(400L to NONE, 700L to NONE, 925L to NONE, 1000L to LEGACY)
        expected.forEach { (cutoff, final) ->
            assertEquals(final, status(blocks = blocks, cutoff = cutoff), "cutoff $cutoff")
        }
    }

    @Test
    fun promoStatus_oldThresholdsOnCurrentBalances_neverNewTerms() {
        assertEquals(LEGACY, PremiumRule.promoStatus(holdings("10000", "0")))
        assertEquals(LEGACY, PremiumRule.promoStatus(holdings("0", "100")))
        assertEquals(NONE, PremiumRule.promoStatus(holdings(coins("10000", ONE_UNIT), coins("100", ONE_UNIT))))
        assertEquals(NONE, PremiumRule.promoStatus(holdings("9999", "99")))
        assertEquals(NONE, PremiumRule.promoStatus(Holdings.ZERO))
    }
}
