package cash.p.terminal.modules.coin.page

import cash.p.terminal.modules.market.chart.ChartSeries
import cash.p.terminal.modules.market.chart.SeriesPoint
import cash.p.terminal.modules.market.chart.TimeRange
import cash.p.terminal.modules.market.converter.ConverterQuote
import cash.p.terminal.modules.market.converter.ConverterState
import cash.p.terminal.modules.market.converter.ConverterUiState
import cash.p.terminal.modules.market.converter.ConverterUnit
import cash.p.terminal.modules.market.converter.UnitPrice
import cash.p.terminal.modules.market.home.HoldingCell
import cash.p.terminal.modules.market.home.LoadStatus
import cash.p.terminal.modules.market.home.MarketHomeSamples
import cash.p.terminal.modules.market.home.PickItem
import cash.p.terminal.modules.market.home.Trend
import cash.p.terminal.modules.market.picker.CoinPickerState
import cash.p.terminal.modules.market.picker.PickerCoin
import cash.p.terminal.modules.market.picker.PickerCurrency
import cash.p.terminal.modules.market.picker.PopularUnit
import cash.p.terminal.network.data.entity.ChartPeriod
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.sin

/** The data of the design reference, for previews and the layout check. */
object CoinPageSamples {
    private const val NBSP = "\u00A0"
    private const val POINTS = 48
    private const val START = 1_766_000_000L
    private const val STEP = 1_800L
    private const val NOW_MS = (START + POINTS * STEP) * 1_000

    private fun cell(text: String) = ChangeCell(text, if (text.startsWith("−")) Trend.Down else Trend.Up)

    private fun priceSeries(seed: Int, isUp: Boolean) = ChartSeries(
        List(POINTS) { i ->
            val drift = if (isUp) i * 0.35 else -i * 0.35
            SeriesPoint(START + i * STEP, 100 + sin((i + seed) * 0.5) * 6 + sin((i + seed) * 1.7) * 2 + drift)
        },
    )

    private fun rankSeries(seed: Int, steady: Boolean) = ChartSeries(
        List(POINTS) { i ->
            val value = if (steady) 1.0 else 2.0 + ((i + seed) / 12) % 3
            SeriesPoint(START + i * STEP, value)
        },
        isRank = true,
    )

    private val range = TimeRange(START, START + (POINTS - 1) * STEP)

    private fun header(
        id: String, symbol: String, name: String, rank: Int, price: String, change: String, isFavorite: Boolean = false,
    ) = CoinHeader(id, CoinStatus.Content, symbol, name, null, rank, price, cell(change), isFavorite)

    private val btc = header("bitcoin", "BTC", "Bitcoin", 1, "$ 47${NBSP}642", "−1,04%", isFavorite = true)
    private val eth = header("ethereum", "ETH", "Ethereum", 2, "$ 1${NBSP}471,96", "+0,15%")
    private val pirate = header("piratecash", "PIRATE", "PirateCash", 698, "$ 0,02467", "+8,74%", isFavorite = true)

    private fun changes(a: List<String>, b: List<String>? = null, ratio: List<String>? = null) =
        ChartPeriod.entries.mapIndexed { i, period ->
            ChangeRow(period, cell(a[i]), b?.let { cell(it[i]) }, ratio?.let { cell(it[i]) }, canSelect = true)
        }

    private val btcChanges = listOf("−0,95%", "−1,04%", "+5,03%", "−13,3%", "−36,3%", "+235%")
    private val ethChanges = listOf("+0,15%", "+0,15%", "+9,26%", "−11,1%", "−17,4%", "+85%")
    private val ratioChanges = listOf("−1,10%", "−1,19%", "−3,92%", "−2,52%", "−23,2%", "+81%")

    private fun links(vararg groups: Pair<LinkGroupKind, List<String>>) = groups.map { (kind, urls) ->
        LinkGroup(kind, urls.map { CoinLink("https://$it/", it.substringBefore('/')) })
    }

