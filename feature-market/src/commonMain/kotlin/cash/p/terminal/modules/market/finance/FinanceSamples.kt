package cash.p.terminal.modules.market.finance

import cash.p.terminal.modules.coin.page.ChangeCell
import cash.p.terminal.modules.coin.page.MarketFacts
import cash.p.terminal.modules.market.home.EmptyReason
import cash.p.terminal.modules.market.home.GAP
import cash.p.terminal.modules.market.home.HIDDEN_BALANCE
import cash.p.terminal.modules.market.home.HoldingCell
import cash.p.terminal.modules.market.home.LoadStatus
import cash.p.terminal.modules.market.home.Trend
import cash.p.terminal.modules.market.home.WalletSummary
import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.network.pirate.domain.enity.PeriodType
import cash.p.terminal.wallet.StackingType
import java.math.BigDecimal

/** The data of the design reference, for previews and the layout check. */
object FinanceSamples {

    private const val NBSP = "\u00A0"

    private fun change(text: String) = ChangeCell(text, if (text.startsWith("−")) Trend.Down else Trend.Up)

    private fun row(
        id: String, share: String, value: String, amount: String, change: ChangeCell,
        isHidden: Boolean = false,
    ) = PortfolioRow(
        id = id.lowercase(), symbol = id, imageUrl = null, canOpen = true,
        holding = HoldingCell(isHidden, value, amount, BigDecimal(share), false),
        shareText = "${share.removeSuffix(".0").replace('.', ',')}%",
        change = change,
    )

    private val rows = listOf(
        row("ETH", "64.3", "$ 2${NBSP}237,38", "1,52 ETH", change("+0,15%")),
        row("BTC", "16.4", "$ 571,7", "0,012 BTC", change("−1,04%")),
        row("USDT", "7.0", "$ 241,85", "242 USDT", change("+0,04%")),
        row("PIRATE", "4.4", "$ 154,19", "6${NBSP}250 PIRATE", change("+8,74%")),
        row("TRX", "3.1", "$ 109,4", "450 TRX", change("+1,17%")),
        row("DASH", "3.0", "$ 102,92", "2,42 DASH", change("−1,56%")),
        row("COSA", "1.8", "$ 62,4", "350 COSA", change("+5,23%")),
    )

    private val summary = WalletSummary("$ 3${NBSP}479,85", "+0,36%", Trend.Up, subtotal = null)

    private fun coin(
        id: String, symbol: String, name: String, price: String, change: String, facts: MarketFacts,
        compareWith: String? = null,
    ) = EcosystemCoin(
        id = id, symbol = symbol, name = name, imageUrl = null, price = price, change = change(change),
        facts = facts, compareWith = compareWith, stakingCoin = StackingType.ofCoin(id),
    )

    val ecosystem = listOf(
        coin("piratecash", "PIRATE", "PirateCash", "$ 0,02467", "+8,74%", MarketFacts(698, "$ 1,84 млн", "$ 310 тыс.")),
        coin("cosanta", "COSA", "Cosanta", "$ 0,1783", "+5,23%", MarketFacts(1249, "$ 1,2 млн", "$ 190 тыс.")),
        coin(
            "wdash", "WDASH", "Wrapped Dash", "$ 42,51", "−1,43%", MarketFacts(1032, "$ 1,42 млн", "$ 150 тыс."),
            compareWith = "dash",
        ),
    )

    private fun portfolio(
        rows: List<PortfolioRow> = this.rows,
        summary: WalletSummary? = this.summary,
        isLoading: Boolean = false,
        emptyReason: EmptyReason? = null,
    ) = PortfolioState(isLoading, ChartPeriod.DAY, summary, rows, emptyReason)

    private fun yieldRow(period: PeriodType, coin: String, fiat: String) = StakingRow(period, coin, fiat)

    private val stakingRows = listOf(
        yieldRow(PeriodType.DAY, "+1,3699", "+0,033795"),
        yieldRow(PeriodType.WEEK, "+9,589", "+0,236562"),
        yieldRow(PeriodType.MONTH, "+41,0959", "+1,0138"),
        yieldRow(PeriodType.YEAR, "+500", "+12,335"),
    )

    private val staking = StakingState(
        coin = StackingType.PCASH, name = "PirateCash", input = "10000", isInvalid = false, worth = "≈ $ 246,7",
        balance = "6${NBSP}250", canInsertBalance = true, rate = StakingRate.Percent("5%"), currencyCode = "USD",
        rows = stakingRows, status = LoadStatus.Content, isPriceFailed = false,
    )

    private fun state(
        tab: FinanceTab,
        portfolio: PortfolioState = portfolio(),
        ecosystem: List<EcosystemCoin> = this.ecosystem,
        status: LoadStatus = LoadStatus.Content,
        staking: StakingState = this.staking,
    ) = FinanceState(tab, staking, portfolio, ecosystem, status)

    private val emptyRows = stakingRows.map { it.copy(coin = GAP, fiat = GAP) }

    val stakingTab = state(FinanceTab.Staking)

    /** A wrong amount: the error under the field, no result, the balance hidden. */
    val stakingInvalid = state(
        FinanceTab.Staking,
        staking = staking.copy(
            coin = StackingType.COSANTA, name = "Cosanta", input = "12345678", isInvalid = true, worth = GAP,
            balance = HIDDEN_BALANCE, canInsertBalance = false, rate = StakingRate.Calculating, rows = emptyRows,
        ),
    )

    val stakingError = state(
        FinanceTab.Staking,
        staking = staking.copy(rate = StakingRate.Unknown, rows = emptyRows, status = LoadStatus.Error),
    )

    val portfolioTab = state(FinanceTab.Portfolio)
    val pcashTab = state(FinanceTab.PCash)

    val hiddenBalance = state(
        FinanceTab.Portfolio,
        portfolio(
            rows = rows.map { it.copy(holding = HoldingCell(true, null, null, null, false), shareText = null) },
            summary = WalletSummary(null, "+0,36%", Trend.Up, null),
        ),
    )

    val noCoins = state(
        FinanceTab.Portfolio, portfolio(emptyList(), null, emptyReason = EmptyReason.NoWalletCoins),
    )
    val noAccount = state(
        FinanceTab.Portfolio, portfolio(emptyList(), null, emptyReason = EmptyReason.NoWalletAccount),
    )
    val loadingPortfolio = state(FinanceTab.Portfolio, portfolio(emptyList(), null, isLoading = true))
    val loadingEcosystem = state(FinanceTab.PCash, ecosystem = emptyList(), status = LoadStatus.Loading)

    /** Market data failed: the balances stay, their changes are gaps. */
    val portfolioMarketError = state(
        FinanceTab.Portfolio,
        portfolio(
            rows = rows.map { it.copy(change = ChangeCell(GAP, Trend.Neutral)) },
            summary = summary.copy(change = null),
        ),
        ecosystem = emptyList(),
        status = LoadStatus.Error,
    )
    val ecosystemError = state(FinanceTab.PCash, ecosystem = emptyList(), status = LoadStatus.Error)

    val longAmount = state(
        FinanceTab.Portfolio,
        portfolio(
            rows = listOf(
                row(
                    "SHIB", "99.0", "$ 123${NBSP}456${NBSP}789${NBSP}012,34", "98${NBSP}765${NBSP}432${NBSP}101 SHIB",
                    change("+12 345,67%"),
                ),
                rows[1],
            ),
            summary = WalletSummary("$ 123${NBSP}456${NBSP}789${NBSP}583,04", "+12 345,67%", Trend.Up, null),
        ),
    )
}
