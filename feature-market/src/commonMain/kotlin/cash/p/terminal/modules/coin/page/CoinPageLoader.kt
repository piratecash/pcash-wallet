package cash.p.terminal.modules.coin.page

import cash.p.terminal.modules.market.chart.SeriesPoint
import cash.p.terminal.modules.market.data.MarketExtrasRepository
import cash.p.terminal.modules.market.data.attempt
import cash.p.terminal.modules.market.home.RequestLimiter
import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.network.pirate.domain.repository.PlaceMarketsRepository
import cash.p.terminal.wallet.MarketKitWrapper
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.DispatcherProvider
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.Clock

internal data class CoinsRequest(val ids: List<String>, val currencyCode: String, val token: Int)

internal data class SeriesRequest(val keys: List<SeriesKey>, val generation: Int)

internal data class MarketsRequest(val id: String, val token: Int)

/** Every answer comes as soon as it is there, as a change of the page model; a failure is an answer too. */
class CoinPageLoader(
    private val places: PlaceMarketsRepository,
    private val extras: MarketExtrasRepository,
    private val marketKit: MarketKitWrapper,
    private val dispatcherProvider: DispatcherProvider,
) {
    private val logger = Logger.withTag("CoinPageLoader")

    /** The first id is the coin of the page: only its markets and networks are shown. */
    internal fun coins(request: CoinsRequest): Flow<(CoinPageModel) -> CoinPageModel> = channelFlow {
        val code = request.currencyCode.lowercase()
        request.ids.forEach { id ->
            launch {
                val card = logger.attempt("Coin card failed") { places.coinCard(id) }
                send { it.withCard(id, card) }
            }
        }
        launch {
            val listed = logger.attempt("List entry failed") { places.coinsByIds(request.ids, code) }
            send { model ->
                request.ids.fold(model) { acc, id ->
                    acc.withEntry(id, listed.map { coins -> coins.find { it.id == id } })
                }
            }
        }
        launch {
            val rate = logger.attempt("Currency rate failed") { extras.usdRate(request.currencyCode) }
            send { it.withRate(code, rate) }
        }
        val mainId = request.ids.first()
        launch {
            val tickers = logger.attempt("Markets of the coin failed") { places.tickers(mainId) }
            send { it.withTickers(mainId, tickers) }
        }
        launch {
            logger.attempt("Local catalogue failed") { tokens(mainId) }
                .onSuccess { tokens -> send { it.copy(tokens = it.tokens + (mainId to tokens)) } }
        }
    }

    internal fun series(request: SeriesRequest): Flow<(CoinPageModel) -> CoinPageModel> = channelFlow {
        val limiter = RequestLimiter()
        request.keys.forEach { key ->
            launch {
                val loaded = limiter.run { logger.attempt("Coin series failed") { load(key) } }
                send { it.withSeries(key, loaded, request.generation) }
            }
        }
    }

    /** Extras of the list of markets: it stays usable when they fail. */
    internal fun markets(request: MarketsRequest): Flow<(CoinPageModel) -> CoinPageModel> = channelFlow {
        launch {
            logger.attempt("Exchange listings failed") { extras.exchangeListings(request.id) }
                .onSuccess { listings -> send { it.copy(listings = it.listings + (request.id to listings)) } }
        }
        launch {
            logger.attempt("Currencies failed") { extras.currencies() }
                .onSuccess { found -> send { it.copy(ratedCurrencies = found.map { item -> item.id }.toSet()) } }
        }
    }

    private suspend fun load(key: SeriesKey): LoadedSeries {
        val points = if (key.isRank) {
            // An unknown rank stays in the journal as NaN: the chart must not draw a rank over it.
            places.rankSeries(key.id, key.period.journal).map {
                SeriesPoint(it.timeMs / MILLIS, it.rank?.toDouble() ?: Double.NaN)
            }
        } else {
            places.priceSeries(key.id, key.period).filter { it.value.isFinite() }
                .map { SeriesPoint(it.timeMs / MILLIS, it.value) }
        }
        return LoadedSeries(points.sortedBy { it.time }, Clock.System.now().epochSeconds)
    }

    private suspend fun tokens(id: String) = withContext(dispatcherProvider.io) {
        marketKit.fullCoins(listOf(id)).firstOrNull()?.tokens.orEmpty()
    }

    private companion object {
        const val MILLIS = 1000L
    }
}

/** Only changes are stored, so the rank at the start of the period is in a longer journal. */
private val ChartPeriod.journal: ChartPeriod
    get() = when (this) {
        ChartPeriod.HOUR, ChartPeriod.DAY, ChartPeriod.WEEK -> ChartPeriod.MONTH
        ChartPeriod.MONTH -> ChartPeriod.YEAR
        ChartPeriod.YEAR, ChartPeriod.MAX -> ChartPeriod.MAX
    }
