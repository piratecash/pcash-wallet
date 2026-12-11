package cash.p.terminal.premium.domain.rule

import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

// Legacy and new-terms holders, a dust address with one base unit of each coin and an emptied one.
class PremiumRuleRealDataTest {

    private val fixture = RealDataFixture.load("premium/real_data_fixture.txt")

    @Test
    fun evaluate_realAddressesFullReplay_matchesOracle() = runTest {
        for (address in fixture.addresses) {
            for (point in fixture.points.keys) {
                val state = replay(address, point).evaluatedState()
                assertEquals(expected(address, point), state.outcome(), "${address.label} at $point")
            }
        }
    }

    @Test
    fun evaluate_realAddressesFromCheckpoint_matchesOracleFullReplay() = runTest {
        for (address in fixture.addresses) {
            val checkpoint = replay(address, CHECKPOINT).evaluatedState()
            val state = replay(address, FINALIZED, checkpoint).evaluatedState()
            assertEquals(expected(address, FINALIZED), state.outcome(), address.label)
        }
    }

    @Test
    fun scanDays_realAddressesAfterTheirLastTransfer_matchesOracleFullReplay() = runTest {
        for (address in fixture.addresses) {
            val last = address.transfers.maxBy { it.block }
            val atLastTransfer = PremiumRule.evaluate(
                checkpoint = null,
                deltas = deltas(address),
                snapshot = fixture.snapshot,
                finalized = ChainMoment(last.block, last.timestamp),
                finalizedBalances = deltas(address).fold(Holdings.ZERO) { sum, block -> sum + block.delta },
                prices = fixture.prices,
            ).evaluatedState()
            val finalized = fixture.points.getValue(FINALIZED)
            val state = PremiumRule.scanDays(atLastTransfer, finalized, fixture.prices).evaluatedState()
            assertEquals(expected(address, FINALIZED), state.outcome(), address.label)
        }
    }

    @Test
    fun worthMinimum_realDayPrices_accepts9950UsdAndRejectsOneUnitBelow99Usd() {
        for ((coinAndDay, price) in fixture.prices.table) {
            assertTrue(PremiumRule.worthMinimum(unitsWorth("99.50", price), price), "$coinAndDay")
            assertFalse(PremiumRule.worthMinimum(unitsWorth("99", price) - BigInteger.ONE, price), "$coinAndDay")
        }
    }

    private fun unitsWorth(usd: String, price: BigDecimal): BigInteger =
        BigDecimal(usd).movePointRight(8).divide(price, 0, RoundingMode.CEILING).toBigInteger()

    private suspend fun replay(
        address: RealAddress,
        point: String,
        checkpoint: PremiumAddressState? = null,
    ): PremiumRuleResult {
        val from = checkpoint?.historyBlock ?: Long.MIN_VALUE
        return PremiumRule.evaluate(
            checkpoint = checkpoint,
            deltas = deltas(address).filter { it.block > from },
            snapshot = fixture.snapshot,
            finalized = fixture.points.getValue(point),
            finalizedBalances = fixture.balances.getValue(address.label to point),
            prices = fixture.prices,
        )
    }

    private fun deltas(address: RealAddress) = PremiumRule.blockDeltas(address.address, address.transfers)

    private fun expected(address: RealAddress, point: String) = fixture.expected.getValue(address.label to point)

    private fun PremiumAddressState.outcome() = Outcome(
        status = when (status) {
            PremiumRuleStatus.LEGACY -> "active_legacy"
            PremiumRuleStatus.ACTIVE -> "active"
            PremiumRuleStatus.NONE -> "none"
        },
        pirate = holdings.pirate,
        cosa = holdings.cosa,
        activatedDay = activatedDay,
        legacyLost = legacyLost,
        legacyPirateOk = legacyPirateOk,
        legacyCosaOk = legacyCosaOk,
    )
}
