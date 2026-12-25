package cash.p.terminal.modules.market.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.p.terminal.modules.market.MarketModule.Tab
import cash.p.terminal.modules.market.data.MarketExtrasRepository
import cash.p.terminal.modules.market.data.MarketWalletHoldings
import cash.p.terminal.modules.market.data.attempt
import cash.p.terminal.modules.market.data.currency
import cash.p.terminal.modules.market.settings.MarketHomeSettings
import cash.p.terminal.modules.market.settings.MarketListSettings
import cash.p.terminal.modules.market.settings.MarketMetric
import cash.p.terminal.modules.market.settings.maxPeriodAvailable
import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.network.pirate.domain.market.CoinsPage
import cash.p.terminal.network.pirate.domain.market.CoinsQuery
import cash.p.terminal.network.pirate.domain.market.MarketCoin
import cash.p.terminal.network.pirate.domain.repository.PlaceMarketsRepository
import cash.p.terminal.wallet.favorites.MarketFavoritesManager
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.IAppNumberFormatter
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

private const val SEARCH_DEBOUNCE_MS = 300L
private val LIST_TTL = 1.minutes
private const val REQUEST_FAILED = "Markets request failed"

private class PicksResult(val key: PicksKey, val coins: Result<List<MarketCoin>>)

private class ListResult(val key: ListKey, val list: Result<ListModel>)

