package cash.p.terminal.modules.market.home

import cash.p.terminal.modules.market.settings.MarketMetric
import cash.p.terminal.modules.market.settings.MetricsPreset
import cash.p.terminal.network.data.entity.ChartPeriod
import androidx.compose.runtime.Composable
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.market_all
import cash.p.terminal.resources.market_top_limit
import org.jetbrains.compose.resources.stringResource
import cash.p.terminal.resources.market_metric_all_time
import cash.p.terminal.resources.market_metric_change_1h
import cash.p.terminal.resources.market_metric_change_1y
import cash.p.terminal.resources.market_metric_change_24h
import cash.p.terminal.resources.market_metric_change_30d
import cash.p.terminal.resources.market_metric_change_7d
import cash.p.terminal.resources.market_metric_high_24h
import cash.p.terminal.resources.market_metric_low_24h
import cash.p.terminal.resources.market_metric_market_cap
import cash.p.terminal.resources.market_metric_price_btc
import cash.p.terminal.resources.market_metric_price_change
import cash.p.terminal.resources.market_metric_price_eth
import cash.p.terminal.resources.market_metric_rank_24h
import cash.p.terminal.resources.market_metric_rank_30d
import cash.p.terminal.resources.market_metric_volume_24h
import cash.p.terminal.resources.market_metric_volume_30d
import cash.p.terminal.resources.market_metric_volume_7d
import cash.p.terminal.resources.market_period_day
import cash.p.terminal.resources.market_period_hour
import cash.p.terminal.resources.market_period_max
import cash.p.terminal.resources.market_period_month
import cash.p.terminal.resources.market_period_week
import cash.p.terminal.resources.market_period_year
import cash.p.terminal.resources.market_preset_classic
import cash.p.terminal.resources.market_preset_custom
import cash.p.terminal.resources.market_preset_price_change
import cash.p.terminal.resources.market_preset_simple
import cash.p.terminal.resources.market_preset_top_growth
import cash.p.terminal.resources.market_preset_trader
import cash.p.terminal.resources.market_segment_day
import cash.p.terminal.resources.market_segment_hour
import cash.p.terminal.resources.market_segment_max
import cash.p.terminal.resources.market_segment_month
import cash.p.terminal.resources.market_segment_week
import cash.p.terminal.resources.market_segment_year
import cash.p.terminal.resources.market_pick_gainers
import cash.p.terminal.resources.market_pick_losers
import cash.p.terminal.resources.market_pick_pcash
import cash.p.terminal.resources.market_pick_volume
import org.jetbrains.compose.resources.StringResource

/** Short form of a period: "24 ч". */
internal fun ChartPeriod.labelRes(): StringResource = when (this) {
    ChartPeriod.HOUR -> Res.string.market_period_hour
    ChartPeriod.DAY -> Res.string.market_period_day
    ChartPeriod.WEEK -> Res.string.market_period_week
    ChartPeriod.MONTH -> Res.string.market_period_month
    ChartPeriod.YEAR -> Res.string.market_period_year
    ChartPeriod.MAX -> Res.string.market_period_max
}

/** Form of a period on a segment of the period sheet: "24ч". */
internal fun ChartPeriod.segmentRes(): StringResource = when (this) {
    ChartPeriod.HOUR -> Res.string.market_segment_hour
    ChartPeriod.DAY -> Res.string.market_segment_day
    ChartPeriod.WEEK -> Res.string.market_segment_week
    ChartPeriod.MONTH -> Res.string.market_segment_month
    ChartPeriod.YEAR -> Res.string.market_segment_year
    ChartPeriod.MAX -> Res.string.market_segment_max
}

internal fun PickKind.labelRes(): StringResource = when (this) {
    PickKind.PCash -> Res.string.market_pick_pcash
    PickKind.Volume -> Res.string.market_pick_volume
    PickKind.Gainers -> Res.string.market_pick_gainers
    PickKind.Losers -> Res.string.market_pick_losers
}

private val MetricTitles: Map<MarketMetric, StringResource> = mapOf(
    MarketMetric.PriceWithChange to Res.string.market_metric_price_change,
    MarketMetric.Volume24h to Res.string.market_metric_volume_24h,
    MarketMetric.MarketCap to Res.string.market_metric_market_cap,
    MarketMetric.PriceBtc to Res.string.market_metric_price_btc,
    MarketMetric.PriceEth to Res.string.market_metric_price_eth,
    MarketMetric.Change1h to Res.string.market_metric_change_1h,
    MarketMetric.Change24h to Res.string.market_metric_change_24h,
    MarketMetric.Change7d to Res.string.market_metric_change_7d,
    MarketMetric.Change30d to Res.string.market_metric_change_30d,
    MarketMetric.Change1y to Res.string.market_metric_change_1y,
    MarketMetric.ChangeAllTime to Res.string.market_metric_all_time,
    MarketMetric.High24h to Res.string.market_metric_high_24h,
    MarketMetric.Low24h to Res.string.market_metric_low_24h,
    MarketMetric.Volume7d to Res.string.market_metric_volume_7d,
    MarketMetric.Volume30d to Res.string.market_metric_volume_30d,
    MarketMetric.RankChange24h to Res.string.market_metric_rank_24h,
    MarketMetric.RankChange30d to Res.string.market_metric_rank_30d,
)

internal fun MarketMetric.titleRes(): StringResource = MetricTitles.getValue(this)

internal fun MetricsPreset.titleRes(): StringResource = when (this) {
    MetricsPreset.Classic -> Res.string.market_preset_classic
    MetricsPreset.PriceChange -> Res.string.market_preset_price_change
    MetricsPreset.Trader -> Res.string.market_preset_trader
    MetricsPreset.TopGrowth -> Res.string.market_preset_top_growth
    MetricsPreset.Simple -> Res.string.market_preset_simple
    MetricsPreset.Custom -> Res.string.market_preset_custom
}

@Composable
internal fun RankLimit.label(): String =
    if (this == RankLimit.All) {
        stringResource(Res.string.market_all)
    } else {
        stringResource(Res.string.market_top_limit, fromTop)
    }
