package cash.p.terminal.featureStacking.ui.stackingCoinScreen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import cash.p.terminal.featureStacking.ui.StakingChartDisplayMode
import cash.p.terminal.featureStacking.ui.staking.StackingType
import cash.p.terminal.network.pirate.domain.enity.MasternodeType
import cash.p.terminal.premium.domain.usecase.PremiumType
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.entities.Currency
import io.horizontalsystems.core.entities.Value
import java.math.BigDecimal
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import java.util.TimeZone

/** Sample data for previews and nothing else. */
internal object PreviewNumberFormatter : IAppNumberFormatter {
    private val symbols = DecimalFormatSymbols(Locale.forLanguageTag("ru")).apply { groupingSeparator = '\u00A0' }

    private fun plain(value: Number, maxDigits: Int, minDigits: Int = 0) =
        DecimalFormat("#,##0", symbols).apply {
            maximumFractionDigits = maxDigits
            minimumFractionDigits = minDigits
        }.format(value)

    override fun format(
        value: Number,
        minimumFractionDigits: Int,
        maximumFractionDigits: Int,
        prefix: String,
        suffix: String,
    ) = prefix + plain(value, maximumFractionDigits, minimumFractionDigits) + suffix

    override fun formatCoinNotRounded(value: BigDecimal, code: String?, coinDecimals: Int) =
        formatCoinFull(value, code, coinDecimals)

    override fun formatCoinFull(value: BigDecimal, code: String?, coinDecimals: Int) =
        "${plain(value, coinDecimals)} ${code.orEmpty()}".trim()

    override fun formatCoinShort(value: BigDecimal, code: String?, coinDecimals: Int) =
        formatCoinFull(value, code, coinDecimals)

    override fun formatNumberShort(value: BigDecimal, maximumFractionDigits: Int) =
        plain(value, maximumFractionDigits)

    override fun formatFiatFull(value: BigDecimal, symbol: String) = symbol + plain(value, 2, 2)

    override fun formatFiatShort(value: BigDecimal, symbol: String, currencyDecimals: Int) =
        symbol + plain(value, currencyDecimals)

    override fun formatValueAsDiff(value: Value): String {
        val percent = (value as? Value.Percent)?.percent ?: return ""
        val sign = if (percent.signum() > 0) "+" else ""
        return sign + plain(percent, 2) + "%"
    }
}

private object PreviewDates : StakingDateFormatter() {
    override val timeZone: TimeZone get() = TimeZone.getTimeZone("UTC")
    override val locale: Locale get() = Locale.forLanguageTag("ru")
}

internal fun previewToken(type: StackingType) = Token(
    coin = Coin(uid = type.coinUid, name = type.ticker, code = type.ticker),
    blockchain = Blockchain(BlockchainType.BinanceSmartChain, "BNB Smart Chain", null),
    type = TokenType.Native,
    decimals = 18,
)

private const val CHART_END_SEC = 1_797_589_680L
private val previewCurrency = Currency("USDT", "$", 2)
private val coinTrend = listOf(.36, .42, .29, .34, .57, .53, .74, .62, .75, .9, .84, 1.0)
private const val NODE_COUNT = 20

private fun amount(coins: String, fiat: String?, hidden: Boolean) =
    if (hidden) StakingAmountUi(HIDDEN_VALUE, HIDDEN_VALUE) else StakingAmountUi(coins, fiat)

private fun previewLabels(type: StackingType, hidden: Boolean) =
    StakingChartLabels(hidden, type.ticker, previewCurrency, PreviewNumberFormatter, PreviewDates)

private fun windowStepSec(window: StakingChartWindow) = when (window) {
    StakingChartWindow.DAY -> 3_600L
    StakingChartWindow.WEEK -> 86_400L
    StakingChartWindow.MONTH -> 86_400L
    StakingChartWindow.YEAR -> 2_592_000L
}

private fun windowCount(window: StakingChartWindow) = when (window) {
    StakingChartWindow.DAY -> 24
    StakingChartWindow.WEEK -> 7
    StakingChartWindow.MONTH -> 30
    StakingChartWindow.YEAR -> 12
}