    private val btcAbout = CoinAbout(
        description = "Bitcoin — платёжная сеть, в которой участники отправляют BTC друг другу напрямую. " +
            "Майнеры подтверждают операции и добавляют их в блокчейн.",
        categories = listOf("Bitcoin", "Proof of Work", "Платежи"),
        faq = CoinFaq(
            topMarket = TopMarketAnswer("Binance", "BTC/USDT", "12,4"),
            dayPrice = DayPriceAnswer("$ 48${NBSP}142,68", "$ 47${NBSP}642", "−1,04%"),
            circulatingSupply = "19,6 млн BTC",
        ),
        links = links(
            LinkGroupKind.Websites to listOf("bitcoin.org"),
            LinkGroupKind.Explorers to List(7) { if (it == 0) "mempool.space" else "explorer$it.example" },
            LinkGroupKind.Community to List(4) { if (it == 0) "twitter.com" else "community$it.example" },
            LinkGroupKind.SourceCode to listOf("github.com", "gitlab.com"),
        ),
        apiId = "bitcoin",
    )

    private val btcNetworks = listOf(
        NetworkRow(
            "bitcoin", "Bitcoin", null, null, "https://mempool.space/", NetworkWalletState.InWallet, null,
        ),
        NetworkRow(
            "thorchain", "THORChain", null, "BTC-BTC", "https://thorchain.net/", NetworkWalletState.Unavailable, null,
        ),
    )

    private val pirateNetworks = listOf(
        NetworkRow(
            "piratecash", "PirateCash", null, null, "https://explorer.p.cash/", NetworkWalletState.InWallet, null,
        ),
        NetworkRow(
            "binance-smart-chain", "BNB Smart Chain", null, "0xafcc1f8e0dd7c8a7ad56e5d10a9d9b4a1bacac05",
            "https://bscscan.com/", NetworkWalletState.NotAdded, null,
        ),
        NetworkRow(
            "ethereum", "Ethereum", null, "0xb990d1f8e0dd7c8a7ad56e5d10a9d9b4a1b017d7a",
            "https://etherscan.io/", NetworkWalletState.NotAdded, null,
        ),
        NetworkRow(
            "the-open-network", "TON", null, "EQDCb2lQ7pQe0a5y2r9sV3xN4kT8mUwZ6hJdFg1oPcV1u8XY",
            "https://tonscan.org/", NetworkWalletState.NotAdded, null,
        ),
    )

    private fun chart(
        lines: List<CoinChartLine>,
        legend: List<LegendItem> = emptyList(),
        status: LoadStatus = LoadStatus.Content,
        notice: ChartNotice? = null,
    ) = CoinChartState(lines, if (lines.isEmpty()) null else range, status, notice, legend)

    private val btcLine = CoinChartLine(ChartLineKind.PriceA, "BTC", priceSeries(1, false))

    val bitcoin = CoinPageState(
        key = CoinPageKey("bitcoin"),
        currencyCode = "USD",
        coin = btc,
        bitcoinPrice = BitcoinPrice("1 BTC", "100 млн"),
        previousCoinId = null,
        nextCoinId = "ethereum",
        chart = chart(listOf(btcLine)),
        changes = changes(btcChanges),
        comparison = null,
        holding = HoldingCell(false, "$ 571,7", "0,012 BTC", BigDecimal("16.4"), false),
        facts = MarketFacts(1, "$ 958,76 млрд", "$ 17,38 млрд"),
        analytics = null,
        markets = null,
        networks = btcNetworks,
        about = btcAbout,
        shareUrl = "https://p.cash/coins/bitcoin",
    )

    val pirateCoin = bitcoin.copy(
        key = CoinPageKey("piratecash"),
        coin = pirate,
        bitcoinPrice = BitcoinPrice("0,00000051782 BTC", "51,782"),
        previousCoinId = "tether",
        nextCoinId = "cosanta",
        chart = chart(listOf(CoinChartLine(ChartLineKind.PriceA, "PIRATE", priceSeries(3, true)))),
        changes = changes(listOf("−0,54%", "+8,74%", "+13,9%", "−13,6%", "+48%", "−24,5%")),
        networks = pirateNetworks,
        holding = HoldingCell(false, "$ 154,19", "6${NBSP}250 PIRATE", BigDecimal("4.4"), false),
        facts = MarketFacts(698, "$ 3,12 млн", "$ 41,2 тыс."),
        about = btcAbout.copy(
            description = "PirateCash — сеть для одноранговых сервисов. В кошельке можно отслеживать как монету " +
                "основной сети, так и токены PIRATE в других сетях.",
            categories = listOf("PirateCash", "P2P", "Стейкинг"),
            links = links(
                LinkGroupKind.Websites to listOf("p.cash", "piratecash.net", "piratecash.info"),
                LinkGroupKind.Explorers to listOf(
                    "etherscan.io/token/0xb990d93c308a31c737aa91839e8ba8eaf4017d7a",
                    "intel.arkm.com/explorer/token/piratecash",
                    "ethplorer.io/address/0xb990d93c308a31c737aa91839e8ba8eaf4017d7a",
                    "bscscan.com/token/0xafcc12e4040615e7afe9fb4330eb3d9120acac05",
                    "binplorer.com/address/0xafcc12e4040615e7afe9fb4330eb3d9120acac05",
                    "tonscan.org/address/EQDCb2loMIB8YS53GEo2r2ggS9AW1Dz-zX_as4DtxXV1u8XY",
                    "tonviewer.com/EQDCb2loMIB8YS53GEo2r2ggS9AW1Dz-zX_as4DtxXV1u8XY",
                ),
                LinkGroupKind.Community to listOf(
                    "twitter.com/PirateCash_NET", "facebook.com/PirateCash", "reddit.com/r/PirateCash",
                    "t.me/PirateCash_ENG",
                ),
                LinkGroupKind.SourceCode to listOf("github.com/piratecash/piratecash"),
            ),
            apiId = "piratecash",
        ),
    )

