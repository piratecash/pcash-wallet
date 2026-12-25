package cash.p.terminal.featureStacking.ui.stackingCoinScreen

import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.entities.Currency
import io.horizontalsystems.core.entities.Value
import java.math.BigDecimal

private const val FRACTION_DIGITS = 5
private const val SMALL_VALUE_FRACTION_DIGITS = 8
private val SMALL_VALUE = BigDecimal("0.001")

/** Text for the chart. The selected point changes on every touch, so labels are made on demand, not stored. */
internal class StakingChartLabels(
    private val hidden: Boolean,
    val ticker: String,
    val currency: Currency,
    private val numberFormatter: IAppNumberFormatter,
    private val dates: StakingDateFormatter,
) {
    fun coins(value: BigDecimal): String =
        if (hidden) HIDDEN_VALUE else "${number(value)} $ticker"

    /** Null means no estimate: the screen words it, the label does not guess. */
    fun fiat(value: BigDecimal?): String? =
        value?.let { if (hidden) HIDDEN_VALUE else numberFormatter.stakingFiat(it, currency.symbol) }

    fun axisCoins(value: BigDecimal): String? =
        if (hidden) null else number(value)

    fun axisFiat(value: BigDecimal): String? =
        if (hidden) null else numberFormatter.stakingFiat(value, currency.symbol)

    private fun number(value: BigDecimal): String =
        numberFormatter.format(value, 0, if (value < SMALL_VALUE) SMALL_VALUE_FRACTION_DIGITS else FRACTION_DIGITS)

    fun dateTime(window: StakingChartWindow, point: StakingChartPoint): String =
        dates.chartDateTime(window, point.timestampSec * 1000)

    fun tick(window: StakingChartWindow, point: StakingChartPoint): String =
        dates.chartTick(window, point.timestampSec * 1000)

    /** Signed change since the first point of the window, e.g. "+14,94%". */
    fun change(percent: BigDecimal): String = numberFormatter.formatValueAsDiff(Value.Percent(percent))
}
