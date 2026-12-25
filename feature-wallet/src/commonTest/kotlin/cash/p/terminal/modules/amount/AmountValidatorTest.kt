package cash.p.terminal.modules.amount

import cash.p.terminal.core.HSCaution
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.wallet.amount.AmountUnit
import cash.p.terminal.wallet.amount.BitcoinUnit
import cash.p.terminal.wallet.testCoinAmountFormatter
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigDecimal

class AmountValidatorTest {

    private val sats = unit(BitcoinUnit.Sats)
    private val btc = unit(BitcoinUnit.Btc)

    @Test
    fun validate_overBalance_balanceIsInTheUnit() {
        assertEquals(listOf("sats", "150000"), arguments(sats, amount = "0.002"))
        assertEquals(listOf("BTC", "0.0015"), arguments(btc, amount = "0.002"))
    }

    @Test
    fun validate_belowMinimum_minimumNamesSats() {
        assertEquals(listOf("546 sats"), arguments(sats, amount = "0.000001"))
        assertEquals(listOf(MINIMUM), arguments(btc, amount = "0.000001"))
    }

    private fun arguments(unit: AmountUnit, amount: String): List<Any> {
        val caution: HSCaution? = AmountValidator().validate(
            coinAmount = BigDecimal(amount),
            coinCode = unit.code,
            availableBalance = BigDecimal("0.0015"),
            minimumSendAmount = MINIMUM,
            maximumSendAmount = null,
            unit = unit,
        )
        return ((caution?.description ?: caution?.s) as TranslatableString.ResString).formatArgs.toList()
    }

    private fun unit(unit: BitcoinUnit) =
        testCoinAmountFormatter(mockk(), unit).unit(BlockchainType.Bitcoin, "BTC", 8)

    private companion object {
        val MINIMUM = BigDecimal("0.00000546")
    }
}