private fun previewWindow(window: StakingChartWindow, scale: Double, hidden: Boolean): StakingChartWindowUi {
    val count = windowCount(window)
    val points = (0 until count).map { i ->
        val pos = (coinTrend.size - 1) * i / (count - 1).toDouble()
        val j = pos.toInt().coerceAtMost(coinTrend.size - 2)
        val level = coinTrend[j] * (1 - (pos - j)) + coinTrend[j + 1] * (pos - j)
        val coins = BigDecimal(scale * level)
        StakingChartPoint(
            timestampSec = CHART_END_SEC - (count - 1 - i) * windowStepSec(window),
            coins = if (hidden) BigDecimal(level) else coins,
            fiat = if (hidden) BigDecimal(level) else coins * BigDecimal(28.4996 * (1 + (i % 5 - 2) * .03)),
        )
    }
    return StakingChartWindowUi(ChartStatus.READY, points)
}

internal fun previewChart(
    type: StackingType,
    window: StakingChartWindow = StakingChartWindow.DAY,
    unit: StakingChartDisplayMode = StakingChartDisplayMode.COINS,
    hidden: Boolean = false,
    empty: Boolean = false,
) = StakingChartUi(
    window = window,
    unit = unit,
    hidden = hidden,
    windows = StakingChartWindow.entries.associateWith {
        if (empty) {
            StakingChartWindowUi(ChartStatus.READY)
        } else {
            previewWindow(it, scale = if (type == StackingType.WDASH) .06 else 4.5, hidden = hidden)
        }
    },
    labels = previewLabels(type, hidden),
)

private fun previewNodes() = List(NODE_COUNT) { i ->
    val evo = i % 5 == 0
    PoolNodeUi(
        type = if (evo) MasternodeType.EVO else MasternodeType.REGULAR,
        number = i / 5 * 4 + (if (evo) 1 else i % 5),
        status = when {
            i < 3 -> PoolNodeStatus.QUEUED
            i < 7 -> PoolNodeStatus.BANNED
            i < 12 -> PoolNodeStatus.NOT_FOUND
            else -> PoolNodeStatus.UNKNOWN
        },
        locked = if (evo) "4 000 DASH" else "1 000 DASH",
        nextPayment = if (i < 3) "${18 + i} дек., ${12 + 5 * i}:${24 + 7 * i}" else null,
    )
}

internal fun previewPool(hidden: Boolean = false, balanceZero: Boolean = false): StakingPoolUi.Data {
    val nodes = previewNodes()
    val counts = PoolCounts(
        total = nodes.size,
        evo = nodes.count { it.type == MasternodeType.EVO },
        byStatus = nodes.groupingBy { it.status }.eachCount(),
    )
    return StakingPoolUi.Data(
        nodes = nodes,
        counts = counts,
        status = poolStatus(counts),
        locked = "32 000 DASH",
        share = "1,0943%".takeIf { !hidden && !balanceZero },
    )
}

private const val SAMPLE_TX_ID = "0xfaf624371bbf1ed5992473f38e43b86c015e1cf922401b255cdc7b1be6bd5faf"
private const val SAMPLE_EXPLORER_URL = "https://bscscan.com/tx/$SAMPLE_TX_ID"

private fun payoutRow(
    id: Long,
    day: StakingDay,
    stage: StakingPayoutStage?,
    created: String,
    sent: String? = null,
    confirmed: String? = null,
    hasTx: Boolean = false,
    amount: String = "+2,54114267",
) = StakingHistoryRowUi(
    id = id,
    kind = StakingHistoryKind.PAYOUT,
    day = day,
    amount = amount,
    fiat = "$72,42",
    stage = stage,
    createdTime = created,
    sentTime = sent,
    confirmedTime = confirmed,
    stakedAmount = null,
    txId = SAMPLE_TX_ID.takeIf { hasTx },
    explorerUrl = SAMPLE_EXPLORER_URL.takeIf { hasTx },
    expandable = true,
)

private fun accrualRow(id: Long, day: StakingDay, time: String, staked: String, amount: String = "0,06107567") =
    StakingHistoryRowUi(
        id = id,
        kind = StakingHistoryKind.ACCRUAL,
        day = day,
        amount = amount,
        fiat = "$1,74",
        stage = null,
        createdTime = time,
        sentTime = null,
        confirmedTime = null,
        stakedAmount = staked,
        txId = null,
        explorerUrl = null,
        expandable = true,
    )

