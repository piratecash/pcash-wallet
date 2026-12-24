package cash.p.terminal.modules.market.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import cash.p.terminal.modules.market.settings.MarketListSettings
import cash.p.terminal.modules.market.settings.MarketSettingsSheetContent
import cash.p.terminal.modules.market.settings.MetricsDraft
import cash.p.terminal.modules.market.settings.MetricsDraftActions
import cash.p.terminal.modules.market.settings.MetricsSheetContent
import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.ui_compose.theme.ComposeAppTheme

private val samples = MarketHomeSamples

@Composable
private fun Themed(content: @Composable () -> Unit) = ComposeAppTheme(content = content)

@Preview(heightDp = 800)
@Composable
private fun HomePreview() = Themed { MarketHomeScreen(samples.home, MarketHomeActions()) }

@Preview(heightDp = 800)
@Composable
private fun VolumePreview() = Themed { MarketHomeScreen(samples.volume, MarketHomeActions()) }

@Preview(heightDp = 800)
@Composable
private fun GainersPreview() = Themed { MarketHomeScreen(samples.gainers, MarketHomeActions()) }

@Preview(heightDp = 800)
@Composable
private fun WalletPreview() = Themed { MarketHomeScreen(samples.wallet, MarketHomeActions()) }

@Preview(heightDp = 800)
@Composable
private fun SearchPreview() = Themed { MarketHomeScreen(samples.search, MarketHomeActions()) }

@Preview
@Composable
private fun PeriodSheetPreview() = Themed {
    PeriodSheetContent(ChartPeriod.DAY, isMaxAvailable = false, onSelectPeriod = {}, onClose = {})
}

@Preview
@Composable
private fun MetricMenuSheetPreview() = Themed {
    MetricMenuSheetContent(samples.home, onSelectPeriod = {}, onSelectMetric = {}, onConfigure = {}, onClose = {})
}

@Preview
@Composable
private fun RankLimitSheetPreview() = Themed { RankLimitSheetContent(RankLimit.Top1000, {}, {}) }

@Preview
@Composable
private fun SortSheetPreview() = Themed {
    SortSheetContent(SortChoice(SortKind.Cap), "24 ч", onSelect = {}, onClose = {})
}

@Preview
@Composable
private fun SettingsSheetPreview() = Themed {
    MarketSettingsSheetContent(MarketListSettings(), {}, {}, {}, {})
}

@Preview(heightDp = 800)
@Composable
private fun MetricsSheetPreview() = Themed { MetricsSheetContent(MetricsDraft(), MetricsDraftActions()) }

@Preview(heightDp = 800)
@Composable
private fun PickSheetPreview() = Themed { MarketPickContent(samples.pickState, MarketPickActions()) }
