package cash.p.terminal.modules.market.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.p.terminal.modules.market.data.attempt
import cash.p.terminal.modules.market.settings.MarketHomeSettings
import cash.p.terminal.modules.market.settings.maxPeriodAvailable
import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.network.pirate.domain.market.MarketCoin
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.entities.Currency
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MarketPickState(
    val pick: PickKind,
    val period: ChartPeriod,
    val rankLimit: RankLimit,
    val maxPeriodAvailable: Boolean,
    val items: List<PickItem>,
    /** Error keeps the portions that are already loaded. */
    val status: LoadStatus,
    /** How many coins "show more" asks for; 0 when the pick is shown to its end. */
    val nextPortion: Int = 0,
    val isLoadingMore: Boolean = false,
)

/** The full pick ("All N"): the same rules as the strip, but the whole list. */
@OptIn(ExperimentalCoroutinesApi::class)
class MarketPickViewModel(
    private val pick: PickKind,
    initialRankLimit: RankLimit,
    private val source: MarketPicksSource,
    private val settings: MarketHomeSettings,
    private val currencyManager: CurrencyManager,
    formatter: IAppNumberFormatter,
) : ViewModel() {

    private data class Request(val period: ChartPeriod, val rankLimit: RankLimit, val currency: Currency)

    /** A request value can come back (DAY -> WEEK -> DAY): data of its former visit is not shown nor extended. */
    private data class Visit(val request: Request, val number: Int)

    private data class Loaded(
        val visit: Visit,
        val coins: List<MarketCoin> = emptyList(),
        val page: Int = 0,
        val nextSize: Int = 0,
        val status: LoadStatus = LoadStatus.Content,
        val isLoadingMore: Boolean = false,
    ) {
        fun withPortion(portion: Result<PickPortion>): Loaded = portion.fold(
            {
                copy(
                    coins = (coins + it.coins).distinctBy(MarketCoin::id), page = it.page, nextSize = it.nextSize,
                    status = LoadStatus.Content, isLoadingMore = false,
                )
            },
            { copy(status = LoadStatus.Error, isLoadingMore = false) },
        )
    }

    private val logger = Logger.withTag("MarketPickViewModel")
    private val projector = MarketHomeProjector(MarketCellFactory(formatter), formatter)
    private val visit = MutableStateFlow(
        Visit(Request(settings.values.value.period, initialRankLimit, currencyManager.baseCurrency), 0)
    )
    private val loaded = MutableStateFlow<Loaded?>(null)

    val uiState: StateFlow<MarketPickState> = combine(visit, loaded, settings.values) { v, l, s ->
        val own = l?.takeIf { it.visit == v }
        val r = v.request
        MarketPickState(
            pick = pick,
            period = r.period,
            rankLimit = r.rankLimit,
            maxPeriodAvailable = maxPeriodAvailable(pick.isMover, s.coinsSorting),
            items = own?.coins.orEmpty().map { coin ->
                projector.pickItem(coin, pick, r.period, r.currency) { null }
            },
            status = own?.status ?: LoadStatus.Loading,
            nextPortion = own?.nextSize ?: 0,
            isLoadingMore = own?.isLoadingMore == true,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, initialState())

    init {
        viewModelScope.launch {
            visit.flatMapLatest { v -> flow { emit(Loaded(v).withPortion(load(v.request, page = 1))) } }
                .collect { first -> if (first.visit == visit.value) loaded.value = first }
        }
        viewModelScope.launch {
            settings.values.collect { values -> changeRequest { it.copy(period = values.period) } }
        }
        viewModelScope.launch {
            currencyManager.baseCurrencyUpdatedFlow.collect {
                changeRequest { it.copy(currency = currencyManager.baseCurrency) }
            }
        }
    }

    fun onSelectPeriod(period: ChartPeriod) {
        if (period == ChartPeriod.MAX && !uiState.value.maxPeriodAvailable) return
        settings.setPeriod(period)
    }

    fun onSelectRankLimit(limit: RankLimit) = changeRequest { it.copy(rankLimit = limit) }

    fun onShowMore() {
        val current = loaded.value?.takeIf { it.visit == visit.value } ?: return
        if (current.nextSize == 0 || current.isLoadingMore) return
        loaded.value = current.copy(status = LoadStatus.Content, isLoadingMore = true)
        viewModelScope.launch {
            val portion = load(current.visit.request, current.page + 1)
            loaded.update { now ->
                if (now != null && now.visit == current.visit && now.page == current.page) {
                    now.withPortion(portion)
                } else {
                    now
                }
            }
        }
    }

    /** Repeats what failed: the next portion when something is already shown, otherwise the first one. */
    fun onRetry() {
        if (uiState.value.items.isNotEmpty()) onShowMore() else visit.update { it.copy(number = it.number + 1) }
    }

    private fun changeRequest(change: (Request) -> Request) = visit.update {
        val next = change(it.request)
        if (next == it.request) it else Visit(next, it.number + 1)
    }

    private suspend fun load(r: Request, page: Int): Result<PickPortion> = logger.attempt("Pick request failed") {
        source.load(pick, r.currency.code.lowercase(), r.period, r.rankLimit, preview = false, page = page)
    }

    private fun initialState() = MarketPickState(
        pick, visit.value.request.period, visit.value.request.rankLimit,
        maxPeriodAvailable(pick.isMover, settings.values.value.coinsSorting), emptyList(), LoadStatus.Loading,
    )
}
