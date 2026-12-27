package cash.p.terminal.wallet

import cash.p.terminal.wallet.amount.BitcoinUnit
import cash.p.terminal.wallet.amount.BitcoinUnitProvider
import cash.p.terminal.wallet.amount.CoinAmountFormatter
import io.horizontalsystems.core.IAppNumberFormatter
import kotlinx.coroutines.flow.MutableStateFlow

class TestBitcoinUnitProvider(unit: BitcoinUnit = BitcoinUnit.Btc) : BitcoinUnitProvider {
    override val bitcoinUnitFlow = MutableStateFlow(unit)
}

fun testCoinAmountFormatter(numberFormatter: IAppNumberFormatter, unit: BitcoinUnit = BitcoinUnit.Btc) =
    CoinAmountFormatter(numberFormatter, TestBitcoinUnitProvider(unit))
