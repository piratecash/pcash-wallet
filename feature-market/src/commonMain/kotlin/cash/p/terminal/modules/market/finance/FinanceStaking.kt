package cash.p.terminal.modules.market.finance

import cash.p.terminal.modules.market.converter.ConverterUnit
import cash.p.terminal.modules.market.converter.isInsertedBalanceGone
import cash.p.terminal.modules.market.data.MarketHoldings
import cash.p.terminal.modules.market.home.GAP
import cash.p.terminal.modules.market.home.HIDDEN_BALANCE
import cash.p.terminal.modules.market.home.LoadStatus
import cash.p.terminal.modules.market.home.MarketCellFactory
import cash.p.terminal.modules.market.home.toBigDecimalOrGap
import cash.p.terminal.network.pirate.domain.enity.CalculatorItemData
import cash.p.terminal.network.pirate.domain.enity.PeriodType
import cash.p.terminal.network.pirate.domain.enity.StakingRoi
import cash.p.terminal.network.pirate.domain.enity.StakingRoiStatus
import cash.p.terminal.network.pirate.domain.enity.roiFor
import cash.p.terminal.wallet.StackingType
import cash.p.terminal.wallet.stackingType
import io.horizontalsystems.core.AmountInputResult
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.parseAmountInput
import java.math.BigDecimal
import java.math.RoundingMode

private const val STAKE_DECIMALS = 6
private val STAKE_SHAPE = Regex("""\d{1,7}([.,]\d{0,6})?""")
private val MIN_YIELD = BigDecimal("0.000001")
private val PERIODS = listOf(PeriodType.DAY, PeriodType.WEEK, PeriodType.MONTH, PeriodType.YEAR)

/** Above zero, at most 7 integer and 6 fraction digits as typed (spaces aside); null for anything else. */
internal fun stakeOf(text: String): BigDecimal? {
    if (!STAKE_SHAPE.matches(text.filterNot(Char::isWhitespace))) return null
    return (parseAmountInput(text, STAKE_DECIMALS) as? AmountInputResult.Valid)?.value?.takeIf { it.signum() > 0 }
}

internal val StackingType.key get() = ConverterUnit.Coin(coinUid, ticker).key

/** By [StackingType.key]: the BEP-20 staking wallet's amount, null when hidden, no entry without one. */
internal fun MarketHoldings.stakingBalances(): Map<String, BigDecimal?> {
    if (isLoading) return emptyMap()
    return items.asSequence()
        .flatMap { it.wallets }
        .mapNotNull { holding -> holding.wallet.stackingType()?.let { it to holding } }
        .distinctBy { (coin) -> coin }
        .associate { (coin, holding) -> coin.key to holding.amount.takeUnless { holding.isHidden } }
}

internal data class StakingRequest(val coin: StackingType, val amount: BigDecimal, val token: Int)

internal data class StakingQuote(val request: StakingRequest, val items: Result<List<CalculatorItemData>>)

internal data class StakingModel(
    val coin: StackingType = StackingType.PCASH,
    val inputs: Map<StackingType, String> = StackingType.entries.associateWith { it.exampleAmount.toPlainString() },
    /** Coins whose input is their inserted balance. */
    val inserted: Set<StackingType> = emptySet(),
    val quote: StakingQuote? = null,
    /** The last answer: a failed reload does not leave the former rate as if it were current. */
    val roi: Result<Map<String, StakingRoi>>? = null,
) {
    val input: String get() = inputs.getValue(coin)

    fun withInput(text: String, isBalance: Boolean = false) =
        copy(inputs = inputs + (coin to text), inserted = if (isBalance) inserted + coin else inserted - coin)
}

internal fun FinanceModel.stakingRequest(): StakingRequest? =
    stakeOf(staking.input)?.let { StakingRequest(staking.coin, it, token) }

/** The balance of the chosen coin as the field takes it, null when it cannot be inserted. */
internal fun FinanceModel.balanceInput(): String? {
    val amount = holdings?.stakingBalances()?.get(staking.coin.key) ?: return null
    val text = amount.setScale(STAKE_DECIMALS, RoundingMode.DOWN).stripTrailingZeros().toPlainString()
    return text.takeIf { stakeOf(it) != null }
}

