package cash.p.terminal.modules.chart

interface ChartIndicatorStorage {
    fun count(): Int
    fun insertAll(settings: List<ChartIndicatorSetting>)
}
