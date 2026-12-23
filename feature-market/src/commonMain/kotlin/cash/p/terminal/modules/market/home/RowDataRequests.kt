package cash.p.terminal.modules.market.home

import cash.p.terminal.modules.market.MarketModule.Tab
import cash.p.terminal.modules.market.data.MarketExtrasRepository
import cash.p.terminal.modules.market.data.RankChangeWindow
import cash.p.terminal.modules.market.data.attempt
import cash.p.terminal.modules.market.settings.MarketMetric
import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.network.pirate.domain.repository.PlaceMarketsRepository
import co.touchlab.kermit.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the visible part of the screen needs beyond the list itself. */
internal data class Needs(
    val metric: MarketMetric,
    val rowIds: List<String>,
    val period: ChartPeriod,
    val currency: String,
    val rowSparklines: Boolean,
    val pickSparklines: List<Pair<String, ChartPeriod>>,
    /** A refresh drops the loaded row data, so the same rows have to be asked for again. */
    val refreshToken: Int,
)

internal fun HomeModel.needs(): Needs {
    val rowIds = if (tab == Tab.Wallet) {
        emptyList()
    } else {
        visibleIds.ifEmpty { firstRowIds() }
    }
    val shownPicks = picks.takeIf { it.key != null && it.key == expectedPicksKey() }
    return Needs(
        metric = activeMetric,
        rowIds = rowIds,
        period = rowPeriod,
        currency = currency.code,
        rowSparklines = settings.sparklinesEnabled &&
            tab != Tab.Wallet && activeMetric.showsSparkline,
        pickSparklines = shownPicks?.coins.orEmpty().map {
            it.id to pickPeriod(shownPicks?.key?.pick ?: PickKind.PCash, settings.period)
        },
        refreshToken = picksToken,
    )
}

/**
 * Lazy per-row requests: sparklines, 24 h range, rank journal and the 7/30 d volume, at most
 * [RequestLimiter.MAX_CONCURRENT] at a time. Every need goes to the repositories, whose caches decide what costs a
 * request; a failure keeps the shown value, or is a gap where nothing is known.
 */
internal class RowDataRequests(
    private val scope: CoroutineScope,
    private val places: PlaceMarketsRepository,
    private val extras: MarketExtrasRepository,
    private val model: MutableStateFlow<HomeModel>,
) {
    private val logger = Logger.withTag("RowDataRequests")
    private val limiter = RequestLimiter()
    private val inFlight = mutableMapOf<Any, Job>()

    fun cancelPending() {
        inFlight.values.forEach { it.cancel() }
        inFlight.clear()
    }

    fun fulfil(needs: Needs) {
        if (needs.rowSparklines) needs.rowIds.forEach { requestSparkline(SparkKey(it, needs.period)) }
        needs.pickSparklines.forEach { (id, period) -> requestSparkline(SparkKey(id, period)) }
        when (needs.metric) {
            MarketMetric.Volume7d, MarketMetric.Volume30d -> {
                requestRate()
                requestVolumes()
            }
            MarketMetric.High24h, MarketMetric.Low24h -> {
                requestRate()
                needs.rowIds.forEach(::requestDayRange)
            }
            else -> Unit
        }
        rankKeys(needs).forEach(::requestRankJournal)
    }

    private fun once(key: Any, block: suspend () -> Unit) {
        if (inFlight[key]?.isActive == true) return
        inFlight[key] = scope.launch { block() }
    }

    /** A failure is stored as a gap only where nothing is known yet; an equal answer leaves the model as it is. */
    private fun <T> load(
        key: Any,
        isKnown: (HomeModel) -> Boolean,
        fetch: suspend () -> T,
        store: HomeModel.(T?) -> HomeModel,
    ) {
        once(key) {
            val fetched = logger.attempt("Per-row request failed") { limiter.run(fetch) }
            model.update { m -> if (fetched.isFailure && isKnown(m)) m else m.store(fetched.getOrNull()) }
        }
    }

    private fun requestSparkline(key: SparkKey) = load(
        key, { key in it.sparklines },
        { places.priceSeries(key.id, key.period).map { it.value }.filter { it > 0 } },
    ) { copy(sparklines = sparklines + (key to it?.takeIf { series -> series.size > 1 })) }

    private fun requestRate() {
        val code = model.value.currency.code
        load("rate:$code", { it.lazy.rate != null }, { extras.usdRate(code) }) {
            if (currency.code != code) this else copy(lazy = lazy.copy(rate = Settled(it)))
        }
    }

    private fun requestVolumes() =
        load("volumes", { it.lazy.volumes != null }, { extras.cexVolumes() }) {
            copy(lazy = lazy.copy(volumes = it.orEmpty()))
        }

    private fun requestDayRange(id: String) =
        load("range:$id", { id in it.lazy.dayRanges }, { extras.dayRange(id) }) {
            copy(lazy = lazy.copy(dayRanges = lazy.dayRanges + (id to it)))
        }

    private fun rankKeys(needs: Needs): List<RankKey> {
        val window = needs.metric.rankWindow ?: return emptyList()
        return needs.rowIds.map { RankKey(it, window) }
    }

    private fun requestRankJournal(key: RankKey) =
        load(key, { key in it.lazy.rankJournals }, { extras.rankJournal(key.id, key.window) }) {
            copy(lazy = lazy.copy(rankJournals = lazy.rankJournals + (key to it)))
        }

    private val MarketMetric.rankWindow
        get() = when (this) {
            MarketMetric.RankChange24h -> RankChangeWindow.Day
            MarketMetric.RankChange30d -> RankChangeWindow.Month
            else -> null
        }
}
