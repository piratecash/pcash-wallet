package cash.p.terminal.modules.market.settings

import cash.p.terminal.entities.LaunchPage
import cash.p.terminal.modules.market.MarketModule.Tab
import cash.p.terminal.modules.market.SortingField
import cash.p.terminal.modules.market.TimeDuration
import cash.p.terminal.modules.market.favorites.MarketFavoritesMenuService
import cash.p.terminal.network.data.entity.ChartPeriod
import io.horizontalsystems.core.MarketSettingsStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class MarketListSettings(
    val collectionsEnabled: Boolean = true,
    val sparklinesEnabled: Boolean = true,
    val pageSize: Int = DEFAULT_PAGE_SIZE,
    val preset: MetricsPreset = MetricsPreset.Classic,
    val customMetrics: List<MarketMetric> = emptyList(),
    val period: ChartPeriod = ChartPeriod.DAY,
    val coinsSorting: SortingField = SortingField.HighestCap,
    /** Grows with every applied draft, an unchanged one included. Not stored. */
    val metricsRevision: Int = 0,
) {
    val draft: MetricsDraft get() = MetricsDraft(pageSize, preset, customMetrics)

    val metrics: List<MarketMetric> get() = draft.metrics
}

val SortingField.sortsByChange: Boolean
    get() = this == SortingField.TopGainers || this == SortingField.TopLosers

/** The server answers 400 to a sort by the change over the whole time, so "max" is not offered with it. */
fun maxPeriodAvailable(isMoverPick: Boolean, sorting: SortingField) = !isMoverPick && !sorting.sortsByChange

/** One source of truth for the markets list settings, shared by the screen and its sheets. */
class MarketHomeSettings(
    private val store: MarketSettingsStore,
    private val favorites: MarketFavoritesMenuService,
) {
    private var metricsRevision = 0
    private val _values = MutableStateFlow(read())
    val values: StateFlow<MarketListSettings> = _values

    /** The launch screen "Watchlist" opens the watchlist; a saved name of a removed tab opens all coins. */
    fun initialTab(): Tab = when (LaunchPage.fromString(store.launchPage)) {
        LaunchPage.Watchlist -> Tab.Watchlist
        else -> Tab.fromString(store.currentMarketTab) ?: Tab.Coins
    }

    fun saveTab(tab: Tab) {
        store.currentMarketTab = tab.name
    }

    fun setCollectionsEnabled(enabled: Boolean) = write { store.marketCollectionsEnabled = enabled }

    fun setSparklinesEnabled(enabled: Boolean) = write { store.marketSparklinesEnabled = enabled }

    fun setCoinsSorting(sorting: SortingField) {
        if (values.value.period == ChartPeriod.MAX && sorting.sortsByChange) setPeriod(ChartPeriod.DAY)
        write { favorites.sorting = sorting }
    }

    /** The widget knows only 24 h, 7 d and 1 mo, so only these are passed to it. */
    fun setPeriod(period: ChartPeriod) = write {
        store.marketPeriod = period.name
        period.toTimeDuration()?.let { favorites.timeDuration = it }
    }

    fun apply(draft: MetricsDraft) = write {
        store.marketPageSize = draft.pageSize
        store.marketMetricsPreset = draft.preset.name
        store.marketCustomMetrics = draft.custom.map { it.name }
        metricsRevision++
    }

    /** After the store was cleared under it. */
    fun reload() {
        _values.value = read()
    }

    private fun write(change: () -> Unit) {
        change()
        reload()
    }

    private fun read(): MarketListSettings {
        val sorting = favorites.sorting
        val period = ChartPeriod.entries.firstOrNull { it.name == store.marketPeriod }
            ?: favorites.timeDuration.toChartPeriod()
        val custom = store.marketCustomMetrics.mapNotNull { name ->
            MarketMetric.entries.firstOrNull { it.name == name }
        }
        val preset = MetricsPreset.entries.firstOrNull { it.name == store.marketMetricsPreset }
            ?.takeUnless { it == MetricsPreset.Custom && custom.isEmpty() }
            ?: MetricsPreset.Classic
        return MarketListSettings(
            collectionsEnabled = store.marketCollectionsEnabled,
            sparklinesEnabled = store.marketSparklinesEnabled,
            pageSize = store.marketPageSize.takeIf { it in PAGE_SIZES } ?: DEFAULT_PAGE_SIZE,
            preset = preset,
            customMetrics = custom,
            period = if (period == ChartPeriod.MAX && sorting.sortsByChange) ChartPeriod.DAY else period,
            coinsSorting = sorting,
            metricsRevision = metricsRevision,
        )
    }

    private fun ChartPeriod.toTimeDuration() = when (this) {
        ChartPeriod.DAY -> TimeDuration.OneDay
        ChartPeriod.WEEK -> TimeDuration.SevenDay
        ChartPeriod.MONTH -> TimeDuration.ThirtyDay
        else -> null
    }

    private fun TimeDuration.toChartPeriod() = when (this) {
        TimeDuration.OneDay -> ChartPeriod.DAY
        TimeDuration.SevenDay -> ChartPeriod.WEEK
        TimeDuration.ThirtyDay -> ChartPeriod.MONTH
    }
}
