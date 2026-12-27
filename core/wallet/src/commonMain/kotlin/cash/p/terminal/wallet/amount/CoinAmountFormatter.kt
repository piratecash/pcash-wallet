package cash.p.terminal.wallet.amount

import cash.p.terminal.wallet.Token
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.entities.BlockchainType
import java.math.BigDecimal

/** Takes amounts in coins. With `showCode = false` only sats are still named, other coins print the bare number. */
class CoinAmountFormatter(
    private val numberFormatter: IAppNumberFormatter,
    private val unitProvider: BitcoinUnitProvider,
) : BitcoinUnitProvider by unitProvider {
    fun unit(token: Token): AmountUnit = unit(token.blockchainType, token.coin.code, token.decimals)

    fun unit(blockchainType: BlockchainType?, code: String, coinDecimals: Int): AmountUnit =
        amountUnit(blockchainType, code, coinDecimals, bitcoinUnitFlow.value)

    fun full(value: BigDecimal, unit: AmountUnit, showCode: Boolean = true): String =
        numberFormatter.formatCoinFull(unit.fromCoin(value), unit.shownCode(showCode), unit.decimals)

    fun short(value: BigDecimal, unit: AmountUnit, showCode: Boolean = true): String =
        numberFormatter.formatCoinShort(unit.fromCoin(value), unit.shownCode(showCode), unit.decimals)

    fun exact(value: BigDecimal, unit: AmountUnit, showCode: Boolean = true): String =
        numberFormatter.formatCoinNotRounded(unit.fromCoin(value), unit.shownCode(showCode), unit.decimals)

    private fun AmountUnit.shownCode(showCode: Boolean): String? = code.takeIf { showCode || isSats }
}
