package cash.p.terminal.modules.premium

import cash.p.terminal.premium.domain.rule.PremiumCoin
import cash.p.terminal.premium.domain.rule.PremiumRule
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.helpers.DateHelper
import org.koin.compose.koinInject
import java.math.BigDecimal
import java.util.Date
import kotlin.time.Clock
import kotlin.time.Instant

private const val COIN_DECIMALS = 8
private const val USD = "$"
internal const val NO_VALUE = "—"
private const val MILLIS_PER_SECOND = 1_000L

class PremiumFormatter(private val numberFormatter: IAppNumberFormatter) {

    fun number(value: BigDecimal): String = numberFormatter.formatCoinFull(value, null, COIN_DECIMALS)

    fun coin(coin: PremiumCoin, value: BigDecimal): String =
        numberFormatter.formatCoinFull(value, coin.name, COIN_DECIMALS)

    fun coin(amount: CoinAmount): String = coin(amount.coin, amount.amount)

    fun coins(amounts: List<CoinAmount>, separator: String): String =
        amounts.joinToString(separator) { coin(it) }

    fun usd(value: BigDecimal?): String =
        value?.let { numberFormatter.formatFiatFull(it, USD) } ?: NO_VALUE

    fun approxUsd(value: BigDecimal?): String = value?.let { "≈ ${usd(it)}" } ?: NO_VALUE

    fun numberWithUsd(value: BigDecimal, usd: BigDecimal?): String =
        if (usd == null) number(value) else "${number(value)} ${approxUsd(usd)}"

    fun coinWithUsd(amount: CoinAmount): String =
        if (amount.usd == null) coin(amount) else "${coin(amount)} ${approxUsd(amount.usd)}"

    fun day(instant: Instant): String = format(instant, "d MMMM")

    fun dayWithYear(instant: Instant): String = format(instant, "d MMMM yyyy")

    /** The moment of the rate in the user's time: the daily 00:00 UTC point reads as e.g. "Dec 10, 03:00". */
    fun rateMoment(instant: Instant): String = DateHelper.getDayAndTime(Date(instant.toEpochMilliseconds()))

    /** Local time at which the daily rate changes, i.e. today's 00:00 UTC. */
    fun dailyRateTime(now: Instant = Clock.System.now()): String =
        DateHelper.getOnlyTime(Date(PremiumRule.dayStart(now.epochSeconds) * MILLIS_PER_SECOND))

    fun integer(value: Long): String = numberFormatter.formatCoinFull(BigDecimal(value), null, 0)

    private fun format(instant: Instant, pattern: String): String =
        DateHelper.formatDate(Date(instant.toEpochMilliseconds()), pattern)
}

@Composable
fun rememberPremiumFormatter(numberFormatter: IAppNumberFormatter = koinInject()): PremiumFormatter =
    remember(numberFormatter) { PremiumFormatter(numberFormatter) }
