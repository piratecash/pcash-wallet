package cash.p.terminal.modules.market.converter

import java.math.BigDecimal
import java.math.RoundingMode

/** Price of one unit in a common base, kept as a fraction so no division happens before the result. */
data class UnitPrice(val numerator: BigDecimal, val denominator: BigDecimal) {
    val isUsable get() = numerator.signum() > 0 && denominator.signum() > 0
}

/** Prices by [ConverterUnit.key]; times are epoch milliseconds. */
data class ConverterQuote(
    val prices: Map<String, UnitPrice>,
    val updatedAt: Long,
    val serverTime: Long,
    /** Price of each unit in the currency of the app, where the server knows it. */
    val basePrices: Map<String, BigDecimal> = emptyMap(),
) {
    val isStale get() = serverTime - updatedAt > STALE_AFTER_MILLIS

    /** The same quote [millis] after it was received: kept on the screen, it keeps ageing. */
    fun agedBy(millis: Long) = copy(serverTime = serverTime + millis)

    fun hasPrice(unit: ConverterUnit) = priceOf(unit) != null

    /** Null when either unit has no usable price. */
    fun convert(amount: BigDecimal, from: ConverterUnit, to: ConverterUnit): BigDecimal? {
        val priceFrom = priceOf(from) ?: return null
        val priceTo = priceOf(to) ?: return null
        return amount.multiply(priceFrom.numerator).multiply(priceTo.denominator)
            .divide(priceFrom.denominator.multiply(priceTo.numerator), RESULT_SCALE, RoundingMode.HALF_UP)
    }

    private fun priceOf(unit: ConverterUnit) = prices[unit.key]?.takeIf { it.isUsable }

    private companion object {
        const val STALE_AFTER_MILLIS = 30 * 60 * 1000L
        const val RESULT_SCALE = 34
    }
}

/**
 * [coinPrices]: coin id → price by currency code; [tetherPrices]: price of Tether by currency code.
 * A coin priced directly in the other unit uses that price, otherwise both go through USD.
 */
fun buildConverterQuote(
    first: ConverterUnit,
    second: ConverterUnit,
    coinPrices: Map<String, Map<String, BigDecimal>>,
    tetherPrices: Map<String, BigDecimal>,
    updatedAt: Long,
    serverTime: Long,
): ConverterQuote {
    val prices = directPrices(first, second, coinPrices)
        ?: directPrices(second, first, coinPrices)
        ?: listOf(first, second).mapNotNull { unit ->
            usdPrice(unit, coinPrices, tetherPrices)?.let { unit.key to it }
        }.toMap()
    return ConverterQuote(prices, updatedAt, serverTime)
}

private fun directPrices(
    unit: ConverterUnit,
    other: ConverterUnit,
    coinPrices: Map<String, Map<String, BigDecimal>>,
): Map<String, UnitPrice>? {
    if (unit !is ConverterUnit.Coin) return null
    val code = other.priceCode ?: return null
    val price = coinPrices[unit.id]?.get(code)?.takeIf { it.signum() > 0 } ?: return null
    return mapOf(unit.key to UnitPrice(price, BigDecimal.ONE), other.key to UnitPrice(BigDecimal.ONE, BigDecimal.ONE))
}

private fun usdPrice(
    unit: ConverterUnit,
    coinPrices: Map<String, Map<String, BigDecimal>>,
    tetherPrices: Map<String, BigDecimal>,
): UnitPrice? {
    val price = when (unit) {
        is ConverterUnit.Coin -> UnitPrice(coinPrices[unit.id]?.get(USD) ?: return null, BigDecimal.ONE)
        is ConverterUnit.Fiat -> UnitPrice(
            tetherPrices[USD] ?: return null,
            tetherPrices[unit.priceCode] ?: return null,
        )
    }
    return price.takeIf { it.isUsable }
}

internal fun basePrice(
    unit: ConverterUnit,
    base: ConverterUnit,
    coinPrices: Map<String, Map<String, BigDecimal>>,
    tetherPrices: Map<String, BigDecimal>,
): BigDecimal? {
    val code = base.priceCode ?: return null
    return when (unit) {
        is ConverterUnit.Coin -> coinPrices[unit.id]?.get(code)
        is ConverterUnit.Fiat -> UnitPrice(
            tetherPrices[code] ?: return null,
            tetherPrices[unit.priceCode] ?: return null,
        ).takeIf { it.isUsable }?.let { it.numerator.divide(it.denominator, BASE_PRICE_SCALE, RoundingMode.HALF_UP) }
    }
}

private const val BASE_PRICE_SCALE = 18
private const val USD = "usd"
