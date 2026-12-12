package cash.p.terminal.premium.domain.rule

import cash.p.terminal.premium.domain.rule.PremiumRuleStatus.ACTIVE
import cash.p.terminal.premium.domain.rule.PremiumRuleStatus.NONE
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals

class PremiumRuleContinuationTest {

    private val low: Prices = "0.02" to "0.1"
    private val high: Prices = DOLLAR

    private val scenarios = listOf(
        Scenario(
            snapshot = "10000" to "99",
            blocks = listOf(
                B(p = "-5000", price = "0.03" to "2"),
                B(c = "-50", price = "0.03" to "1"),
                B(c = "+100", price = "0.03" to "1"),
            ),
            now = "0.03" to "1",
        ),
        Scenario(snapshot = "0" to "100", blocks = listOf(B(p = "+10000"), B(c = "-100"), B(p = "-1"), B(c = "+200"))),
        Scenario(
            blocks = listOf(B(p = "5000", c = "300", price = DOLLAR), B(c = "-1", price = "0.02" to "0.2")),
            now = DOLLAR,
        ),
        Scenario(
            blocks = listOf(
                B(p = "5000", c = "100", price = "0.02" to "0.5"),
                B(c = "-1", price = DOLLAR, block = CUTOFF + 10),
            ),
            now = "0.02" to "0.5",
            dayPrices = mapOf(CUTOFF + 5 to high, CUTOFF + 6 to ("0.02" to "0.5")),
        ),
        Scenario(
            blocks = listOf(
                BOUGHT,
                B(c = "-50 +50", price = "0.02" to "0.2"),
                B(c = "-51", price = "0.02" to "2"),
                B(c = "+1", price = "0.02" to "2"),
            ),
            now = "0.02" to "2",
        ),
        Scenario(
            snapshot = "9999" to "99",
            dayPrices = mapOf(CUTOFF + 7 to ("0.02" to "2"), CUTOFF + 8 to USUAL),
            headGap = 30,
        ),
    )

    @Test
    fun evaluate_checkpointPlusSuffix_equalsFullReplayAtEveryBlock() = runTest {
        scenarios.forEach { scenario ->
            for (split in scenario.cutoff..scenario.finalizedBlock) {
                val checkpoint = scenario.check(finalized = split).evaluatedState()
                val continued = scenario.check(checkpoint, scenario.finalizedBlock).evaluatedState()
                assertEquals(scenario.state(), continued, "split at $split")
            }
        }
    }

    @Test
    fun evaluate_checkEveryBlockScanningWhileBalancesStay_followsFullReplay() = runTest {
        scenarios.forEach { scenario ->
            var state = scenario.check(finalized = scenario.cutoff).evaluatedState()
            for (block in scenario.cutoff + 1..scenario.finalizedBlock) {
                val full = scenario.check(finalized = block).evaluatedState()
                state = if (scenario.balancesAt(block) == state.holdings) {
                    scenario.scan(state, block).evaluatedState()
                } else {
                    scenario.check(state, block).evaluatedState().also { assertEquals(full, it, "history at $block") }
                }
                assertEquals(full.summary(), state.summary(), "block $block")
            }
        }
    }

    @Test
    fun evaluate_depositAfterAPriceOnlyCheck_stillAppliesTheEarlierUnseenSale() = runTest {
        val scenario = Scenario(
            blocks = listOf(
                B(p = "5000", c = "300", price = low, block = CUTOFF + 1),
                B(c = "-250", price = high, block = CUTOFF + 30),
                B(c = "+250", price = low, block = CUTOFF + 31),
                B(p = "+1", price = low, block = CUTOFF + 45),
            ),
            now = low,
            dayPrices = mapOf(CUTOFF + 20 to high, CUTOFF + 21 to low),
        )
        val verified = scenario.check(finalized = CUTOFF + 10).evaluatedState()
        assertEquals(NONE, verified.status)

        // The sale and the buy-back left the balances as they were: only the days are scanned.
        assertEquals(verified.holdings, scenario.balancesAt(CUTOFF + 40))
        val scanned = scenario.scan(verified, CUTOFF + 40).evaluatedState()
        assertEquals(ACTIVE to dayOf(CUTOFF + 20), scanned.status to scanned.activatedDay)
        assertEquals(verified.historyBlock, scanned.historyBlock)

        val afterDeposit = scenario.check(scanned, CUTOFF + 60).evaluatedState()
        assertEquals(NONE to null, afterDeposit.status to afterDeposit.activatedDay)
        assertEquals(scenario.check(finalized = CUTOFF + 60).evaluatedState(), afterDeposit)
    }

    @Test
    fun evaluate_finalizedBelowCheckpoint_isUnknown() = runTest {
        val scenario = scenarios.first()
        val checkpoint = scenario.check(finalized = CUTOFF + 50).evaluatedState()
        assertEquals(PremiumRuleResult.HistoryMismatch, scenario.check(checkpoint, CUTOFF + 49))
    }

    @Test
    fun scanDays_missingPriceOnAScannedDay_isUnknown() = runTest {
        val scenario = Scenario(
            blocks = listOf(B(p = "5000", c = "100", price = "0.02" to "0.5")),
            dayPrices = mapOf(CUTOFF + 30 to MISSING),
        )
        val checkpoint = scenario.check(finalized = CUTOFF + 10).evaluatedState()
        assertEquals(
            PremiumRuleResult.PriceMissing(PremiumCoin.PIRATE, dayOf(CUTOFF + 30)),
            scenario.scan(checkpoint, CUTOFF + 40),
        )
    }

    private fun PremiumAddressState.summary() = listOf(status, holdings, activatedDay, legacyLost)
}
