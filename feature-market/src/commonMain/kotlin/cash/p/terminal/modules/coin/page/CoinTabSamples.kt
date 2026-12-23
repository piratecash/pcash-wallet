package cash.p.terminal.modules.coin.page

import cash.p.terminal.modules.market.converter.ConverterUnit
import cash.p.terminal.modules.market.home.GAP
import cash.p.terminal.modules.market.home.LoadStatus
import cash.p.terminal.modules.market.home.Trend
import cash.p.terminal.network.data.entity.ChartPeriod
import kotlin.math.sin

/** The data of the design reference for the "Analytics" and "Markets" tabs, for previews and the layout check. */
object CoinTabSamples {
    private const val NBSP = "\u00A0"
    private const val ATH_DATE_MS = 1_759_708_800_000
    private const val ATL_DATE_MS = 1_372_982_400_000

    private fun cell(text: String) = ChangeCell(
        text,
        when {
            text == GAP -> Trend.Neutral
            text.startsWith("−") -> Trend.Down
            else -> Trend.Up
        },
    )

    private val trend = List(48) { i -> 48_300.0 - i * 9 + sin(i * 0.3) * 420 + sin(i * 1.3) * 90 }

    private fun pair(coinId: String?, quote: String, vararg changes: String) =
        PairDynamics(coinId, quote, PAIR_PERIODS.zip(changes.map(::cell)).toMap())

    private val range = PriceRange(
        ChartPeriod.DAY, LoadStatus.Content, "$ 47${NBSP}510", "$ 48${NBSP}626", position = 0.118f, trend = trend,
    )

    private val analyticsData = CoinAnalytics(
        range = range,
        pairs = listOf(
            pair(null, "USD", "−1,04%", "+5,03%", "−13,32%"),
            pair("ethereum", "ETH", "−1,19%", "−5,69%", "+14,52%"),
        ),
        ath = ExtremePrice("$ 126${NBSP}080", ATH_DATE_MS, cell("−62,21%")),
        atl = ExtremePrice("$ 67,81", ATL_DATE_MS, cell("+70${NBSP}158,07%")),
        fullyDilutedValuation = "$ 1 трлн",
        supply = CoinSupply("20,12 млн", "20,12 млн", "21 млн", "95,83%", 0.9583f, SupplyBasis.Max),
    )

    private val analyticsKey = CoinPageKey("bitcoin", tab = CoinPageTab.Analytics)
    private val bitcoin = CoinPageSamples.bitcoin

    val analytics = bitcoin.copy(key = analyticsKey, analytics = analyticsData)

    val analyticsLoading = analytics.copy(analytics = null)

    val analyticsFailed = analytics.copy(
        analytics = analyticsData.copy(range = PriceRange(ChartPeriod.DAY, LoadStatus.Error, GAP, GAP, null,
            emptyList())),
    )

    val analyticsNoData = analytics.copy(
        analytics = analyticsData.copy(
            range = PriceRange(ChartPeriod.DAY, LoadStatus.Content, GAP, GAP, null, emptyList()),
            pairs = listOf(pair(null, "USD", GAP, GAP, GAP)),
            ath = ExtremePrice(GAP, null, ChangeCell(GAP, Trend.Neutral)),
            atl = ExtremePrice(GAP, null, ChangeCell(GAP, Trend.Neutral)),
            fullyDilutedValuation = GAP,
            supply = CoinSupply(GAP, GAP, GAP, GAP, null, null),
        ),
    )

    private class Venue(
        val exchange: String, val quote: String, val fiat: String, val coins: String, val share: String,
        val isVerified: Boolean,
    )

    private val venues = listOf(
        Venue("Binance", "USDT", "$ 4,1 млрд", "86,09 тыс. BTC", "23,6%", true),
        Venue("Coinbase", "USD", "$ 2,85 млрд", "59,83 тыс. BTC", "16,4%", true),
        Venue("OKX", "USDT", "$ 1,96 млрд", "41,22 тыс. BTC", "11,3%", true),
        Venue("Bybit", "USDT", "$ 1,88 млрд", "39,4 тыс. BTC", "10,8%", true),
        Venue("Kraken", "USD", "$ 1,46 млрд", "30,64 тыс. BTC", "8,4%", true),
        Venue("Binance", "USDC", "$ 1,37 млрд", "28,82 тыс. BTC", "7,9%", true),
        Venue("Bitget", "USDT", "$ 1,08 млрд", "22,62 тыс. BTC", "6,2%", false),
        Venue("Gate", "USDT", "$ 712,58 млн", "14,96 тыс. BTC", "4,1%", false),
        Venue("KuCoin", "USDT", "$ 573,54 млн", "12,04 тыс. BTC", "3,3%", true),
        Venue("OKX", "USDC", "$ 486,64 млн", "10,21 тыс. BTC", "2,8%", true),
    )

    val marketRows = venues.mapIndexed { index, venue ->
        CoinMarketRow(
            number = index + 1,
            exchange = venue.exchange,
            exchangeImageUrl = null,
            isVerified = venue.isVerified,
            base = "BTC",
            quote = venue.quote,
            rate = "47${NBSP}670,6 ${venue.quote}",
            volumeFiat = venue.fiat,
            volumeCoins = venue.coins,
            share = venue.share,
            unit = VolumeUnit.Fiat,
            compareCoinId = "tether",
            converterUnit = ConverterUnit.Coin("tether", venue.quote),
        )
    }

    private val shares = listOf(
        QuoteShare("USDT", "62,7%", 0.627f, false),
        QuoteShare("USD", "24,8%", 0.248f, false),
        QuoteShare("USDC", "12,5%", 0.125f, false),
    )

    val marketsData = CoinMarkets(
        status = LoadStatus.Content,
        volumeFiat = "$ 17,38 млрд",
        volumeCoins = "364,8 тыс. BTC",
        groups = shares,
        quotes = shares,
        settings = MarketsSettings(),
        canFilterVerified = true,
        foundCount = 13,
        rows = marketRows,
        nextPortion = 3,
    )

    private val marketsKey = CoinPageKey("bitcoin", tab = CoinPageTab.Markets)

    val markets = bitcoin.copy(key = marketsKey, markets = marketsData)

    val marketsOthers = markets.copy(
        markets = marketsData.copy(
            groups = shares.take(2) + QuoteShare(null, "12,5%", 0.125f, false),
            quotes = shares + QuoteShare("EUR", "4,0%", 0.04f, false),
        ),
    )

    val marketsNothingFound = markets.copy(
        markets = marketsData.copy(
            settings = MarketsSettings(quote = "USDC", verifiedOnly = true),
            foundCount = 0, rows = emptyList(), nextPortion = 0,
        ),
    )

    val marketsNone = markets.copy(
        markets = marketsData.copy(groups = emptyList(), quotes = emptyList(), foundCount = 0, rows = emptyList()),
    )

    val marketsLoading = markets.copy(markets = marketsData.copy(status = LoadStatus.Loading))
    val marketsFailed = markets.copy(markets = marketsData.copy(status = LoadStatus.Error))
}