internal const val PREVIEW_CONFIRMED_ROW_ID = 4L
internal const val PREVIEW_ACCRUAL_ROW_ID = 5L

/** All five payout stages, a legacy payout and an accrual, as in the design. */
internal fun previewPayoutRows(hidden: Boolean = false): List<StakingHistoryRowUi> {
    val rows = listOf(
        payoutRow(1, StakingDay.Today, StakingPayoutStage.QUEUED, "10:26:12"),
        payoutRow(2, StakingDay.Today, StakingPayoutStage.PROCESSING, "10:21:09"),
        payoutRow(3, StakingDay.Today, StakingPayoutStage.SENT, "10:17:36", sent = "10:19:12"),
        payoutRow(
            PREVIEW_CONFIRMED_ROW_ID, StakingDay.Yesterday, StakingPayoutStage.CONFIRMED, "22:55:24",
            sent = "22:56:55", confirmed = "22:57:24", hasTx = true,
        ),
        accrualRow(PREVIEW_ACCRUAL_ROW_ID, StakingDay.Yesterday, "22:55:24", "350,17246353 wDASH"),
        payoutRow(6, StakingDay.Yesterday, StakingPayoutStage.UNKNOWN, "08:23:00"),
        payoutRow(7, StakingDay.Date("15 ДЕК. 2026"), null, "09:42:00"),
    )
    return if (hidden) rows.map { it.copy(amount = HIDDEN_VALUE, fiat = HIDDEN_VALUE, expandable = false) } else rows
}

private fun accrualRows(type: StackingType, hidden: Boolean): List<StakingHistoryRowUi> {
    val staked = "${if (type == StackingType.WDASH) "350,17246353" else "120,4938"} ${type.ticker}"
    val rows = listOf(
        accrualRow(1, StakingDay.Today, "08:10:56", staked),
        accrualRow(2, StakingDay.Yesterday, "22:55:24", staked),
    )
    return if (hidden) rows.map { it.copy(amount = HIDDEN_VALUE, fiat = HIDDEN_VALUE, expandable = false) } else rows
}

private fun base(type: StackingType, hidden: Boolean) = StackingCoinUIState(
    type = type,
    loading = false,
    balanceHidden = hidden,
    token = previewToken(type),
    showCalculator = true,
    calculatorPrefill = if (type == StackingType.WDASH) "350,17246353" else "120,4938",
)

internal fun previewWdashActive(hidden: Boolean = false, rows: List<StakingHistoryRowUi>? = null) =
    base(StackingType.WDASH, hidden).copy(
        balance = amount("350,17246353 wDASH", "$9 979,78", hidden),
        summary = StakingSummaryUi(
            totalIncome = amount("2,60221834 wDASH", "$74,16", hidden),
            unpaid = amount("0,06107567 wDASH", "$1,74", hidden),
            nextAccrualHours = null,
            nextPayout = null,
        ),
        roi = StakingRoiUi.Calculating,
        pool = previewPool(hidden),
        history = StakingHistoryUi(rows ?: accrualRows(StackingType.WDASH, hidden)),
        chart = previewChart(StackingType.WDASH, hidden = hidden),
    )

internal fun previewWdashPayouts() = previewWdashActive(rows = previewPayoutRows())

internal fun previewWdashSmall() = base(StackingType.WDASH, false).copy(
    balance = amount("0,5 wDASH", "$14,25", false),
    notice = StakingNoticeUi.ToPayout("0,95643 wDASH", "0,04357", "1"),
    summary = StakingSummaryUi(
        totalIncome = amount("0,04357 wDASH", "$1,24", false),
        unpaid = amount("0,04357 wDASH", "$1,24", false),
        nextAccrualHours = null,
        nextPayout = null,
    ),
    roi = StakingRoiUi.Calculating,
    pool = previewPool(),
    history = StakingHistoryUi(listOf(accrualRow(1, StakingDay.Today, "08:15:24", "0,5 wDASH", "0,04357"))),
    chart = previewChart(StackingType.WDASH),
)

