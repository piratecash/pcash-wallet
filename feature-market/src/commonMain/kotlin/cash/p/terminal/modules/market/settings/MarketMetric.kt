package cash.p.terminal.modules.market.settings

import cash.p.terminal.network.data.entity.ChartPeriod

/** [changePeriod]: the metric shows the change over its own fixed period instead of the selected one. */
enum class MarketMetric(val showsSparkline: Boolean = true, val changePeriod: ChartPeriod? = null) {
    PriceWithChange,
    Volume24h(showsSparkline = false),
    MarketCap,
    PriceBtc(showsSparkline = false),
    PriceEth(showsSparkline = false),
    Change1h(changePeriod = ChartPeriod.HOUR),
    Change24h(changePeriod = ChartPeriod.DAY),
    Change7d(changePeriod = ChartPeriod.WEEK),
    Change30d(changePeriod = ChartPeriod.MONTH),
    Change1y(changePeriod = ChartPeriod.YEAR),
    ChangeAllTime(changePeriod = ChartPeriod.MAX),
    High24h,
    Low24h,
    Volume7d(showsSparkline = false),
    Volume30d(showsSparkline = false),
    RankChange24h(showsSparkline = false),
    RankChange30d(showsSparkline = false);

    /** The period a row speaks about: its sparkline and the coin page opened from it show the same one. */
    fun chartPeriod(selected: ChartPeriod): ChartPeriod = changePeriod ?: when (this) {
        Volume24h, High24h, Low24h, RankChange24h -> ChartPeriod.DAY
        Volume7d -> ChartPeriod.WEEK
        Volume30d, RankChange30d -> ChartPeriod.MONTH
        else -> selected
    }
}

enum class MetricsPreset(val metrics: List<MarketMetric>) {
    Classic(
        listOf(MarketMetric.PriceWithChange, MarketMetric.Volume24h, MarketMetric.MarketCap, MarketMetric.PriceBtc)
    ),
    PriceChange(
        listOf(
            MarketMetric.Change1h, MarketMetric.Change24h, MarketMetric.Change7d,
            MarketMetric.Change30d, MarketMetric.Volume24h,
        )
    ),
    Trader(listOf(MarketMetric.PriceBtc, MarketMetric.Change24h, MarketMetric.Volume24h)),
    TopGrowth(
        listOf(MarketMetric.Change24h, MarketMetric.Change7d, MarketMetric.Volume24h, MarketMetric.MarketCap)
    ),
    Simple(listOf(MarketMetric.PriceWithChange)),

    /** The list lives in the settings: see [MetricsDraft.custom]. */
    Custom(emptyList()),
}
