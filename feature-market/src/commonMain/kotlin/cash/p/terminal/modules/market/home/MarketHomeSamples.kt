package cash.p.terminal.modules.market.home

import cash.p.terminal.modules.market.MarketModule.Tab
import cash.p.terminal.modules.market.SortingField
import cash.p.terminal.modules.market.settings.MarketMetric
import cash.p.terminal.modules.market.settings.MetricsPreset
import cash.p.terminal.network.data.entity.ChartPeriod
import java.math.BigDecimal
import kotlin.math.sin

/** The data of the design reference, for previews and the layout check. */
object MarketHomeSamples {

    private const val NBSP = "\u00A0"

    private fun series(seed: Int, isUp: Boolean): List<Double> = List(24) { i ->
        val trend = if (isUp) i * 0.35 else -i * 0.35
        sin((i + seed) * 0.9) * 2.0 + sin((i + seed) * 2.3) * 1.2 + trend
    }

    private fun trendOf(change: String) = if (change.startsWith("−")) Trend.Down else Trend.Up

    private fun pick(
        id: String, symbol: String, name: String, rank: Int, primary: String, change: String, seed: Int,
    ): PickItem {
        val trend = trendOf(change)
        return PickItem(id, symbol, name, null, rank, primary, change, trend, series(seed, trend == Trend.Up))
    }

    val pCashPicks = listOf(
        pick("piratecash", "PIRATE", "PirateCash", 698, "$ 0,02467", "+8,74%", 1),
        pick("cosanta", "COSA", "Cosanta", 1249, "$ 0,1783", "+5,23%", 2),
        pick("dash", "DASH", "Dash", 81, "$ 42,53", "−1,56%", 3),
        pick("zcash", "ZEC", "Zcash", 33, "$ 87,35", "+3,86%", 4),
        pick("bitcoin", "BTC", "Bitcoin", 1, "$ 47${NBSP}642", "−1,04%", 5),
        pick("dogecoin", "DOGE", "Dogecoin", 9, "$ 0,0865", "−3,15%", 6),
        pick("litecoin", "LTC", "Litecoin", 15, "$ 94,35", "+2,85%", 7),
        pick("monero", "XMR", "Monero", 13, "$ 198,74", "+2,38%", 8),
        pick("binancecoin", "BNB", "BNB", 5, "$ 448,93", "+2,42%", 9),
        pick("wdash", "WDASH", "Wrapped Dash", 1500, "$ 42,51", "−1,43%", 10),
        pick("the-open-network", "TON", "Toncoin", 20, "$ 1,72", "−2,62%", 11),
        pick("ethereum", "ETH", "Ethereum", 2, "$ 1${NBSP}471,96", "+0,15%", 12),
        pick("solana", "SOL", "Solana", 7, "$ 57,42", "+4,76%", 13),
        pick("polygon-ecosystem-token", "POL", "POL", 28, "$ 0,0781", "+4,82%", 14),
    )

    val volumePicks = listOf(
        pick("aeth", "AETH", "Ankr Staked ETH", 90, "$ 28,82 млрд", "+0,14%", 21),
        pick("tether", "USDT", "Tether", 3, "$ 24,94 млрд", "+0,04%", 22),
        pick("bitcoin", "BTC", "Bitcoin", 1, "$ 17,38 млрд", "−1,04%", 23),
    )

    val gainerPicks = listOf(
        pick("sc", "SC", "Siacoin", 447, "$ 0,3194", "+186,79%", 31),
        pick("casino", "CASINO", "Casino", 800, "$ 0,2293", "+121,72%", 32),
        pick("init", "INIT", "Initia", 300, "$ 0,234", "+53,61%", 33),
    )

    private fun coin(
        rank: Int, symbol: String, name: String, price: String, change: String, isFavorite: Boolean = false,
        holding: HoldingCell? = null,
    ): MarketRow {
        val trend = trendOf(change)
        return MarketRow(
            id = symbol.lowercase(), symbol = symbol, name = name, imageUrl = null, rank = rank,
            isFavorite = isFavorite, canOpen = true,
            cells = MarketMetric.entries.associateWith { MetricCell(price, change, trend) },
            sparkline = series(rank, trend == Trend.Up),
            holding = holding,
        )
    }

