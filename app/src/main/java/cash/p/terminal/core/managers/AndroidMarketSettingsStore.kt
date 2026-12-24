package cash.p.terminal.core.managers

import cash.p.terminal.core.ILocalStorage
import cash.p.terminal.core.IMarketStorage
import cash.p.terminal.entities.LaunchPage
import cash.p.terminal.modules.market.MarketModule
import cash.p.terminal.modules.market.TimeDuration
import io.horizontalsystems.core.MarketSettingsStore
import kotlinx.coroutines.flow.StateFlow

class AndroidMarketSettingsStore(
    private val localStorage: ILocalStorage,
    private val marketStorage: IMarketStorage
) : MarketSettingsStore {

    override var chartIndicatorsEnabled by localStorage::chartIndicatorsEnabled
    override var marketsTabEnabled by localStorage::marketsTabEnabled
    override val marketsTabEnabledFlow: StateFlow<Boolean> get() = localStorage.marketsTabEnabledFlow
    override var marketCollectionsEnabled by localStorage::marketCollectionsEnabled
    override var marketSparklinesEnabled by localStorage::marketSparklinesEnabled
    override var marketPageSize by localStorage::marketPageSize
    override var marketMetricsPreset by localStorage::marketMetricsPreset
    override var marketCustomMetrics by localStorage::marketCustomMetrics
    override var marketPeriod by localStorage::marketPeriod
    override var marketCoinsSorting by localStorage::marketCoinsSorting

    override var marketFavoritesPeriod: String?
        get() = localStorage.marketFavoritesPeriod?.name
        set(value) {
            localStorage.marketFavoritesPeriod = value.toEnumOrNull<TimeDuration>()
        }

    override var launchPage: String?
        get() = localStorage.launchPage?.name
        set(value) {
            localStorage.launchPage = value.toEnumOrNull<LaunchPage>()
        }

    override var currentMarketTab: String?
        get() = marketStorage.currentMarketTab?.name
        set(value) {
            marketStorage.currentMarketTab = value.toEnumOrNull<MarketModule.Tab>()
        }

    private inline fun <reified E : Enum<E>> String?.toEnumOrNull(): E? =
        enumValues<E>().firstOrNull { it.name == this }
}