    val hybrid = bitcoin.copy(
        key = CoinPageKey("bitcoin", mode = ChartMode.Hybrid),
        chart = chart(
            listOf(btcLine, CoinChartLine(ChartLineKind.RankA, "BTC", rankSeries(0, steady = true))),
        ),
    )

    val rank = bitcoin.copy(
        key = CoinPageKey("bitcoin", mode = ChartMode.Rank),
        chart = chart(listOf(CoinChartLine(ChartLineKind.RankA, "BTC", rankSeries(0, steady = true)))),
    )

    private val comparison = ComparisonState(eth, "32,3664", cell("−1,19%"))

    private fun pairLegend(vararg kinds: Pair<ChartLineKind, String>, visible: ChartLineKind? = null) =
        kinds.map { (kind, name) -> LegendItem(kind, name, isVisible = visible == null || kind == visible) }

    val pair = bitcoin.copy(
        key = CoinPageKey("bitcoin", "ethereum"),
        comparison = comparison,
        changes = changes(btcChanges, ethChanges, ratioChanges),
        chart = chart(
            listOf(CoinChartLine(ChartLineKind.Ratio, "BTC/ETH", priceSeries(4, false))),
            pairLegend(
                ChartLineKind.PriceA to "BTC", ChartLineKind.PriceB to "ETH", ChartLineKind.Ratio to "BTC/ETH",
                visible = ChartLineKind.Ratio,
            ),
        ),
    )

    val pairThreeLines = pair.copy(
        chart = chart(
            listOf(
                btcLine,
                CoinChartLine(ChartLineKind.PriceB, "ETH", priceSeries(7, true)),
                CoinChartLine(ChartLineKind.Ratio, "BTC/ETH", priceSeries(4, false)),
            ),
            pairLegend(ChartLineKind.PriceA to "BTC", ChartLineKind.PriceB to "ETH", ChartLineKind.Ratio to "BTC/ETH"),
        ),
    )

    val rankPair = pair.copy(
        key = CoinPageKey("bitcoin", "ethereum", mode = ChartMode.Rank),
        chart = chart(
            listOf(
                CoinChartLine(ChartLineKind.RankA, "BTC", rankSeries(0, steady = true)),
                CoinChartLine(ChartLineKind.RankB, "ETH", rankSeries(5, steady = true)),
            ),
            pairLegend(ChartLineKind.RankA to "BTC", ChartLineKind.RankB to "ETH"),
        ),
    )

    val loadingChart = bitcoin.copy(chart = chart(emptyList(), status = LoadStatus.Loading))
    val failedChart = bitcoin.copy(chart = chart(emptyList(), status = LoadStatus.Error))
    val noLines = pair.copy(chart = chart(emptyList(), notice = ChartNotice.SelectLines))
    val loading = bitcoin.copy(coin = btc.copy(status = CoinStatus.Loading))
    val notFound = bitcoin.copy(coin = btc.copy(status = CoinStatus.NotFound, symbol = "foo"))
    val failed = bitcoin.copy(coin = btc.copy(status = CoinStatus.Error))

