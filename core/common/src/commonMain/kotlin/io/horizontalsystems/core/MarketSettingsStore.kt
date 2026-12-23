package io.horizontalsystems.core

import kotlinx.coroutines.flow.StateFlow

/** Market screen preferences as strings and primitives; enum conversion is up to the market code. */
interface MarketSettingsStore {
    var marketFavoritesPeriod: String?
    var chartIndicatorsEnabled: Boolean
    var marketsTabEnabled: Boolean
    val marketsTabEnabledFlow: StateFlow<Boolean>
    var launchPage: String?
    var currentMarketTab: String?
    var marketCollectionsEnabled: Boolean
    var marketSparklinesEnabled: Boolean
    var marketPageSize: Int
    var marketMetricsPreset: String?
    var marketCustomMetrics: List<String>
    var marketPeriod: String?
    var marketCoinsSorting: String?
}