internal fun FinanceModel.insertBalance(): FinanceModel =
    balanceInput()?.let { copy(staking = staking.withInput(it, isBalance = true)) } ?: this

/** Same rule as the converter: an inserted balance goes with its account or once it is hidden. */
internal fun FinanceModel.withHoldings(next: MarketHoldings): FinanceModel {
    val balances = next.stakingBalances()
    val gone = staking.inserted.filter { isInsertedBalanceGone(it.key, holdings?.accountId, next.accountId, balances) }
    val cleared = staking.copy(inputs = staking.inputs + gone.associateWith { "" }, inserted = staking.inserted - gone)
    return copy(holdings = next, staking = cleared)
}

internal class StakingProjector(private val cells: MarketCellFactory, private val formatter: IAppNumberFormatter) {

    fun project(m: FinanceModel): StakingState {
        val staking = m.staking
        val coin = staking.coin
        val request = m.stakingRequest()
        val quote = staking.quote?.takeIf { request != null && it.request == request }
        val items = quote?.items?.getOrDefault(emptyList()).orEmpty()
        val entry = m.entries[coin.coinUid]
        val isPriceFailed = m.status == LoadStatus.Error
        return StakingState(
            coin = coin,
            name = entry?.name ?: coin.ticker,
            input = staking.input,
            isInvalid = staking.input.isNotBlank() && request == null,
            worth = request?.takeUnless { isPriceFailed }?.let { worth(m, it.amount) } ?: GAP,
            balance = balance(m),
            canInsertBalance = m.balanceInput() != null,
            rate = staking.roi?.fold({ rate(it.roiFor(coin.coinUid)) }, { StakingRate.Failed }) ?: StakingRate.Unknown,
            currencyCode = m.currency.code,
            rows = PERIODS.map { period -> row(period, items.find { it.periodType == period }, m.code) },
            status = when {
                request == null -> LoadStatus.Content
                quote == null -> LoadStatus.Loading
                quote.items.isSuccess -> LoadStatus.Content
                else -> LoadStatus.Error
            },
            isPriceFailed = isPriceFailed,
        )
    }

    private fun worth(m: FinanceModel, amount: BigDecimal): String? =
        m.entries[m.staking.coin.coinUid]?.price(m.code)?.let { "≈ " + cells.price(it * amount, m.currency) }

    private fun balance(m: FinanceModel): String? {
        val balances = m.holdings?.stakingBalances().orEmpty()
        val key = m.staking.coin.key
        if (key !in balances) return null
        val amount = balances[key] ?: return HIDDEN_BALANCE
        return amount.takeIf { it.signum() > 0 }
            ?.let { formatter.format(it.setScale(STAKE_DECIMALS, RoundingMode.DOWN), 0, STAKE_DECIMALS) }
    }

    private fun rate(roi: StakingRoi?): StakingRate {
        val percent = roi?.percent
        return when {
            roi?.status == StakingRoiStatus.NOT_CALCULATED -> StakingRate.Calculating
            roi?.status == StakingRoiStatus.AVAILABLE && percent != null -> StakingRate.Percent(cells.share(percent))
            else -> StakingRate.Unknown
        }
    }

    private fun row(period: PeriodType, item: CalculatorItemData?, code: String) = StakingRow(
        period = period,
        coin = item?.let { yieldText(it.amount) } ?: GAP,
        fiat = item?.price?.get(code)?.toBigDecimalOrGap()?.let(::yieldText) ?: GAP,
    )

    private fun yieldText(value: BigDecimal): String = when {
        value < MIN_YIELD -> formatter.format(MIN_YIELD, 0, STAKE_DECIMALS, prefix = "<")
        else -> formatter.format(value, 0, yieldDecimals(value), prefix = "+")
    }

    private fun yieldDecimals(value: BigDecimal) = when {
        value < BigDecimal.ONE -> STAKE_DECIMALS
        value < BigDecimal(100) -> 4
        else -> 2
    }
}
