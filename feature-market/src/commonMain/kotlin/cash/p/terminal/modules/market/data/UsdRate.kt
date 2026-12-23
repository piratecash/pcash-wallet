package cash.p.terminal.modules.market.data

import java.math.BigDecimal
import java.math.RoundingMode

/** Multiplier from USD to the app currency: `price[code] / price[usd]` of Tether's price map. */
@ConsistentCopyVisibility
data class UsdRate private constructor(private val factor: BigDecimal) {

    fun fromUsd(value: BigDecimal): BigDecimal = value.multiply(factor)

    fun fromUsd(value: Double): Double = value * factor.toDouble()

    companion object {
        private const val USD = "usd"
        private const val RATE_SCALE = 34

        val One = UsdRate(BigDecimal.ONE)

        /** `null` when either price is missing or not positive: there is no honest rate. */
        fun from(tetherPrices: Map<String, BigDecimal>, currencyCode: String): UsdRate? {
            val code = currencyCode.lowercase()
            if (code == USD) return One
            val target = tetherPrices[code]?.takeIf { it.signum() > 0 } ?: return null
            val usd = tetherPrices[USD]?.takeIf { it.signum() > 0 } ?: return null
            return UsdRate(target.divide(usd, RATE_SCALE, RoundingMode.HALF_UP))
        }
    }
}
