package cash.p.terminal.screenshots

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cash.p.terminal.modules.market.home.MarketHomeActions
import cash.p.terminal.modules.market.home.MarketHomeSamples
import cash.p.terminal.modules.market.home.MarketHomeScreen
import cash.p.terminal.modules.market.home.MarketHomeState
import cash.p.terminal.modules.market.home.MarketPickActions
import cash.p.terminal.modules.market.home.MarketPickContent
import cash.p.terminal.modules.market.home.MetricMenuSheetContent
import cash.p.terminal.modules.market.home.PeriodSheetContent
import cash.p.terminal.modules.market.home.RankLimit
import cash.p.terminal.modules.market.home.RankLimitSheetContent
import cash.p.terminal.modules.market.home.SortChoice
import cash.p.terminal.modules.market.home.SortKind
import cash.p.terminal.modules.market.home.SortSheetContent
import cash.p.terminal.modules.market.settings.MarketListSettings
import cash.p.terminal.modules.market.settings.MarketSettingsSheetContent
import cash.p.terminal.modules.market.settings.MetricsDraft
import cash.p.terminal.modules.market.settings.MetricsDraftActions
import cash.p.terminal.modules.market.settings.MetricsSheetContent
import cash.p.terminal.network.data.entity.ChartPeriod
import org.junit.Test
import org.robolectric.annotation.Config

/**
 * Local-only design check. Run with:
 * `./gradlew :app:recordRoborazziDebug -Pscreenshots --tests "*MarketsHomeScreenshotTest"`.
 * PNGs go to build/outputs/roborazzi, the layout dumps of the dark 360 dp frames to build/outputs/market-layout.
 */
abstract class BaseMarketsHomeScreenshotTest(
    suffix: String = "",
    fontScale: Float = 1f,
    dumpFull: Boolean? = null,
) : MarketScreenshotSupport("MarketsHome", suffix, fontScale, dumpFull) {
    private val samples = MarketHomeSamples
    private val none = MarketHomeActions()

    @Test fun home() = screen("01-home", samples.home)

    @Test fun homeFull() = screen("01-home-full", samples.home)

    @Test fun volume() = screen("02-volume", samples.volume)

    @Test fun gainers() = screen("03-gainers", samples.gainers)

    @Test fun wallet() = screen("07-wallet", samples.wallet)

    @Test fun walletFull() = screen("07-wallet-full", samples.wallet)

    @Test fun search() = screen("24-search", samples.search)

    @Test fun metricMenu() = sheet("04-metric-menu") {
        MetricMenuSheetContent(samples.home, onSelectPeriod = {}, onSelectMetric = {}, onConfigure = {}, onClose = {})
    }

    @Test fun configure() = sheet("05-configure") { MetricsSheetContent(MetricsDraft(), MetricsDraftActions()) }

    @Test fun settings() = sheet("06-settings") { MarketSettingsSheetContent(MarketListSettings(), {}, {}, {}, {}) }

    @Test fun periods() = sheet("20-periods") {
        PeriodSheetContent(ChartPeriod.DAY, isMaxAvailable = true, onSelectPeriod = {}, onClose = {})
    }

    @Test fun limit() = sheet("21-limit") { RankLimitSheetContent(RankLimit.Top1000, {}, {}) }

    @Test fun showcase() = sheet("22-showcase") { MarketPickContent(samples.pickState, MarketPickActions()) }

    @Test fun sort() = sheet("23-sort") {
        SortSheetContent(SortChoice(SortKind.Cap), "24 ч", onSelect = {}, onClose = {})
    }

    private fun screen(name: String, state: MarketHomeState) = capture(name) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) { MarketHomeScreen(state, none) }
            Box(Modifier.height(56.dp))
        }
    }
}

@Config(qualifiers = "ru-w360dp-h800dp-xxhdpi")
class MarketsHomeScreenshotTest : BaseMarketsHomeScreenshotTest(dumpFull = false)

@Config(qualifiers = "ru-w360dp-h2600dp-xxhdpi")
class FullMarketsHomeScreenshotTest : BaseMarketsHomeScreenshotTest(suffix = "_tall", dumpFull = true)

@Config(qualifiers = "ru-w320dp-h800dp-xxhdpi")
class NarrowMarketsHomeScreenshotTest : BaseMarketsHomeScreenshotTest(suffix = "_w320")

@Config(qualifiers = "ru-w400dp-h800dp-xxhdpi")
class WideMarketsHomeScreenshotTest : BaseMarketsHomeScreenshotTest(suffix = "_w400")

@Config(qualifiers = "ru-w360dp-h800dp-xxhdpi")
class LargeFontMarketsHomeScreenshotTest : BaseMarketsHomeScreenshotTest(suffix = "_font13", fontScale = 1.3f)
