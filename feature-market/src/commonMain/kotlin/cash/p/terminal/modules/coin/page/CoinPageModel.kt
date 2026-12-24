package cash.p.terminal.modules.coin.page

import cash.p.terminal.modules.market.chart.SeriesPoint
import cash.p.terminal.modules.market.converter.ConverterUnit
import cash.p.terminal.modules.market.data.ExchangeListing
import cash.p.terminal.modules.market.data.MarketHoldings
import cash.p.terminal.modules.market.data.UsdRate
import cash.p.terminal.modules.market.home.MarketEntry
import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.network.pirate.domain.market.CoinCard
import cash.p.terminal.network.pirate.domain.market.CoinTicker
import cash.p.terminal.network.pirate.domain.market.MarketCoin
import cash.p.terminal.network.pirate.domain.market.PlaceNotFoundException
import cash.p.terminal.wallet.Token
import io.horizontalsystems.core.entities.Currency

/** Prices are in USD; a rank series is a journal of changes. Times are epoch seconds. */
internal class LoadedSeries(val points: List<SeriesPoint>, val loadedAt: Long)

/** The two sources of a coin; null is "not answered yet", a null [entry] value is "not in the list". */
internal data class CoinData(
    val card: Result<CoinCard>? = null,
    val entry: Result<MarketCoin?>? = null,
) {
    /** The card without the volume, which only the list entry has; the entry alone when there is no card. */
    val merged: MarketEntry?
        get() {
            val listed = entry?.getOrNull()
            return (card?.getOrNull()?.toMarketCoin(listed) ?: listed)?.let(MarketEntry::of)
        }

    val status: CoinStatus
        get() = when {
            merged != null -> CoinStatus.Content
            card == null || entry == null -> CoinStatus.Loading
            card.exceptionOrNull() is PlaceNotFoundException && entry.isSuccess -> CoinStatus.NotFound
            else -> CoinStatus.Error
        }

    private fun CoinCard.toMarketCoin(listed: MarketCoin?) = MarketCoin(
        id = id,
        name = name,
        symbol = symbol,
        image = image,
        rank = rank,
        prices = prices,
        marketCaps = marketCaps,
        volumes24h = listed?.volumes24h.orEmpty(),
        priceChanges = priceChanges,
        isActive = isActive,
        isCurrency = isCurrency,
        isRealCurrency = isRealCurrency,
    )
}

/**
 * Answers are stored under what they answer, and the screen reads only those of the current [key], so a late answer
 * for a former choice is never shown.
 */
