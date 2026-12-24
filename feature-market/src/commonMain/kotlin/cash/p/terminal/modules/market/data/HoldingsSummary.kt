package cash.p.terminal.modules.market.data

import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.entities.Currency
import java.math.BigDecimal
import java.math.RoundingMode

/** Change of the portfolio over a period at the current amounts. */
data class HoldingsChange(val value: BigDecimal, val percent: BigDecimal)

private const val RATIO_SCALE = 18
private val HUNDRED = BigDecimal(100)

/** Currency the balances are priced in, which may still be the former one. */
fun MarketHoldings.currency(manager: CurrencyManager): Currency =
    manager.currencies.firstOrNull { it.code == currencyCode } ?: manager.baseCurrency

/** Equals the total of the balance screen; `null` while that screen hides it. */
fun MarketHoldings.total(): BigDecimal? = if (isTotalHidden) null else items.countedTotal()

/** Total of a filtered part of the list; `null` when showing it would disclose a hidden row or the hidden total. */
fun MarketHoldings.subtotal(filtered: List<MarketHolding>): BigDecimal? =
    if (isTotalHidden || filtered.any { it.isHidden }) null else filtered.countedTotal()

/** Share of the coin in the total, 0..100; excluded wallets count neither in the coin nor in the total. */
fun MarketHoldings.sharePercent(holding: MarketHolding): BigDecimal? {
    if (holding.isHidden) return null
    val total = total()?.takeIf { it.signum() > 0 } ?: return null
    return holding.countedValue?.percentOf(total)
}

/**
 * [changePercents] maps a coin uid to its price change over the period. Coins without a usable change are left out of
 * both sides of the comparison; `null` when none is left or the total is hidden.
 */
fun MarketHoldings.change(changePercents: Map<String, BigDecimal>): HoldingsChange? {
    if (isTotalHidden) return null
    val values = items.mapNotNull { it.valueThenAndNow(changePercents[it.coinUid]) }
    val before = values.sumOf { it.first }
    if (before.signum() <= 0) return null
    val difference = values.sumOf { it.second } - before
    return HoldingsChange(value = difference, percent = difference.percentOf(before))
}

/** The most valuable first; coins without a rate go last. */
fun List<MarketHolding>.byValue(): List<MarketHolding> = sortedWith(
    compareByDescending<MarketHolding> { it.value != null && it.hasRate() }.thenByDescending { it.value }
)

fun MarketHolding.hasRate() = price?.signum()?.let { it > 0 } == true

private fun MarketHolding.valueThenAndNow(changePercent: BigDecimal?): Pair<BigDecimal, BigDecimal>? {
    val now = countedValue ?: return null
    val ratioPercent = changePercent?.add(HUNDRED)?.takeIf { it.signum() > 0 } ?: return null
    val then = now.multiply(HUNDRED).divide(ratioPercent, RATIO_SCALE, RoundingMode.HALF_UP)
    return then to now
}

private fun List<MarketHolding>.countedTotal(): BigDecimal = sumOf { it.countedValue ?: BigDecimal.ZERO }

private fun BigDecimal.percentOf(whole: BigDecimal): BigDecimal =
    multiply(HUNDRED).divide(whole, RATIO_SCALE, RoundingMode.HALF_UP)