    val coinRows = listOf(
        coin(1, "BTC", "Bitcoin", "$ 47${NBSP}642", "−1,04%", isFavorite = true),
        coin(2, "ETH", "Ethereum", "$ 1${NBSP}471,96", "+0,15%"),
        coin(3, "USDT", "Tether", "$ 0,9994", "+0,04%"),
        coin(4, "USDC", "USDC", "$ 0,9997", "−0,01%"),
        coin(5, "BNB", "BNB", "$ 448,93", "+2,42%"),
        coin(6, "XRP", "XRP", "$ 0,7816", "−3,14%"),
        coin(7, "SOL", "Solana", "$ 57,42", "+4,76%"),
        coin(8, "TRX", "TRON", "$ 0,2431", "+1,17%"),
        coin(9, "DOGE", "Dogecoin", "$ 0,0865", "−3,15%"),
        coin(10, "ADA", "Cardano", "$ 0,341", "+2,51%"),
    )

    private fun held(share: String, value: String, amount: String) =
        HoldingCell(false, value, amount, BigDecimal(share), false)

    val walletRows = listOf(
        coin(2, "ETH", "Ethereum", "", "+0,15%", holding = held("64.3", "$ 2${NBSP}237,38", "1,52 ETH")),
        coin(1, "BTC", "Bitcoin", "", "+0,15%", true, held("16.4", "$ 571,7", "0,012 BTC")),
        coin(3, "USDT", "Tether", "", "+0,15%", holding = held("6.9", "$ 241,85", "242 USDT")),
        coin(698, "PIRATE", "PirateCash", "", "+0,15%", true, held("4.4", "$ 154,19", "6${NBSP}250 PIRATE")),
        coin(8, "TRX", "TRON", "", "+0,15%", holding = held("3.1", "$ 109,4", "450 TRX")),
        coin(81, "DASH", "Dash", "", "+0,15%", holding = held("3.0", "$ 102,92", "2,42 DASH")),
        coin(1249, "COSA", "Cosanta", "", "+0,15%", true, held("1.8", "$ 62,4", "350 COSA")),
    )

    val walletSummary = WalletSummary(
        total = "$ 3${NBSP}479,85", change = "+0,36%", changeTrend = Trend.Up, subtotal = null,
    )

    fun homeState(
        pick: PickKind = PickKind.PCash,
        tab: Tab = Tab.Coins,
        picks: List<PickItem> = pCashPicks,
        rows: List<MarketRow> = coinRows,
        rankLimit: RankLimit = RankLimit.Top1000,
        search: SearchState? = null,
        walletSummary: WalletSummary? = null,
        status: LoadStatus = LoadStatus.Content,
        totalCount: Int = 32,
    ) = MarketHomeState(
        tab = tab,
        currencyCode = "USD",
        period = ChartPeriod.DAY,
        pick = pick,
        rankLimit = rankLimit,
        sorting = SortingField.HighestCap,
        showCollections = true,
        showSparklines = true,
        metrics = MetricsPreset.Classic.metrics,
        activeMetric = MarketMetric.PriceWithChange,
        rowPeriod = ChartPeriod.DAY,
        maxPeriodAvailable = !pick.isMover,
        search = search,
        picks = PicksState(
            items = picks,
            status = LoadStatus.Content,
            totalCount = pCashPicks.size.takeIf { pick == PickKind.PCash },
        ),
        list = ListState(
            rows = rows,
            status = status,
            totalCount = totalCount,
            hasMore = tab == Tab.Coins && rows.size < totalCount,
            nextPortion = 10,
        ),
        walletSummary = walletSummary,
    )

    val home = homeState()
    val volume = homeState(PickKind.Volume, picks = volumePicks)
    val gainers = homeState(PickKind.Gainers, picks = gainerPicks)
    val wallet = homeState(
        PickKind.PCash, Tab.Wallet, pCashPicks, walletRows, walletSummary = walletSummary, totalCount = walletRows.size,
    )
    val search = homeState(search = SearchState("", 32))

    val pickState = MarketPickState(
        pick = PickKind.PCash,
        period = ChartPeriod.DAY,
        rankLimit = RankLimit.Top1000,
        maxPeriodAvailable = true,
        items = pCashPicks,
        status = LoadStatus.Content,
    )
}
