package cash.p.terminal.modules.market.home

import cash.p.terminal.modules.market.MarketModule.Tab
import cash.p.terminal.modules.market.data.MarketHoldings
import cash.p.terminal.modules.market.settings.MarketListSettings
import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.network.pirate.domain.market.CoinsSort
import cash.p.terminal.network.pirate.domain.market.MarketCoin
import io.horizontalsystems.core.entities.Currency
import kotlin.time.Instant

/** What a list was loaded for. A result that carries another key than the current one is dropped. */
internal sealed interface ListKey {
    val currency: String

    data class Coins(
        override val currency: String,
        val sort: CoinsSort,
        val query: String,
        val pageSize: Int,
        val token: Int,
    ) : ListKey

    /** Favourites or wallet coins, loaded whole by id. */
    data class ByIds(val tab: Tab, override val currency: String, val ids: List<String>, val token: Int) : ListKey
}

internal data class PicksKey(
    val pick: PickKind,
    val currency: String,
    /** Only the movers depend on the period and the rank limit. */
    val period: ChartPeriod?,
    val rankLimit: RankLimit?,
    val token: Int,
)

/** Each list is kept on its own, so a search or another tab never overwrites what the user has loaded. */
internal enum class ListSlot { Coins, Watchlist, Wallet, Search }

internal data class ListModel(
    val key: ListKey? = null,
    val entries: List<MarketEntry> = emptyList(),
    val status: LoadStatus = LoadStatus.Loading,
    val page: Int = 0,
    val totalCount: Int = 0,
    val isLoadingMore: Boolean = false,
    /** Tells a failed next page from a failed (re)load: they are retried differently. */
    val isMoreFailed: Boolean = false,
    val answeredAt: Instant? = null,
    /** A quiet reload is asked for: the rows stay as they are until its answer. */
    val isRefreshing: Boolean = false,
) {
    /** One portion is cheap to ask for again when its tab is opened; longer lists wait for a refresh. */
    fun reloadsOnReturn() = key !is ListKey.Coins || page <= 1

    /** A quiet reload never takes the rows away: not when it fails, nor the portions loaded while it ran. */
    fun answeredWith(answer: Result<ListModel>, at: Instant): ListModel {
        val isQuiet = status != LoadStatus.Loading
        return answer.fold(
            { (if (isQuiet && page > 1) this else it).copy(answeredAt = at, isRefreshing = false) },
            { copy(status = if (isQuiet) status else LoadStatus.Error, isRefreshing = false) },
        )
    }
}

internal data class PicksModel(
    val key: PicksKey? = null,
    val coins: List<MarketCoin> = emptyList(),
    val status: LoadStatus = LoadStatus.Loading,
    val answeredAt: Instant? = null,
    /** A quiet refresh is asked for: the cards stay as they are until its answer. */
    val isRefreshing: Boolean = false,
)

internal data class SparkKey(val id: String, val period: ChartPeriod)

internal data class HomeModel(
    val settings: MarketListSettings,
    val currency: Currency,
    val tab: Tab,
    val pick: PickKind = PickKind.PCash,
    val rankLimit: RankLimit = RankLimit.Top1000,
    val activeMetricIndex: Int = 0,
    /** What the user typed; `null` while the search is closed. */
    val typedQuery: String? = null,
    val searchResets: Int = 0,
    /** The part of the query the lists follow (the server one is delayed). */
    val appliedQuery: String = "",
    val picksToken: Int = 0,
    val picks: PicksModel = PicksModel(),
    val lists: Map<ListSlot, ListModel> = emptyMap(),
    /** A new token makes a new key, so the same list is asked for again. */
    val listTokens: Map<ListSlot, Int> = emptyMap(),
    val favorites: Set<String> = emptySet(),
    val holdings: MarketHoldings? = null,
    /** Currency of [holdings]: after a switch, or offline, it can lag behind [currency]. */
    val holdingsCurrency: Currency = currency,
    val lazy: LazyData = LazyData(),
    val sparklines: Map<SparkKey, List<Double>?> = emptyMap(),
    val visibleIds: List<String> = emptyList(),
) {
    val currencyCode: String get() = currency.code.lowercase()

    /** The server search has a list of its own; the watchlist and the wallet are filtered locally. */
    val activeSlot: ListSlot
        get() = when (tab) {
            Tab.Coins -> if (appliedQuery.isBlank()) ListSlot.Coins else ListSlot.Search
            Tab.Watchlist -> ListSlot.Watchlist
            Tab.Wallet -> ListSlot.Wallet
        }

    val list: ListModel get() = lists[activeSlot] ?: ListModel()

    fun withList(slot: ListSlot, list: ListModel) = copy(lists = lists + (slot to list))

    val listToken: Int get() = listTokens[activeSlot] ?: 0

    fun withNextListToken() = withNextToken(activeSlot)

    fun withNextPicksToken() = copy(picksToken = picksToken + 1)

    /** The next search is new data: a new token keeps its key from equalling the one already asked for. */
    fun withoutSearch() =
        copy(typedQuery = null, appliedQuery = "", lists = lists - ListSlot.Search).withNextToken(ListSlot.Search)

    private fun withNextToken(slot: ListSlot) = copy(listTokens = listTokens + (slot to (listTokens[slot] ?: 0) + 1))

    /** The pick that actually shows: the strip is hidden when the collections are off. */
    val activePick: PickKind get() = if (settings.collectionsEnabled) pick else PickKind.PCash

    val activeMetric get() = settings.metrics[activeMetricIndex.mod(settings.metrics.size)]

    /** Wallet rows show the balance instead of the metric, so the metric does not set their period. */
    val rowPeriod: ChartPeriod
        get() = if (tab == Tab.Wallet) settings.period else activeMetric.chartPeriod(settings.period)
}

internal fun HomeModel.expectedPicksKey(): PicksKey? {
    if (!settings.collectionsEnabled) return null
    val mover = pick.isMover
    return PicksKey(pick, currencyCode, settings.period.takeIf { mover }, rankLimit.takeIf { mover }, picksToken)
}

/** `null` while the wallet coins are unknown: no ids are not the same as none. */
internal fun HomeModel.expectedListKey(): ListKey? = when (tab) {
    Tab.Coins -> ListKey.Coins(
        currency = currencyCode,
        sort = settings.coinsSorting.toCoinsSort(settings.period),
        query = appliedQuery.trim(),
        pageSize = settings.pageSize,
        token = listToken,
    )
    Tab.Watchlist -> ListKey.ByIds(tab, currencyCode, favorites.sorted(), listToken)
    Tab.Wallet -> holdings?.takeUnless { it.isLoading }?.let { h ->
        ListKey.ByIds(tab, currencyCode, h.items.filterNot { it.isCustom }.map { it.coinUid }.sorted(), listToken)
    }
}

/** Same data source: a refresh or a change of the ids alone does not make the loaded rows foreign. */
internal fun ListKey.isSameSourceAs(other: ListKey?): Boolean = when (this) {
    is ListKey.Coins -> isCoveredBy(other)
    is ListKey.ByIds -> other is ListKey.ByIds && other.tab == tab && other.currency == currency
}

/** Every row of this key is already loaded under [other]: the same rows again, or some of them (a removed id). */
internal fun ListKey.isCoveredBy(other: ListKey?): Boolean = when (this) {
    is ListKey.Coins -> other is ListKey.Coins && copy(token = other.token) == other
    is ListKey.ByIds -> other is ListKey.ByIds && copy(token = other.token, ids = other.ids) == other &&
        other.ids.containsAll(ids)
}
