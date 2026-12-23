package cash.p.terminal.screenshots

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import cash.p.terminal.modules.coin.page.ChartSettingsSheetContent
import cash.p.terminal.modules.coin.page.CoinPageActions
import cash.p.terminal.modules.coin.page.CoinPageSamples
import cash.p.terminal.modules.coin.page.CoinPageScreen
import cash.p.terminal.modules.coin.page.CoinPageState
import cash.p.terminal.modules.coin.page.CoinPageUi
import cash.p.terminal.modules.coin.page.CoinTabContent
import cash.p.terminal.modules.coin.page.CoinTabSamples
import cash.p.terminal.modules.coin.page.MarketSheetContent
import cash.p.terminal.modules.coin.page.MarketsSettingsSheetContent
import cash.p.terminal.modules.coin.page.MarketsSettings
import cash.p.terminal.modules.coin.page.QuoteSheetContent
import cash.p.terminal.modules.coin.page.CoinPickerSheetContent
import cash.p.terminal.modules.coin.page.ConfirmNetworkSheetContent
import cash.p.terminal.modules.coin.page.ExplainSheetContent
import cash.p.terminal.modules.coin.page.LinksSheetContent
import cash.p.terminal.modules.coin.page.NetworkSheetContent
import cash.p.terminal.modules.coin.page.NetworkWalletState
import cash.p.terminal.modules.coin.page.PickerTitles
import cash.p.terminal.modules.coin.page.WalletSheetContent
import cash.p.terminal.modules.market.converter.ConverterUiState
import org.junit.Test
import org.robolectric.annotation.Config

/**
 * Local-only design check of the coin page. Run with:
 * `./gradlew :app:recordRoborazziDebug -Pscreenshots --tests "*CoinPageScreenshotTest"`.
 */
abstract class BaseCoinPageScreenshotTest(
    suffix: String = "",
    dumpFull: Boolean? = null,
) : MarketScreenshotSupport("CoinPage", suffix, dumpFull = dumpFull) {
    protected val samples = CoinPageSamples
    protected val tabs = CoinTabSamples
    protected val stakeable = CoinPageActions(onOpenStaking = {})

    protected fun page(
        name: String,
        state: CoinPageState,
        converter: ConverterUiState? = samples.converter,
        ui: CoinPageUi = CoinPageUi(),
        actions: CoinPageActions = CoinPageActions(),
        prepare: ComposeTestRule.() -> Unit = {},
    ) = capture(name, prepare = { composeRule.prepare() }) {
        Box(Modifier.fillMaxSize()) {
            CoinPageScreen(state, converter, ui, samples.texts, actions) { CoinTabContent(it, state, actions) }
        }
    }
}

@Config(qualifiers = "ru-w360dp-h800dp-xxhdpi")
class CoinPageScreenshotTest : BaseCoinPageScreenshotTest(dumpFull = false) {
    @Test fun overview() = page("11-coin-overview", samples.bitcoin)

    @Test fun pirate() = page("45-pirate-overview", samples.pirateCoin, samples.converterPirate, actions = stakeable)

    @Test fun rankSheet() = sheet("25-neighbors") {
        CoinPickerSheetContent("По капитализации", samples.rankPicker, null, {}, {}, {}, {})
    }

    @Test fun rank() = page("26-rank", samples.rank)

    @Test fun hybrid() = page("27-hybrid", samples.hybrid)

    @Test fun chartSettings() = sheet("28-chartsettings") {
        ChartSettingsSheetContent(CoinPageUi(), onClose = {})
    }

    @Test fun expanded() = page("29-expand", samples.bitcoin, ui = CoinPageUi().apply { isExpanded = true })

    @Test fun peerSearch() = sheet("30-peer-search") {
        val titles = PickerTitles("Выбор P.CASH", "Криптовалюты · 24 ч", hasPrices = true)
        CoinPickerSheetContent("Сравнить с BTC", samples.comparePicker, titles, {}, {}, {}, {})
    }

    @Test fun converterList() = sheet("31-fx-list") {
        val titles = PickerTitles("Популярные", "Криптовалюты", hasPrices = false)
        CoinPickerSheetContent("Из какой валюты", samples.picker, titles, {}, {}, {}, {})
    }

    @Test fun network() = sheet("32-network") {
        NetworkSheetContent(samples.bitcoin.networks.first(), samples.bitcoin, CoinPageActions(), {})
    }

    @Test fun walletAgain() = sheet("33-network-add") {
        WalletSheetContent(samples.bitcoin, CoinPageActions(), {}, {})
    }

    @Test fun confirmAdd() = sheet("x-confirm-add") {
        ConfirmNetworkSheetContent(network(NetworkWalletState.NotAdded), "BTC", false, {}, {})
    }

    @Test fun wallet() = sheet("34-wallet") {
        WalletSheetContent(samples.bitcoin, CoinPageActions(), {}, {})
    }

    @Test fun pirateWallet() = sheet("x-pirate-wallet") {
        WalletSheetContent(samples.pirateCoin, stakeable, {}, {})
    }