internal fun previewWdashWaiting() = base(StackingType.WDASH, false).copy(
    balance = amount("350,17246353 wDASH", "$9 979,78", false),
    notice = StakingNoticeUi.WaitingFirstAccrual,
    summary = StakingSummaryUi(StakingAmountUi("0 wDASH", "$0"), StakingAmountUi("0 wDASH", "$0"), null, null),
    roi = StakingRoiUi.Calculating,
    pool = previewPool(),
    chart = previewChart(StackingType.WDASH, empty = true),
)

internal fun previewWdashZero() = base(StackingType.WDASH, false).copy(
    screen = StakingScreenKind.NO_COINS,
    pool = previewPool(balanceZero = true),
    showCalculator = false,
)

internal fun previewWdashOffline() = base(StackingType.WDASH, false).copy(
    screen = StakingScreenKind.DATA_UNAVAILABLE,
    balance = amount("350,17246353 wDASH", "$9 979,78", false),
    showCalculator = false,
)

internal fun previewPirateActive(hidden: Boolean = false) = base(StackingType.PCASH, hidden).copy(
    balance = amount("120,4938 PIRATE", "$2,67", hidden),
    summary = StakingSummaryUi(
        totalIncome = amount("104,5554 PIRATE", "$2,32", hidden),
        unpaid = amount("4,5554 PIRATE", "$0,10", hidden),
        nextAccrualHours = 1,
        nextPayout = "2026-12-19 10:28",
    ),
    roi = StakingRoiUi.Percent("8%"),
    premiumType = PremiumType.PIRATE,
    history = StakingHistoryUi(accrualRows(StackingType.PCASH, hidden)),
    chart = previewChart(StackingType.PCASH, hidden = hidden),
)

internal fun previewPirateSmall() = base(StackingType.PCASH, false).copy(
    balance = amount("62,5 PIRATE", "$1,38", false),
    notice = StakingNoticeUi.ToActivation("37,5 PIRATE", "62,5", "100"),
    summary = StakingSummaryUi(totalIncome = null, unpaid = null, nextAccrualHours = null, nextPayout = null),
    roi = StakingRoiUi.Percent("8%"),
    premiumType = PremiumType.NONE,
    chart = previewChart(StackingType.PCASH, empty = true),
)

internal fun previewCosaSmallPast() = base(StackingType.COSANTA, false).copy(
    balance = amount("0,002811 COSA", "$0,00", false),
    notice = StakingNoticeUi.ToActivation("0,997189 COSA", "0,002811", "1"),
    summary = StakingSummaryUi(
        totalIncome = amount("10 COSA", "$3,71", false),
        unpaid = amount("2,8913 COSA", "$1,07", false),
        nextAccrualHours = null,
        nextPayout = null,
    ),
    roi = StakingRoiUi.Percent("25%"),
    premiumType = PremiumType.TRIAL,
    daysPremiumLeft = 3,
    history = StakingHistoryUi(
        listOf(
            payoutRow(
                10, StakingDay.Yesterday, StakingPayoutStage.CONFIRMED, "22:55:24",
                confirmed = "22:56:12", amount = "+10",
            ),
            accrualRow(1, StakingDay.Yesterday, "22:55:24", "250 COSA", "0,07643"),
        ),
    ),
    chart = previewChart(StackingType.COSANTA, StakingChartWindow.WEEK),
)

@Composable
internal fun StakingPreviewFrame(dark: Boolean = true, content: @Composable () -> Unit) {
    ComposeAppTheme(darkTheme = dark) {
        Box(Modifier.background(ComposeAppTheme.colors.backgroundBase)) { content() }
    }
}

internal object NoOpStackingCoinActions : StackingCoinActions {
    override fun onBuy(token: Token) = Unit
    override fun onCalculator(prefill: String) = Unit
    override fun onCoinInfo(coinUid: String) = Unit
    override fun onToggleBalanceVisibility() = Unit
    override fun onRetry() = Unit
    override fun onLoadMoreHistory() = Unit
    override fun onRetryReserves() = Unit
    override fun onRetryChart() = Unit
    override fun onSelectChartWindow(window: StakingChartWindow) = Unit
    override fun onSelectChartUnit(unit: StakingChartDisplayMode) = Unit
    override fun onCopy(text: String) = Unit
    override fun onOpenUrl(url: String) = Unit
}
