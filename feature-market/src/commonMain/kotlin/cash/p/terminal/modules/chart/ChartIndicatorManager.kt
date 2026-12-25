package cash.p.terminal.modules.chart

import io.horizontalsystems.core.MarketSettingsStore

/** No chart draws indicators any more; the settings live on so that old backups still restore. */
class ChartIndicatorManager(
    private val storage: ChartIndicatorStorage,
    private val settings: MarketSettingsStore,
) {
    val isEnabled: Boolean
        get() = settings.chartIndicatorsEnabled

    init {
        if (storage.count() == 0) {
            resetToDefaults()
        }
    }

    fun resetToDefaults() {
        storage.insertAll(ChartIndicatorSetting.defaults())
    }

    fun enable() {
        settings.chartIndicatorsEnabled = true
    }

    fun disable() {
        settings.chartIndicatorsEnabled = false
    }
}