@OptIn(ExperimentalCoroutinesApi::class)
class MarketHomeViewModel(
    private val places: PlaceMarketsRepository,
    extras: MarketExtrasRepository,
    private val settings: MarketHomeSettings,
    private val favoritesManager: MarketFavoritesManager,
    private val walletHoldings: MarketWalletHoldings,
    private val catalogue: FavoritesCatalogue,
    private val currencyManager: CurrencyManager,
    formatter: IAppNumberFormatter,
    dispatcherProvider: DispatcherProvider,
    private val clock: Clock = Clock.System,
) : ViewModel() {

    private val logger = Logger.withTag("MarketHomeViewModel")
    private val picksSource = MarketPicksSource(places)
    private val projector = MarketHomeProjector(MarketCellFactory(formatter), formatter, clock)
    private val model = MutableStateFlow(
        HomeModel(
            settings = settings.values.value,
            currency = currencyManager.baseCurrency,
            tab = settings.initialTab(),
        )
    )
    private val rowData = RowDataRequests(viewModelScope, places, extras, model)
    private val picksKey = MutableStateFlow<PicksKey?>(null)
    private val listKey = MutableStateFlow<ListKey?>(null)
    private var queryJob: Job? = null
    private var moreJob: Job? = null

    /** The visible rows only decide what is asked for, so reporting them does not rebuild the list. */
    val uiState: StateFlow<MarketHomeState> = model
        .map { it.copy(visibleIds = emptyList()) }
        .distinctUntilChanged()
        .map(projector::project)
        .flowOn(dispatcherProvider.default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, projector.project(model.value))

    init {
        collectPicks()
        collectList()
        collectSettings()
        collectFavorites()
        collectWalletCoins()
        collectHoldings()
        collectCurrency()
        collectNeeds()
        rebuildKeys()
    }

    /** The list of the tab shows as it was left; a short one is quietly asked for again. The search stays open. */
    fun onSelectTab(tab: Tab) {
        if (tab == model.value.tab) return
        settings.saveTab(tab)
        queryJob?.cancel()
        model.update {
            // A query still waiting out the typing pause applies at once.
            val switched = it.copy(tab = tab, visibleIds = emptyList(), appliedQuery = it.typedQuery.orEmpty())
            if (switched.list.reloadsOnReturn()) switched.withNextListToken() else switched
        }
        rebuildKeys()
    }

    /** Back on the screen, a stale list of one portion and stale picks are quietly asked for again. */
    fun onResume() {
        val m = model.value
        val asksList = asksAgain(m.list)
        val asksPicks = m.picks.key != null && isDue(m.picks.status, m.picks.isRefreshing, m.picks.answeredAt)
        if (!asksList && !asksPicks) return
        reload(isUserReload = false) {
            val picked = if (asksPicks) it.withNextPicksToken() else it
            if (asksList) picked.withNextListToken() else picked
        }
    }

    /** A list of one portion that is stale or failed is asked for again when it shows up. */
    private fun asksAgain(list: ListModel): Boolean =
        // A new first page would cut off the portion being added.
        !list.isLoadingMore && list.reloadsOnReturn() && isDue(list.status, list.isRefreshing, list.answeredAt)

    /** Stale and not being asked for already: a new request would cut the running one off. */
    private fun isDue(status: LoadStatus, isRefreshing: Boolean, answeredAt: Instant?): Boolean {
        val isFresh = answeredAt?.let { clock.now() - it <= LIST_TTL } == true
        return status != LoadStatus.Loading && !isRefreshing && !isFresh
    }

    fun onSelectPick(pick: PickKind) {
        if (pick.isMover && settings.values.value.period == ChartPeriod.MAX) settings.setPeriod(ChartPeriod.DAY)
        model.update { it.copy(pick = pick) }
        rebuildKeys()
    }

    fun onSelectRankLimit(limit: RankLimit) {
        model.update { it.copy(rankLimit = limit) }
        rebuildKeys()
    }

    fun onSelectPeriod(period: ChartPeriod) {
        val isMover = model.value.activePick.isMover
        val maxAllowed = maxPeriodAvailable(isMover, settings.values.value.coinsSorting)
        if (period == ChartPeriod.MAX && !maxAllowed) return
        settings.setPeriod(period)
    }

    fun onSelectSorting(choice: SortChoice) = settings.setCoinsSorting(choice.toSortingField())

    fun onSelectMetric(metric: MarketMetric) {
        val index = model.value.settings.metrics.indexOf(metric)
        if (index >= 0) model.update { it.copy(activeMetricIndex = index) }
    }

    /** `null` closes the search, an empty string opens it; the server search starts after a pause in typing. */
    /** [isReset]: the query is set from outside the search field, which then shows it instead of its own text. */
    fun onSearchQueryChange(query: String?, isReset: Boolean = false) {
        queryJob?.cancel()
        val wasSearching = model.value.activeSlot == ListSlot.Search
        model.update {
            when {
                query == null -> it.withoutSearch()
                isReset -> it.copy(typedQuery = query, searchResets = it.searchResets + 1)
                else -> it.copy(typedQuery = query)
            }
        }
        if (query != null && model.value.tab == Tab.Coins && query.isNotEmpty()) {
            queryJob = viewModelScope.launch {
                delay(SEARCH_DEBOUNCE_MS)
                applyQuery(query)
            }
        } else {
            applyQuery(query.orEmpty(), wasSearching)
        }
    }

    fun onVisibleRows(ids: List<String>) = model.update { it.copy(visibleIds = ids) }

    fun onToggleFavorite(id: String) {
        viewModelScope.launch {
            if (id in model.value.favorites) favoritesManager.remove(id) else favoritesManager.add(id)
        }
    }

    fun onShowMore() {
        val list = model.value.list
        val key = list.key as? ListKey.Coins ?: return
        val hasMore = list.page * key.pageSize < list.totalCount
        if (list.status == LoadStatus.Content && !list.isLoadingMore && hasMore) loadNextPage(key, list.page)
    }

    /** Repeats what failed: the next portion or the whole list. */
    fun onRetry() {
        val list = model.value.list
        val key = list.key as? ListKey.Coins
        if (key != null && list.isMoreFailed) {
            loadNextPage(key, list.page)
        } else {
            reload(isUserReload = true, HomeModel::withNextListToken)
        }
    }

    /**
     * Reloads the picks and the list, and forgets the per-row data; the old rows stay until the new ones come, and
     * so do the rank journals, renewed after the list answer.
     */
    fun onRefresh() {
        rowData.cancelPending()
        reload(isUserReload = true) {
            val lazy = LazyData(rankJournals = it.lazy.rankJournals)
            it.copy(lazy = lazy, sparklines = emptyMap()).withNextPicksToken().withNextListToken()
        }
    }

    private fun reload(isUserReload: Boolean, change: (HomeModel) -> HomeModel) {
        model.update(change)
        rebuildKeys(isUserReload)
    }

    private fun applyQuery(query: String, wasSearching: Boolean = false) {
        model.update {
            val applied = it.copy(appliedQuery = query)
            // The coins list shown again after the search follows the rule of a return.
            val isBack = wasSearching && applied.activeSlot != ListSlot.Search
            if (isBack && asksAgain(applied.list)) applied.withNextListToken() else applied
        }
        rebuildKeys()
    }

    // region keys

    private fun rebuildKeys(isUserReload: Boolean = false) {
        applyPicksKey(isUserReload)
        applyListKey(isUserReload)
    }

    /** A quiet refresh keeps the cards as they are until the answer. */
    private fun applyPicksKey(isUserReload: Boolean) {
        val old = model.value.picks
        val key = model.value.expectedPicksKey()
        if (key == old.key) return
        val isRefresh = key != null && key.copy(token = old.key?.token ?: key.token) == old.key
        model.update {
            val status = if (isUserReload) LoadStatus.Loading else old.status
            val picks = if (isRefresh) old.copy(key = key, status = status, isRefreshing = true) else PicksModel(key)
            it.copy(picks = picks)
        }
        picksKey.value = key
    }

    /** Only a repeat the user did not ask for keeps the rows as they are; new ids or a user reload show loading. */
    private fun applyListKey(isUserReload: Boolean) {
        val m = model.value
        val old = m.list
        val new = m.expectedListKey() ?: return
        if (old.key == new) {
            // Another list may have cut its request off.
            if (old.status == LoadStatus.Loading || old.isRefreshing) requestFirstPage(new)
            return
        }
        val isForeign = !new.isSameSourceAs(old.key)
        val next = when {
            isForeign -> ListModel(key = new)
            isUserReload || old.status == LoadStatus.Loading || !new.isCoveredBy(old.key) ->
                old.copy(key = new, status = LoadStatus.Loading, isMoreFailed = false)
            else -> old.copy(key = new, isRefreshing = true)
        }
        model.update {
            it.withList(m.activeSlot, next).copy(visibleIds = if (isForeign) emptyList() else it.visibleIds)
        }
        requestFirstPage(new)
    }

    private fun requestFirstPage(key: ListKey) {
        cancelMore()
        listKey.value = key
    }

    /** The cancelled request cannot clear its own flag. */
    private fun cancelMore() {
        moreJob?.cancel()
        model.update { m -> m.copy(lists = m.lists.mapValues { it.value.copy(isLoadingMore = false) }) }
    }

    // endregion

    // region loading

    private fun collectPicks() {
        viewModelScope.launch {
            picksKey.flatMapLatest { key ->
                if (key == null) emptyFlow() else flow {
                    emit(PicksResult(key, logger.attempt(REQUEST_FAILED) { loadPicks(key) }))
                }
            }.collect { result ->
                model.update { m ->
                    if (m.picks.key != result.key) return@update m
                    val isQuiet = m.picks.status == LoadStatus.Content
                    val picks = result.coins.fold(
                        { PicksModel(result.key, it, LoadStatus.Content, clock.now()) },
                        {
                            val status = if (isQuiet) m.picks.status else LoadStatus.Error
                            m.picks.copy(status = status, isRefreshing = false)
                        },
                    )
                    m.copy(picks = picks)
                }
            }
        }
    }

    private suspend fun loadPicks(key: PicksKey) = picksSource.load(
        kind = key.pick,
        currency = key.currency,
        period = key.period ?: ChartPeriod.DAY,
        rankLimit = key.rankLimit ?: RankLimit.All,
        preview = true,
    ).coins

    private fun collectList() {
        viewModelScope.launch {
            listKey.flatMapLatest { key ->
                if (key == null) emptyFlow() else flow {
                    emit(ListResult(key, logger.attempt(REQUEST_FAILED) { loadFirst(key) }))
                }
            }.collect { result ->
                model.update { m ->
                    val slot = m.lists.entries.firstOrNull { it.value.key == result.key }?.key ?: return@update m
                    m.withList(slot, m.lists.getValue(slot).answeredWith(result.list, clock.now()))
                }
                rowData.fulfil(model.value.needs())
            }
        }
    }

    private suspend fun loadFirst(key: ListKey): ListModel = when (key) {
        is ListKey.Coins -> places.coins(key.query(page = 1)).let {
            val entries = it.coins.map(MarketEntry::of).distinctBy(MarketEntry::id)
            ListModel(key, entries, LoadStatus.Content, 1, it.totalCount)
        }
        is ListKey.ByIds -> loadByIds(key)
    }

    private suspend fun loadByIds(key: ListKey.ByIds): ListModel {
        val coins = if (key.ids.isEmpty()) {
            emptyList()
        } else {
            places.coinsByIds(key.ids, key.currency).inOrderOf(key.ids) { it.id }
        }
        val known = coins.map(MarketEntry::of)
        val unknown = if (key.tab == Tab.Watchlist) {
            catalogue.entries(key.ids.toSet() - known.map { it.id }.toSet())
        } else {
            emptyList()
        }
        return ListModel(key, known + unknown, LoadStatus.Content, 1, known.size + unknown.size)
    }

    private fun loadNextPage(key: ListKey.Coins, page: Int) {
        val slot = model.value.activeSlot
        fun updatePage(change: (ListModel) -> ListModel) = model.update { m ->
            val list = m.lists[slot]?.takeIf { it.key == key && it.page == page } ?: return@update m
            m.withList(slot, change(list))
        }
        cancelMore()
        moreJob = viewModelScope.launch {
            updatePage { it.copy(isLoadingMore = true) }
            val result = logger.attempt(REQUEST_FAILED) { places.coins(key.query(page + 1)) }
            updatePage { list ->
                result.fold(
                    { list.withNextPage(it) },
                    { list.copy(isLoadingMore = false, isMoreFailed = true, status = LoadStatus.Error) },
                )
            }
        }
    }

    private fun ListModel.withNextPage(next: CoinsPage) = copy(
        entries = (entries + next.coins.map(MarketEntry::of)).distinctBy(MarketEntry::id),
        page = page + 1,
        totalCount = next.totalCount,
        isLoadingMore = false,
        isMoreFailed = false,
        status = LoadStatus.Content,
    )

    private fun ListKey.Coins.query(page: Int) = CoinsQuery(
        currency = currency,
        page = page,
        perPage = pageSize,
        sort = sort,
        name = query.takeIf { it.isNotEmpty() },
    )

    // endregion

    // region inputs

    private fun collectSettings() {
        viewModelScope.launch {
            settings.values.collect { values ->
                // Switching the collections back on can bring a mover pick to a period it cannot be sorted by.
                if (values.period == ChartPeriod.MAX && model.value.copy(settings = values).activePick.isMover) {
                    settings.setPeriod(ChartPeriod.DAY)
                } else {
                    applySettings(values)
                }
            }
        }
    }

    private fun applySettings(values: MarketListSettings) {
        model.update {
            val isSetApplied = values.metricsRevision != it.settings.metricsRevision
            it.copy(settings = values, activeMetricIndex = if (isSetApplied) 0 else it.activeMetricIndex)
        }
        rebuildKeys()
    }

    private fun collectFavorites() {
        viewModelScope.launch {
            favoritesManager.favoriteCoinUids.collect { ids ->
                model.update { it.copy(favorites = ids) }
                rebuildKeys()
            }
        }
    }

    private fun collectWalletCoins() {
        viewModelScope.launch {
            catalogue.walletCoinUids.drop(1).collect {
                if (model.value.hasFavoritesUnknownToPlace()) reload(isUserReload = false, HomeModel::withNextListToken)
            }
        }
    }

    private fun HomeModel.hasFavoritesUnknownToPlace() =
        tab == Tab.Watchlist && list.entries.count { it.coin != null } < favorites.size

    /**
     * One subscription of the balance service per ViewModel, and only while the wallet tab needs it. Leaving the tab
     * drops the balances: they may be hidden or changed before the next visit.
     */
    private fun collectHoldings() {
        viewModelScope.launch {
            model.map { it.tab == Tab.Wallet }.distinctUntilChanged()
                .flatMapLatest { needed -> if (needed) walletHoldings.observe() else flowOf(null) }
                .collect { holdings ->
                    model.update {
                        it.copy(
                            holdings = holdings,
                            holdingsCurrency = holdings?.currency(currencyManager) ?: it.currency,
                        )
                    }
                    rebuildKeys()
                }
        }
    }

    private fun collectCurrency() {
        viewModelScope.launch {
            currencyManager.baseCurrencyUpdatedFlow.collect {
                model.update { it.copy(currency = currencyManager.baseCurrency, lazy = it.lazy.copy(rate = null)) }
                rebuildKeys()
            }
        }
    }

    // endregion

    private fun collectNeeds() {
        viewModelScope.launch {
            model.map(HomeModel::needs).distinctUntilChanged().collect(rowData::fulfil)
        }
    }
}