    private val usd = ConverterUnit.Fiat("USD")
    private val btcUnit = ConverterUnit.Coin("bitcoin", "BTC")
    private val quote = ConverterQuote(
        prices = mapOf(
            btcUnit.key to UnitPrice(BigDecimal(47_642), BigDecimal.ONE),
            usd.key to UnitPrice(BigDecimal.ONE, BigDecimal.ONE),
        ),
        updatedAt = NOW_MS,
        serverTime = NOW_MS,
        basePrices = mapOf(btcUnit.key to BigDecimal(47_642)),
    )

    val converter = ConverterUiState(
        converter = ConverterState(btcUnit, usd, input = "1", quote = quote, output = BigDecimal(47_642)),
        status = LoadStatus.Content,
        balances = mapOf(btcUnit.key to BigDecimal("0.012")),
        base = usd,
    )

    private val pirateUnit = ConverterUnit.Coin("piratecash", "PIRATE")

    val converterPirate = converter.copy(
        converter = ConverterState(
            pirateUnit, usd, input = "6250",
            quote = quote.copy(
                prices = quote.prices + (pirateUnit.key to UnitPrice(BigDecimal("0.02467"), BigDecimal.ONE)),
                basePrices = mapOf(pirateUnit.key to BigDecimal("0.02467")),
            ),
            output = BigDecimal("154.19"),
        ),
        balances = mapOf(pirateUnit.key to BigDecimal("6250")),
    )

    val converterStale = converter.copy(
        converter = converter.converter.copy(quote = quote.copy(serverTime = NOW_MS + 3_600_000)),
    )

    val converterInvalid = converter.copy(
        converter = converter.converter.copy(input = "1,2,3", isInputInvalid = true, output = null),
    )

    val converterNoRate = converter.copy(
        converter = converter.converter.copy(quote = quote.copy(prices = quote.prices - usd.key)),
    )

    val converterFailed = ConverterUiState(
        converter = ConverterState(btcUnit, usd, input = "1"), status = LoadStatus.Error, balances = emptyMap(),
        base = usd,
    )

    val picker = CoinPickerState(
        status = LoadStatus.Content,
        popular = listOf(
            PopularUnit(ConverterUnit.Fiat("EUR"), false),
            PopularUnit(ConverterUnit.Fiat("RUB"), false),
            PopularUnit(ConverterUnit.Fiat("UAH"), false),
            PopularUnit(btcUnit, true),
            PopularUnit(ConverterUnit.Coin("ethereum", "ETH"), false),
            PopularUnit(ConverterUnit.Coin("tether", "USDT"), false),
        ),
        currencies = listOf(
            PickerCurrency("EUR", "Евро", null, false),
            PickerCurrency("RUB", "Российский рубль", null, false),
            PickerCurrency("UAH", "Украинская гривна", null, false),
        ),
        coins = MarketHomeSamples.coinRows.take(4).map { row ->
            PickerCoin(
                PickItem(
                    row.id, row.symbol, row.name, null, row.rank, "$ 1${NBSP}471,96", "+0,15%", Trend.Up, null,
                ),
                isSelected = row.rank == 1,
            )
        },
    )

    val comparePicker = picker.copy(
        coins = picker.coins.filterNot { it.isSelected },
        popular = listOf(
            "piratecash" to "PIRATE", "cosanta" to "COSA", "ethereum" to "ETH", "dash" to "DASH", "zcash" to "ZEC",
        ).map { (id, symbol) -> PopularUnit(ConverterUnit.Coin(id, symbol), false) },
        currencies = emptyList(),
    )
    val rankPicker = picker.copy(popular = emptyList(), currencies = emptyList())

    val texts = object : CoinPageTexts {
        override fun chartText(kind: ChartLineKind, value: Double): String = when (kind) {
            ChartLineKind.RankA, ChartLineKind.RankB -> "#${value.toInt()}"
            ChartLineKind.Ratio -> grouped(value.toBigDecimal())
            ChartLineKind.PriceA, ChartLineKind.PriceB -> "$ ${grouped(value.toBigDecimal())}"
        }

        override fun priceText(value: BigDecimal) = "$ ${grouped(value)}"

        override fun amountText(value: BigDecimal, unit: ConverterUnit) = grouped(value)
    }

    private fun grouped(value: BigDecimal): String {
        val plain = value.setScale(6, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
        val whole = plain.substringBefore('.').reversed().chunked(3).joinToString(NBSP).reversed()
        return if ('.' in plain) "$whole,${plain.substringAfter('.')}" else whole
    }
}