    @Test fun faq() = page(
        "35-faq", samples.bitcoin, ui = CoinPageUi().apply { openedAnswer = 1 },
        prepare = { onNodeWithTag("answerLink:1").performScrollTo() },
    )

    @Test fun links() = sheet("36-refs") {
        LinksSheetContent(samples.bitcoin.about.links[0], "Bitcoin", {}, {})
    }

    @Test fun rankModeWithoutWallet() = page("37-rank-sheet", samples.rank)

    @Test fun loadingChart() = page("x-chart-loading", samples.loadingChart)

    @Test fun failedChart() = page("x-chart-error", samples.failedChart)

    @Test fun noLines() = page("x-no-lines", samples.noLines)

    @Test fun loading() = page("x-loading", samples.loading, converter = null)

    @Test fun notFound() = page("x-not-found", samples.notFound, converter = null)

    @Test fun failed() = page("x-failed", samples.failed, converter = null)

    private fun converter(name: String, state: ConverterUiState) =
        page(name, samples.bitcoin, state, prepare = { onNodeWithTag("convert").performScrollTo() })

    @Test fun staleRate() = converter("x-converter-stale", samples.converterStale)

    @Test fun invalidAmount() = converter("x-converter-invalid", samples.converterInvalid)

    @Test fun noRate() = converter("x-converter-no-rate", samples.converterNoRate)

    @Test fun rateFailed() = converter("x-converter-error", samples.converterFailed)

    @Test fun confirmHide() = sheet("x-confirm-hide") {
        ConfirmNetworkSheetContent(network(NetworkWalletState.CanHide), "BTC", true, {}, {})
    }

    private fun network(state: NetworkWalletState) = samples.bitcoin.networks.first().copy(walletState = state)

    @Test fun explain() = sheet("x-explain") { ExplainSheetContent("BTC", "ETH", {}) }

    @Test fun analytics() = page("12-coin-analytics", tabs.analytics)

    @Test fun markets() = page("13-coin-markets", tabs.markets)

    @Test fun venueRow() = sheet("42-venue-row") {
        MarketSheetContent(tabs.marketRows.first(), {}, {}, {})
    }

    @Test fun venueConfig() = sheet("43-venue-config") {
        MarketsSettingsSheetContent(MarketsSettings(), true, "USD", "BTC", {}, {}, {})
    }

    @Test fun venueQuotes() = sheet("44-venue-quotes") {
        QuoteSheetContent(requireNotNull(tabs.markets.markets), "BTC", {}, {})
    }

    @Test fun analyticsLoading() = page("x-analytics-loading", tabs.analyticsLoading)

    @Test fun analyticsFailed() = page("x-analytics-error", tabs.analyticsFailed)

    @Test fun analyticsNoData() = page("x-analytics-no-data", tabs.analyticsNoData)

    @Test fun marketsLoading() = page("x-markets-loading", tabs.marketsLoading)

    @Test fun marketsFailed() = page("x-markets-error", tabs.marketsFailed)

    @Test fun marketsNone() = page("x-markets-none", tabs.marketsNone)

    @Test fun marketsNothingFound() = page("x-markets-nothing-found", tabs.marketsNothingFound)

    @Test fun marketsOthers() = page("x-markets-others", tabs.marketsOthers)

    @Test fun venueRowWithoutActions() = sheet("x-venue-row-bare") {
        MarketSheetContent(
            tabs.marketRows.first().copy(compareCoinId = null, converterUnit = null, isVerified = null),
            {}, {}, {},
        )
    }
}

@Config(qualifiers = "ru-w360dp-h2600dp-xxhdpi")
class FullCoinPageScreenshotTest : BaseCoinPageScreenshotTest(suffix = "_tall", dumpFull = true) {
    @Test fun overview() = page("11-coin-overview-full", samples.bitcoin)

    @Test fun pair() = page("38-pair-full", samples.pair)

    @Test fun pairRank() = page("41-pair-rank-full", samples.rankPair)

    @Test fun pairThreeLines() = page("x-pair-three-lines-full", samples.pairThreeLines)

    @Test fun pirate() =
        page("45-pirate-overview-full", samples.pirateCoin, samples.converterPirate, actions = stakeable)

    @Test fun analytics() = page("12-coin-analytics-full", tabs.analytics)

    @Test fun markets() = page("13-coin-markets-full", tabs.markets)
}

@Config(qualifiers = "ru-w320dp-h800dp-xxhdpi")
class NarrowCoinPageScreenshotTest : BaseCoinPageScreenshotTest(suffix = "_w320") {
    @Test fun overview() = page("11-coin-overview", samples.bitcoin)

    @Test fun analytics() = page("12-coin-analytics", tabs.analytics)

    @Test fun markets() = page("13-coin-markets", tabs.markets)
}

@Config(qualifiers = "ru-w400dp-h800dp-xxhdpi")
class WideCoinPageScreenshotTest : BaseCoinPageScreenshotTest(suffix = "_w400") {
    @Test fun overview() = page("11-coin-overview", samples.bitcoin)

    @Test fun analytics() = page("12-coin-analytics", tabs.analytics)

    @Test fun markets() = page("13-coin-markets", tabs.markets)
}
