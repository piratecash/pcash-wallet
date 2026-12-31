package cash.p.terminal.modules.fee

import io.horizontalsystems.bitcoincore.models.FeeRate
import org.junit.Assert.assertEquals
import org.junit.Test

class BtcFeeRateStepTest {

    @Test
    fun stepUp_acrossOne_stopsAtOne() {
        assertEquals(listOf(937L, 1_000L, 2_000L, 3_000L), stepsFrom(837, FeeRate::stepUp))
    }

    @Test
    fun stepDown_acrossOneAndZero_stopsAtBoth() {
        assertEquals(listOf(1_250L, 1_000L, 900L, 800L), stepsFrom(2_250, FeeRate::stepDown))
        assertEquals(listOf(50L, 0L, 0L, 0L), stepsFrom(150, FeeRate::stepDown))
    }

    private fun stepsFrom(satPerKvByte: Long, step: FeeRate.() -> FeeRate) =
        generateSequence(FeeRate(satPerKvByte), step).drop(1).take(4).map { it.satPerKvByte }.toList()
}
