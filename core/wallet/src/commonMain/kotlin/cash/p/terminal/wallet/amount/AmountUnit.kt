package cash.p.terminal.wallet.amount

import io.horizontalsystems.core.AmountInputResult
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.parseAmountInput
import java.math.BigDecimal

private const val SATS_SHIFT = 8

/** How amounts of one coin are written. The coin value is always the source; the unit only changes text. */
data class AmountUnit(val code: String, val coinDecimals: Int, private val shift: Int = 0) {

    val decimals: Int
        get() = coinDecimals - shift

    val isSats: Boolean
        get() = shift > 0

    fun fromCoin(value: BigDecimal): BigDecimal = if (isSats) value.movePointRight(shift) else value

    fun toCoin(value: BigDecimal): BigDecimal {
        if (!isSats) return value
        val coins = value.movePointLeft(shift).stripTrailingZeros()
        return coins.setScale(coins.scale().coerceAtLeast(0))
    }

    /** The result is in coins. Sats are whole, so `1,000` is refused instead of being read as 1. */
    fun parse(text: String): AmountInputResult {
        if (isSats && text.any { it == '.' || it == ',' }) return AmountInputResult.Invalid
        return when (val result = parseAmountInput(text, decimals)) {
            is AmountInputResult.Valid -> AmountInputResult.Valid(toCoin(result.value))
            AmountInputResult.Empty, AmountInputResult.Invalid -> result
        }
    }
}

/** Chosen by blockchain: BTC on THORChain or Zano has the same coin uid and code, but no sats. */
fun amountUnit(
    blockchainType: BlockchainType?,
    code: String,
    coinDecimals: Int,
    bitcoinUnit: BitcoinUnit,
): AmountUnit =
    if (blockchainType == BlockchainType.Bitcoin && bitcoinUnit == BitcoinUnit.Sats) {
        AmountUnit(bitcoinUnit.code, SATS_SHIFT, SATS_SHIFT)
    } else {
        AmountUnit(code, coinDecimals)
    }
