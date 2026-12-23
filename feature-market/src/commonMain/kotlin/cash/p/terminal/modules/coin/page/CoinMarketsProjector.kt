package cash.p.terminal.modules.coin.page

import cash.p.terminal.modules.market.converter.ConverterUnit
import cash.p.terminal.modules.market.data.ExchangeListing
import cash.p.terminal.modules.market.home.GAP
import cash.p.terminal.modules.market.home.LoadStatus
import cash.p.terminal.modules.market.home.MarketCellFactory
import cash.p.terminal.modules.market.sortedByDescendingNullLast
import cash.p.terminal.network.pirate.domain.market.CoinTicker
import io.horizontalsystems.core.IAppNumberFormatter
import java.math.BigDecimal
import java.math.RoundingMode

internal const val MARKETS_PORTION = 10
private const val MAX_GROUPS = 3

enum class VolumeUnit { Fiat, Coins, Percent }

/** A null [quote] is all pairs. */
data class MarketsSettings(
    val quote: String? = null,
    val verifiedOnly: Boolean = false,
    val unit: VolumeUnit = VolumeUnit.Fiat,
)

/** The part of the volume traded for [quote]; a null quote is "Others", which opens the choice of all [quotes][CoinMarkets.quotes]. */
data class QuoteShare(val quote: String?, val share: String, val fraction: Float, val isSelected: Boolean)

/** One pair on one exchange, also what its details show. */
data class CoinMarketRow(
    /** The place by volume among all markets, whatever is filtered out. */
    val number: Int,
    val exchange: String,
    val exchangeImageUrl: String?,
    /** Null when it is not known. */
    val isVerified: Boolean?,
    /** What is traded and what it is paid with. */
    val base: String,
    val quote: String,
    /** How much of [quote] one [base] costs. */
    val rate: String,
    val volumeFiat: String,
    val volumeCoins: String,
    val share: String,
    val unit: VolumeUnit,
    /** Null when there is nothing to compare with. */
    val compareCoinId: String?,
    /** Null when one of the sides has no rate. */
    val converterUnit: ConverterUnit?,
) {
    val volume
        get() = when (unit) {
            VolumeUnit.Fiat -> volumeFiat
            VolumeUnit.Coins -> volumeCoins
            VolumeUnit.Percent -> share
        }

    val secondaryVolume get() = if (unit == VolumeUnit.Fiat) volumeCoins else volumeFiat
}

data class CoinMarkets(
    val status: LoadStatus,
    /** The whole volume of the coin for 24 hours. */
    val volumeFiat: String,
    val volumeCoins: String,
    /** The bar: the biggest quotes and "Others". */
    val groups: List<QuoteShare>,
    /** Empty when the coin has no markets at all. */
    val quotes: List<QuoteShare>,
    val settings: MarketsSettings,
    /** Without a verified exchange among the markets there is no such filter. */
    val canFilterVerified: Boolean,
    /** Counted after the filters. */
    val foundCount: Int,
    val rows: List<CoinMarketRow>,
    /** How many rows "Show more" adds; 0 hides it. */
    val nextPortion: Int,
)