internal data class CoinPageModel(
    val key: CoinPageKey,
    val currency: Currency,
    val retryToken: Int = 0,
    val visibleLines: Set<ChartLineKind> = DEFAULT_LINES,
    val coins: Map<String, CoinData> = emptyMap(),
    /** Bumped with every new series request, so that answers of a former one are told apart. */
    val seriesGeneration: Int = 0,
    /** Answers of the current [seriesGeneration] only: two series are combined only when both are fresh. */
    val series: Map<SeriesKey, Result<LoadedSeries>> = emptyMap(),
    /** The last loaded prices, whatever request they answered: only a lone price line may show them. */
    val lastPrices: Map<SeriesKey, LoadedSeries> = emptyMap(),
    /** By currency code; a null rate means the server has none. */
    val rates: Map<String, Result<UsdRate?>> = emptyMap(),
    val tickers: Map<String, Result<List<CoinTicker>>> = emptyMap(),
    /** No key until blocksdecoded has answered for the coin: the screen works without it. */
    val listings: Map<String, List<ExchangeListing>> = emptyMap(),
    /** Lower-case codes of the currencies that can be converted to. */
    val ratedCurrencies: Set<String> = emptySet(),
    val marketsSettings: MarketsSettings = MarketsSettings(),
    val shownMarkets: Int = MARKETS_PORTION,
    val tokens: Map<String, List<Token>> = emptyMap(),
    val favorites: Set<String> = emptySet(),
    val holdings: MarketHoldings? = null,
    /** The balances may still be priced in the former currency. */
    val holdingsCurrency: Currency = currency,
) {
    val code = currency.code.lowercase()

    fun coin(id: String) = coins[id] ?: CoinData()

    /** What was chosen on the other tabs is about the former coin and goes with it. */
    fun withKey(next: CoinPageKey): CoinPageModel {
        val isSameCoin = next.coinA == this.key.coinA
        val key = next.normalized().let { if (isSameCoin) it else it.copy(analysisPeriod = ChartPeriod.DAY) }
        if (key == this.key) return this
        val changed = copy(
            key = key,
            visibleLines = if (key.coins == this.key.coins) visibleLines else DEFAULT_LINES,
            coins = coins.filterKeys { it in key.coins },
            lastPrices = lastPrices.filterKeys { it.id in key.coins },
            marketsSettings = if (isSameCoin) marketsSettings else MarketsSettings(),
            shownMarkets = if (isSameCoin) shownMarkets else MARKETS_PORTION,
        )
        val isNewRequest = key.neededSeries() != this.key.neededSeries()
        return if (isNewRequest) changed.nextSeriesGeneration() else changed
    }

    fun withMarketsSettings(settings: MarketsSettings) =
        copy(marketsSettings = settings, shownMarkets = MARKETS_PORTION)

    fun withTickers(id: String, loaded: Result<List<CoinTicker>>) =
        copy(tickers = tickers + (id to loaded.orKept(tickers[id])))

    fun withCard(id: String, card: Result<CoinCard>) =
        copy(coins = coins + (id to coin(id).let { it.copy(card = card.orKept(it.card)) }))

    fun withEntry(id: String, entry: Result<MarketCoin?>) =
        copy(coins = coins + (id to coin(id).let { it.copy(entry = entry.orKept(it.entry)) }))

    /** An answer of a former [generation] is dropped. */
    fun withSeries(key: SeriesKey, loaded: Result<LoadedSeries>, generation: Int): CoinPageModel {
        if (generation != seriesGeneration) return this
        val price = loaded.getOrNull()?.takeIf { !key.isRank }
        val prices = if (price == null) lastPrices else lastPrices + (key to price)
        return copy(series = series + (key to loaded), lastPrices = prices)
    }

    /** A lone price line keeps showing its former series while it reloads, and when the reload fails. */
    fun chartAnswer(key: SeriesKey): Result<LoadedSeries>? {
        val answer = series[key]
        val isLonePriceLine = this.key.mode == ChartMode.Price && !this.key.isComparing
        val former = lastPrices[key]?.takeIf { isLonePriceLine && answer?.isSuccess != true }
        return former?.let { Result.success(it) } ?: answer
    }

    fun withRate(code: String, rate: Result<UsdRate?>) = copy(rates = rates + (code to rate.orKept(rates[code])))

    /** Forgets failures so that a retry shows loading again. */
    fun retried() = copy(
        retryToken = retryToken + 1,
        coins = coins.mapValues { (_, data) ->
            CoinData(data.card?.takeIf { it.isSuccess }, data.entry?.takeIf { it.isSuccess })
        },
        rates = rates.filterValues { it.getOrNull() != null },
        tickers = tickers.filterValues { it.isSuccess },
    ).nextSeriesGeneration()

    /** Null while the coin has no price: there is nothing to convert. */
    fun converterPair(): Pair<ConverterUnit, ConverterUnit>? {
        val entry = coin(key.coinA).merged?.takeIf { it.coin?.prices?.isNotEmpty() == true } ?: return null
        return ConverterUnit.Coin(entry.id, entry.symbol.uppercase()) to ConverterUnit.Fiat(currency.code)
    }

    private fun nextSeriesGeneration() = copy(seriesGeneration = seriesGeneration + 1, series = emptyMap())

    /** A failed refresh does not take away what is already shown. */
    private fun <T> Result<T>.orKept(former: Result<T>?) = if (isFailure && former?.isSuccess == true) former else this

    companion object {
        val DEFAULT_LINES = setOf(ChartLineKind.Ratio, ChartLineKind.RankA, ChartLineKind.RankB)
    }
}
