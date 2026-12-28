package cash.p.terminal.modules.send.bitcoin

import cash.p.terminal.core.ISendBitcoinAdapter
import cash.p.terminal.core.adapters.BitcoinFeeInfo
import io.horizontalsystems.bitcoincore.models.FeeRate
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigDecimal

class SendBitcoinFeeServiceTest {
    private val adapter = mockk<ISendBitcoinAdapter>()
    private val service = SendBitcoinFeeService(adapter)

    @Test
    fun refresh_rateChangedDuringCalculation_showsFeeOfTheNewRate() {
        stubFee(slow) {}
        stubFee(fast) {}
        service.setAmount(BigDecimal.ONE)
        service.setFeeRate(slow)
        // The user picks another speed while a balance update recalculates the fee.
        stubFee(slow) { service.setFeeRate(fast) }

        service.refresh()

        assertEquals(feeAt(fast), service.bitcoinFeeInfoFlow.value?.fee)
    }

    private fun stubFee(feeRate: FeeRate, duringCalculation: () -> Unit) {
        every { adapter.bitcoinFeeInfo(any(), feeRate, any(), any(), any(), any(), any(), any()) } answers {
            duringCalculation()
            BitcoinFeeInfo(emptyList(), feeAt(feeRate), changeValue = null, changeAddress = null)
        }
    }

    private fun feeAt(feeRate: FeeRate) = feeRate.satPerKvByte.toBigDecimal()

    private companion object {
        val slow = FeeRate.perVByte(1)
        val fast = FeeRate.perVByte(10)
    }
}
