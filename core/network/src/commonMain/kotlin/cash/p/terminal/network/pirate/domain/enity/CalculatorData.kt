package cash.p.terminal.network.pirate.domain.enity

import java.math.BigDecimal
import java.math.RoundingMode

data class CalculatorData(
    val items: List<CalculatorItemData>
)

data class CalculatorItemData(
    val periodType: PeriodType,
    val amount: BigDecimal,
    val price: Map<String, Double>,
)

private const val ROI_SCALE = 10

/** Annual yield as a percentage of the stake the calculator was queried with. */
fun CalculatorData.annualRoiPercent(stake: BigDecimal): BigDecimal? {
    if (stake.signum() <= 0) return null
    val yearly = items.find { it.periodType == PeriodType.YEAR } ?: return null
    return yearly.amount.divide(stake, ROI_SCALE, RoundingMode.HALF_UP) * BigDecimal(100)
}
