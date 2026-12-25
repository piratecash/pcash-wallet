package cash.p.terminal.core.storage

import cash.p.terminal.modules.chart.ChartIndicatorSetting
import cash.p.terminal.modules.chart.ChartIndicatorStorage

class ChartIndicatorStorageImpl(router: StorageRouter) : ChartIndicatorStorage {
    private val dao = router.shared.chartIndicatorSettingsDao()

    override fun count(): Int = dao.getCount()
    override fun insertAll(settings: List<ChartIndicatorSetting>) = dao.insertAll(settings)
}
