package cash.p.terminal.modules.emergencytransfer.ui

import cash.p.terminal.modules.emergencytransfer.testToken
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.entities.BalanceData
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.every
import io.mockk.mockk
import org.junit.Test
import java.math.BigDecimal
import kotlin.test.assertEquals
import kotlin.test.assertNull

class EmergencyTransferViewItemsTest {
    private val eth = testToken(BlockchainType.Ethereum, code = "ETH")
    private val btc = testToken(BlockchainType.Bitcoin, code = "BTC")
    private val adapterManager = mockk<IAdapterManager>()
    private val factory = EmergencyTransferItemFactory(mockk(), mockk(), adapterManager, mockk())

    @Test
    fun balance_stellarReserveOnly_showsReserve() {
        val wallet = mockk<Wallet>()
        every { adapterManager.getBalanceAdapterForWallet(wallet)?.balanceData } returns
            BalanceData(BigDecimal.ZERO, minimumBalance = BigDecimal("1.5"))

        assertEquals(BigDecimal("1.5"), factory.balance(wallet))
    }

    @Test
    fun feeSummary_paidFeeWithoutPrice_noTotal() {
        val summary = factory.feeSummary(
            listOf(FeeLine(eth, BigDecimal("0.001"), BigDecimal.ONE), FeeLine(btc, BigDecimal("0.0001"), null)),
        )

        assertNull(summary.totalFiat)
        assertEquals(2, summary.networks)
    }

    @Test
    fun feeSummary_oneNetworkPartlyPriced_noNetworkFiat() {
        val summary = factory.feeSummary(
            listOf(FeeLine(eth, BigDecimal("0.001"), BigDecimal.ONE), FeeLine(eth, BigDecimal("0.002"), null)),
        )

        assertNull(summary.lines.single().fiat)
    }

    @Test
    fun feeSummary_everyPaidFeePriced_totalOfAll() {
        val summary = factory.feeSummary(
            listOf(
                FeeLine(eth, BigDecimal("0.001"), BigDecimal.ONE),
                FeeLine(btc, BigDecimal("0.0001"), BigDecimal.TEN),
            ),
        )

        assertEquals(0, BigDecimal("11").compareTo(summary.totalFiat))
    }
}
