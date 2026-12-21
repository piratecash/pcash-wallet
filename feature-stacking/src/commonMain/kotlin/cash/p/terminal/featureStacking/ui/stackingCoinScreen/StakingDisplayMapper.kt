package cash.p.terminal.featureStacking.ui.stackingCoinScreen

import cash.p.terminal.featureStacking.ui.staking.StackingType
import cash.p.terminal.network.pirate.domain.enity.InvestmentData
import cash.p.terminal.network.pirate.domain.enity.StakingRoi
import cash.p.terminal.network.pirate.domain.enity.StakingRoiStatus
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.entities.Currency
import io.horizontalsystems.core.hoursUntil
import java.math.BigDecimal
import kotlin.time.Instant
import kotlin.time.toJavaInstant

private const val ROI_FRACTION_DIGITS = 2
private const val DEFAULT_DECIMALS = 8

/** Balance shown on screen: the adapter's when it is synced, else the server's, else the adapter's cached total. */
internal fun StakingRaw.resolvedBalance(): BigDecimal {
    val serverBalance = compact.valueOrNull()?.balance?.toBigDecimalOrNull()
    val cached = adapterBalance
    return if (adapterSynced && cached != null) cached else serverBalance ?: cached ?: BigDecimal.ZERO
}

/** Turns raw data into [StackingCoinUIState]. One mapper, so hiding the balance cannot be forgotten in one place. */
internal class StakingDisplayMapper(
    private val numberFormatter: IAppNumberFormatter,
    private val dates: StakingDateFormatter,
    private val clock: StakingClock,
) {
    fun map(
        type: StackingType,
        raw: StakingRaw,
        hidden: Boolean,
        currency: Currency,
        rowCache: StakingRowCache,
    ): StackingCoinUIState {
        val nowMillis = clock.nowMillis()
        val format = StakingFormat(
            numberFormatter, hidden, type.ticker, raw.token?.decimals ?: DEFAULT_DECIMALS, currency,
            raw.price?.takeIf { it.signum() > 0 },
        )
        val balance = raw.resolvedBalance()
        val screen = screenKind(raw, balance)
        val base = StackingCoinUIState(
            type = type,
            loading = raw.isScreenUndecided(balance),
            refreshing = raw.refreshing,
            balanceHidden = hidden,
            isWatchAccount = raw.isWatchAccount,
            token = raw.token,
            screen = screen,
            balance = format.amount(balance).takeIf { screen != StakingScreenKind.NO_ADDRESS },
            premiumType = raw.premiumType,
            daysPremiumLeft = raw.daysPremiumLeft,
            calculatorPrefill = calculatorPrefill(type, balance, hidden),
            roi = raw.roi.valueOrNull().toUi(),
            pool = raw.reserves.takeIf { type == StackingType.WDASH && screen.hasPool }?.poolUi(format, dates, balance),
        )
        if (screen != StakingScreenKind.CONTENT) return base
        val compact = raw.compact.valueOrNull()
        return base.copy(
            notice = stakingNotice(type, compact, balance)?.toUi(type, format),
            summary = compact?.let { summary(type, it, format, balance, nowMillis) },
            history = raw.historyUi(format, dates, nowMillis, rowCache),
            chart = raw.chartUi(format, dates, nowMillis),
            showCalculator = type != StackingType.WDASH || raw.reserves is Remote.Ready,
        )
    }

    private val StakingScreenKind.hasPool
        get() = this == StakingScreenKind.CONTENT || this == StakingScreenKind.NO_COINS

    /** A zero balance is either an empty wallet or a former staker: only the history tells them apart. */
    private fun StakingRaw.isScreenUndecided(balance: BigDecimal): Boolean =
        !noAddress && (compact is Remote.Loading ||
            compact is Remote.Ready && balance.signum() == 0 && history is Remote.Loading)

    private fun screenKind(raw: StakingRaw, balance: BigDecimal): StakingScreenKind {
        val historyRows = raw.history.valueOrNull()?.rows
        return when {
            raw.noAddress -> StakingScreenKind.NO_ADDRESS
            raw.compact !is Remote.Ready -> StakingScreenKind.DATA_UNAVAILABLE
            balance.signum() == 0 && historyRows?.isEmpty() == true -> StakingScreenKind.NO_COINS
            else -> StakingScreenKind.CONTENT
        }
    }

    private fun calculatorPrefill(type: StackingType, balance: BigDecimal, hidden: Boolean): String =
        if (!hidden && balance >= type.minStackingAmount.toBigDecimal()) {
            balance.stripTrailingZeros().toPlainString()
        } else {
            type.exampleAmount.toPlainString()
        }

    private fun StakingNotice.toUi(type: StackingType, format: StakingFormat): StakingNoticeUi {
        val minimum = format.number(type.minStackingAmount.toBigDecimal())
        val shown = !format.hidden
        return when (this) {
            is StakingNotice.ToActivation ->
                StakingNoticeUi.ToActivation(
                    remaining = format.coins(remaining).takeIf { shown },
                    balance = format.number(balance).takeIf { shown },
                    minimum = minimum,
                )

            is StakingNotice.ToPayout ->
                StakingNoticeUi.ToPayout(
                    remaining = format.coins(remaining).takeIf { shown },
                    accumulated = format.number(accumulated).takeIf { shown },
                    minimum = minimum,
                )

            StakingNotice.WaitingFirstAccrual -> StakingNoticeUi.WaitingFirstAccrual
        }
    }

    private fun summary(
        type: StackingType,
        compact: InvestmentData,
        format: StakingFormat,
        balance: BigDecimal,
        nowMillis: Long,
    ): StakingSummaryUi {
        val belowMinimum = type != StackingType.WDASH && balance < type.minStackingAmount.toBigDecimal()
        fun amount(value: String) = value.toBigDecimalOrNull()?.takeIf { !belowMinimum }?.let(format::amount)
        return StakingSummaryUi(
            totalIncome = amount(compact.mint),
            unpaid = amount(compact.unpaidBalance),
            nextAccrualHours = compact.nextAccrualAt.takeIf { !belowMinimum }
                ?.hoursUntil(Instant.fromEpochMilliseconds(nowMillis).toJavaInstant()),
            nextPayout = compact.nextPayoutAt.takeIf { !belowMinimum }?.let { dates.nextPayout(it.toEpochMilli()) },
        )
    }

    private fun StakingRoi?.toUi(): StakingRoiUi {
        val percent = this?.percent
        return when {
            this == null -> StakingRoiUi.Hidden
            status == StakingRoiStatus.NOT_CALCULATED -> StakingRoiUi.Calculating
            status == StakingRoiStatus.AVAILABLE && percent != null ->
                StakingRoiUi.Percent(numberFormatter.formatNumberShort(percent, ROI_FRACTION_DIGITS) + "%")

            else -> StakingRoiUi.Hidden
        }
    }
}
