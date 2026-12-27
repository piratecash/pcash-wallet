package cash.p.terminal.modules.amount

import cash.p.terminal.wallet.amount.AmountUnit
import cash.p.terminal.wallet.amount.BitcoinUnit
import cash.p.terminal.wallet.amount.amountUnit
import io.horizontalsystems.core.entities.BlockchainType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class HSAmountInputTest {
    private val btc = amountUnit(BlockchainType.Bitcoin, "BTC", 8, BitcoinUnit.Btc)
    private val sats = amountUnit(BlockchainType.Bitcoin, "BTC", 8, BitcoinUnit.Sats)

    @Test fun setExternalCoinAmount_currencyInput_switchesToCoinAndPreservesAmount() {
        val viewModel = viewModel(AmountInputType.CURRENCY)
        var switches = 0

        viewModel.setExternalCoinAmount(BigDecimal("0.26537240"), AmountInputType.CURRENCY) { switches++ }

        assertEquals(1, switches)
        assertEquals(BigDecimal("0.26537240"), viewModel.coinAmount)
        assertEquals("0.26537240", viewModel.getEnterAmount())
    }

    @Test fun isValid_currencyManyDecimalsWithDot_returnsTrue() = assertTrue(viewModel(AmountInputType.CURRENCY).isValid("0.00000001"))

    @Test fun isValid_currencyManyDecimalsWithComma_returnsTrue() = assertTrue(viewModel(AmountInputType.CURRENCY).isValid("0,00000001"))

    @Test fun isValid_coinDecimalsOverLimitWithDot_returnsFalse() = assertFalse(viewModel(AmountInputType.COIN).isValid("0.123456789"))

    @Test fun isValid_coinDecimalsOverLimitWithComma_returnsFalse() = assertFalse(viewModel(AmountInputType.COIN).isValid("0,123456789"))

    @Test fun isValid_coinDecimalsAtLimitWithComma_returnsTrue() = assertTrue(viewModel(AmountInputType.COIN).isValid("0,12345678"))

    @Test fun isValid_notPlainNumber_refusedInEveryUnitAndInFiat() {
        val viewModels = listOf(btc, sats).flatMap { unit -> AmountInputType.entries.map { viewModel(it, unit) } }

        listOf("+1", "1e3", "abc").forEach { text ->
            viewModels.forEach { assertFalse(text, it.isValid(text)) }
        }
    }

    @Test fun isValid_satsWithSeparator_returnsFalse() {
        val viewModel = viewModel(AmountInputType.COIN, sats)

        listOf("0.005", "1,000", "1.0").forEach { assertFalse(it, viewModel.isValid(it)) }
    }

    @Test fun isValid_fiatWhileUnitIsSats_acceptsSeparator() {
        assertTrue(viewModel(AmountInputType.CURRENCY, sats).isValid("12.50"))
    }

    @Test fun onEnterAmount_sats_coinAmountInBtc() {
        val viewModel = viewModel(AmountInputType.COIN, sats)

        viewModel.onEnterAmount("1240000")

        assertEquals(BigDecimal("0.0124"), viewModel.coinAmount)
    }

    @Test fun onClickMax_sats_showsWholeBalanceAndKeepsBtcAmount() {
        val viewModel = viewModel(AmountInputType.COIN, sats)
        viewModel.setAvailableBalance(BigDecimal("0.01240000"))

        viewModel.onClickMax()

        assertEquals("1240000", viewModel.getEnterAmount())
        assertEquals(BigDecimal("0.01240000"), viewModel.coinAmount)
    }

    @Test fun setCoinAmountExternal_moreDecimalsThanCoin_cutDownInBothUnits() {
        listOf(btc to "0.00001", sats to "1000").forEach { (unit, text) ->
            val viewModel = viewModel(AmountInputType.COIN, unit)

            viewModel.setCoinAmountExternal(BigDecimal("0.000010009"))

            assertEquals(text, viewModel.getEnterAmount())
            assertEquals(BigDecimal("0.00001"), viewModel.coinAmount)
        }
    }

    private fun viewModel(inputType: AmountInputType, unit: AmountUnit = AmountUnit("DASH", 8)) =
        AmountInputViewModel2(unit, 2, inputType)
}
