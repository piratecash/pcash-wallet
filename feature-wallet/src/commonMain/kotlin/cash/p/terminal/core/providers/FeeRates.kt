package cash.p.terminal.core.providers

import cash.p.terminal.resources.Res
import cash.p.terminal.resources.fee_rate_sat_vb
import io.horizontalsystems.bitcoincore.models.FeeRate
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.Translator
import java.math.BigDecimal
import java.math.RoundingMode

/** [speeds] exist only where the user chooses between them. */
data class FeeRates(
    val recommended: FeeRate,
    val minimum: FeeRate = FeeRate.ZERO,
    val speeds: FeeSpeedRates? = null,
)

/** In the order the user sees them. */
enum class FeeSpeed {
    Slow, Standard, Fast
}

data class FeeSpeedRates(
    val fast: FeeRate,
    val standard: FeeRate,
    val slow: FeeRate,
) {
    operator fun get(speed: FeeSpeed): FeeRate = when (speed) {
        FeeSpeed.Fast -> fast
        FeeSpeed.Standard -> standard
        FeeSpeed.Slow -> slow
    }
}

/** Fee rates are shown and typed in sat/vB with this many decimals, the precision of [FeeRate]. */
const val FEE_RATE_DECIMALS = 3

private val MAX_SAT_PER_VBYTE = Int.MAX_VALUE.toBigDecimal()

fun FeeRate.toSatPerVByte(): BigDecimal =
    BigDecimal.valueOf(satPerKvByte, FEE_RATE_DECIMALS).stripTrailingZeros()

/** The input may be typed by hand, so it is kept within the range fees can be computed for. */
fun BigDecimal.toFeeRate(): FeeRate = FeeRate(
    coerceIn(BigDecimal.ZERO, MAX_SAT_PER_VBYTE)
        .movePointRight(FEE_RATE_DECIMALS)
        .setScale(0, RoundingMode.CEILING)
        .toLong()
)

fun IAppNumberFormatter.formatFeeRate(feeRate: FeeRate, decimals: Int = FEE_RATE_DECIMALS): String =
    format(feeRate.toSatPerVByte(), 0, decimals)

/** A rounded-up fee is slightly above the chosen rate, so a finer number would only confuse. */
fun IAppNumberFormatter.formatPaidFeeRate(feeRate: FeeRate): String =
    Translator.getString(Res.string.fee_rate_sat_vb, formatFeeRate(feeRate, decimals = 2))
