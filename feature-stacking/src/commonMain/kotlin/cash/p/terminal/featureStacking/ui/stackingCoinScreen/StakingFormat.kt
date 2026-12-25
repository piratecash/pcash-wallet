package cash.p.terminal.featureStacking.ui.stackingCoinScreen

import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.entities.Currency
import java.math.BigDecimal
import java.math.RoundingMode

private const val MAX_FRACTION_DIGITS = 8
private val TWO_DIGITS_FROM = BigDecimal("1.1")

/** Cents from 1.1 up, significant digits below: staking income is often a fraction of a cent. */
internal fun IAppNumberFormatter.stakingFiat(value: BigDecimal, symbol: String): String =
    if (value >= TWO_DIGITS_FROM) {
        format(value.setScale(2, RoundingMode.HALF_UP), 0, 2, prefix = symbol)
    } else {
        formatFiatShort(value, symbol, MAX_FRACTION_DIGITS)
    }

/** Display strings of one coin; the only place that decides what a hidden balance looks like. */
internal data class StakingFormat(
    val numberFormatter: IAppNumberFormatter,
    val hidden: Boolean,
    val ticker: String,
    private val decimals: Int,
    val currency: Currency,
    private val price: BigDecimal?,
) {
    fun number(value: BigDecimal): String = numberFormatter.format(value, 0, minOf(decimals, MAX_FRACTION_DIGITS))

    fun coins(value: BigDecimal): String = if (hidden) HIDDEN_VALUE else "${number(value)} $ticker"

    /** Null without a price: an unknown value is not shown as zero. */
    fun fiat(value: BigDecimal): String? = when {
        price == null -> null
        hidden -> HIDDEN_VALUE
        else -> numberFormatter.stakingFiat(value * price, currency.symbol)
    }

    fun amount(value: BigDecimal) = StakingAmountUi(coins(value), fiat(value))
}