internal class CoinMarketsProjector(
    private val cells: MarketCellFactory,
    private val formatter: IAppNumberFormatter,
) {
    private class Market(val number: Int, val ticker: CoinTicker, val quote: String)

    fun project(m: CoinPageModel): CoinMarkets {
        val tickers = m.tickers[m.key.coinA]
        val marks = m.listings[m.key.coinA]?.let(::ExchangeMarks)
        val all = tickers?.getOrNull().orEmpty().sortedByDescendingNullLast { it.volumeUsd.known() }
            .mapIndexed { index, ticker -> Market(index + 1, ticker, ticker.targetSymbol?.uppercase() ?: GAP) }
        val canFilterVerified = all.any { marks?.isVerified(it.ticker) == true }
        val settings = m.marketsSettings.let { it.copy(verifiedOnly = it.verifiedOnly && canFilterVerified) }
        val found = all.filter { market ->
            (settings.quote == null || market.quote == settings.quote) &&
                (!settings.verifiedOnly || marks?.isVerified(market.ticker) == true)
        }
        val quotes = quotes(all, settings.quote)
        val entry = m.coin(m.key.coinA).merged
        val volume = entry?.volume(m.code)
        return CoinMarkets(
            status = when {
                tickers == null -> LoadStatus.Loading
                tickers.isFailure -> LoadStatus.Error
                else -> LoadStatus.Content
            },
            volumeFiat = cells.short(volume, m.currency),
            volumeCoins = coins(volume, entry?.price(m.code), m),
            groups = groups(quotes),
            quotes = quotes.map { it.second },
            settings = settings,
            canFilterVerified = canFilterVerified,
            foundCount = found.size,
            rows = found.take(m.shownMarkets).map { row(m, it, marks, settings.unit) },
            nextPortion = (found.size - m.shownMarkets).coerceIn(0, MARKETS_PORTION),
        )
    }

    /** The busiest market, its pair named as in its row. */
    fun topMarket(m: CoinPageModel): TopMarketAnswer? {
        val marks = m.listings[m.key.coinA]?.let(::ExchangeMarks)
        return m.tickers[m.key.coinA]?.getOrNull().orEmpty()
            .sortedByDescending { it.volumeUsd ?: BigDecimal.ZERO }
            .firstNotNullOfOrNull { it.topMarketAnswer(m, marks) }
    }

    private fun CoinTicker.topMarketAnswer(m: CoinPageModel, marks: ExchangeMarks?): TopMarketAnswer? {
        val quote = targetSymbol?.uppercase() ?: return null
        val base = base(m, this, quote, marks) ?: return null
        val share = volumePercent ?: return null
        val exchange = market ?: return null
        return TopMarketAnswer(exchange = exchange, pair = "$base/$quote", share = cells.share(share))
    }

    /** The shares are of the whole volume, so a filter does not change them. */
    private fun quotes(all: List<Market>, selected: String?): List<Pair<BigDecimal, QuoteShare>> =
        all.groupBy { it.quote }
            .mapValues { (_, markets) -> markets.sumOf { it.ticker.volumePercent.known() ?: BigDecimal.ZERO } }
            .entries.sortedByDescending { it.value }
            .map { (quote, percent) -> percent to share(quote, percent, isSelected = quote == selected) }

    private fun groups(quotes: List<Pair<BigDecimal, QuoteShare>>): List<QuoteShare> {
        if (quotes.size <= MAX_GROUPS) return quotes.map { it.second }
        val others = quotes.drop(MAX_GROUPS - 1)
        return quotes.take(MAX_GROUPS - 1).map { it.second } +
            share(quote = null, others.sumOf { it.first }, isSelected = others.any { it.second.isSelected })
    }

    private fun share(quote: String?, percent: BigDecimal, isSelected: Boolean) =
        QuoteShare(quote, cells.share(percent.known()), percent.toFloat() / HUNDRED.toFloat(), isSelected)

    private fun row(m: CoinPageModel, market: Market, marks: ExchangeMarks?, unit: VolumeUnit): CoinMarketRow {
        val ticker = market.ticker
        val volumeUsd = ticker.volumeUsd.known()
        val base = base(m, ticker, market.quote, marks)
        return CoinMarketRow(
            number = market.number,
            exchange = ticker.market ?: GAP,
            exchangeImageUrl = marks?.logo(ticker),
            isVerified = marks?.isVerified(ticker),
            base = base ?: GAP,
            quote = market.quote,
            rate = ticker.price.known()?.takeIf { base != null }
                ?.let { formatter.formatCoinFull(it, market.quote, RATE_DECIMALS) } ?: GAP,
            volumeFiat = cells.short(volumeUsd?.let { m.rates[m.code]?.getOrNull()?.fromUsd(it) }, m.currency),
            volumeCoins = coins(volumeUsd, ticker.priceUsd.known(), m),
            share = cells.share(ticker.volumePercent.known()),
            unit = unit,
            compareCoinId = ticker.otherCoin(m),
            converterUnit = converterUnit(m, market),
        )
    }

    /** Where the coin itself is the quote, the server does not say what is traded. */
    private fun base(m: CoinPageModel, ticker: CoinTicker, quote: String, marks: ExchangeMarks?): String? =
        if (ticker.targetId == m.key.coinA) marks?.base(ticker, quote) else ticker.fromSymbol?.uppercase()

    /** Counted from the money: the volume of the server is in the traded coin, which can be another one. */
    private fun coins(volume: BigDecimal?, price: BigDecimal?, m: CoinPageModel): String {
        if (volume == null || price.known() == null) return GAP
        val amount = volume.divide(price, SATOSHI_DECIMALS, RoundingMode.HALF_UP)
        return formatter.formatCoinShort(amount, m.symbol(m.key.coinA), SATOSHI_DECIMALS)
    }

    private fun converterUnit(m: CoinPageModel, market: Market): ConverterUnit? {
        val ticker = market.ticker
        if (m.converterPair() == null) return null
        val isCurrency = ticker.targetId.isNullOrBlank() && market.quote.lowercase() in m.ratedCurrencies
        if (isCurrency) return ConverterUnit.Fiat(market.quote)
        val isPriced = ticker.price.known() != null && ticker.priceUsd.known() != null
        return ticker.otherCoin(m)?.takeIf { isPriced }?.let { ConverterUnit.Coin(it, market.quote) }
    }

    private fun CoinTicker.otherCoin(m: CoinPageModel) = targetId?.takeIf { it.isNotBlank() && it != m.key.coinA }
}

private fun BigDecimal?.known() = this?.takeIf { it.signum() > 0 }

/** Finds what blocksdecoded knows about a market of p.cash: the two spell names of exchanges a little differently. */
internal class ExchangeMarks(listings: List<ExchangeListing>) {
    private val byExchange = listings.groupBy { it.exchange.normalized() }

    fun isVerified(ticker: CoinTicker) = find(ticker).any { it.isVerified }

    fun logo(ticker: CoinTicker) = find(ticker).firstNotNullOfOrNull { it.logoUrl }

    /** The coin traded for [quote]; null when several pairs share the link or the coin has an address for a ticker. */
    fun base(ticker: CoinTicker, quote: String): String? {
        val url = ticker.tradeUrl ?: return null
        return find(ticker).filter { it.tradeUrl == url }.map { it.base.uppercase() }.distinct().singleOrNull()
            ?.takeIf { it != quote && !it.startsWith("0X") }
    }

    private fun find(ticker: CoinTicker) = ticker.market?.let { byExchange[it.normalized()] }.orEmpty()

    private fun String.normalized() = lowercase().filter { it.isLetterOrDigit() }
}
