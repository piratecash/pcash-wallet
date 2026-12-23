package cash.p.terminal.modules.coin.page

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runComposeUiTest
import cash.p.terminal.modules.market.chart.ChartSeries
import cash.p.terminal.modules.market.chart.SeriesPoint
import cash.p.terminal.modules.market.chart.TimeRange
import cash.p.terminal.modules.market.converter.ConverterQuote
import cash.p.terminal.modules.market.converter.ConverterState
import cash.p.terminal.modules.market.converter.ConverterUiState
import cash.p.terminal.modules.market.converter.ConverterUnit
import cash.p.terminal.modules.market.converter.UnitPrice
import cash.p.terminal.modules.market.home.LoadStatus
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.coin_confirm_add_text
import cash.p.terminal.resources.coin_confirm_scan_text
import cash.p.terminal.resources.coin_staking_sheet
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.stringResource
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The converter is of two currencies: the icon of a coin would be asked from the network. */
@OptIn(ExperimentalTestApi::class)
class CoinPageContentDesktopTest {

    private val samples = CoinPageSamples
    private val usd = ConverterUnit.Fiat("USD")
    private val eur = ConverterUnit.Fiat("EUR")
    private val one = UnitPrice(BigDecimal.ONE, BigDecimal.ONE)
    private val quote = ConverterQuote(mapOf(usd.key to one, eur.key to one), updatedAt = 0, serverTime = 0)
    private val converter =
        ConverterUiState(ConverterState(usd, eur, quote = quote), LoadStatus.Content, emptyMap(), base = usd)

    private fun ComposeUiTest.isShown(tag: String) =
        onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun ComposeUiTest.showPage(
        state: () -> CoinPageState,
        converter: () -> ConverterUiState? = { null },
        actions: CoinPageActions = CoinPageActions(),
        ui: CoinPageUi = CoinPageUi(),
    ) = setContent {
        ComposeAppTheme { CoinPageScreen(state(), converter(), ui, samples.texts, actions) }
    }

    @Test
    fun coinPage_noConverter_hidesEveryWayToIt() = runComposeUiTest {
        var shownConverter by mutableStateOf<ConverterUiState?>(converter)
        var state by mutableStateOf(samples.bitcoin)
        showPage({ state }, { shownConverter })

        fun waysToConverter(): List<Boolean> {
            state = samples.bitcoin
            waitForIdle()
            val onOverview = listOf("tofx", "obalance").map { isShown(it) }
            state = samples.bitcoin.copy(key = CoinPageKey("bitcoin", tab = CoinPageTab.Analytics))
            waitForIdle()
            return onOverview + isShown("toConverter")
        }

        assertEquals(List(3) { true }, waysToConverter())
        shownConverter = null
        assertEquals(List(3) { false }, waysToConverter())
    }

    @Test
    fun walletSheet_noConverter_hasNoButtonToIt() = runComposeUiTest {
        var onToConverter by mutableStateOf<(() -> Unit)?>({})
        setContent {
            ComposeAppTheme { WalletSheetContent(samples.bitcoin, CoinPageActions(), onToConverter, onClose = {}) }
        }
        assertTrue(isShown("apply"))

        onToConverter = null
        waitForIdle()

        assertEquals(false, isShown("apply"))
    }

    @Test
    fun marketPanel_rankRow_opensTheChartOfTheRank() = runComposeUiTest {
        val opened = mutableListOf<String>()
        val actions = CoinPageActions(onOpenRankList = { opened += "list" }, onOpenRankChart = { opened += it.name })
        showPage({ samples.bitcoin }, actions = actions)

        onNodeWithTag("oRank").performScrollTo().performClick()

        assertEquals(listOf("DAY"), opened)
    }

    @Test
    fun coinPage_topRequested_scrollsBackToThePrice() = runComposeUiTest {
        val ui = CoinPageUi()
        showPage({ samples.bitcoin }, ui = ui)
        val top = onNodeWithTag("identity").getBoundsInRoot().top
        onNodeWithTag("oRank").performScrollTo()
        assertTrue(onNodeWithTag("identity").getBoundsInRoot().top < top)

        ui.requestTop()
        waitForIdle()

        assertEquals(top, onNodeWithTag("identity").getBoundsInRoot().top)
        assertFalse(ui.isTopRequested)
    }

    @Test
    fun rangeCard_rank_bestIsOnTheLeft() = runComposeUiTest {
        val points = listOf(3.0, 5.0, 2.0, 4.0).mapIndexed { i, rank -> SeriesPoint(i * 1_000L, rank) }
        val line = CoinChartLine(ChartLineKind.RankA, "BTC", ChartSeries(points, isRank = true))
        val chart = samples.rank.chart.copy(lines = listOf(line), range = TimeRange(0, 3_000))
        showPage({ samples.rank.copy(chart = chart) })

        fun left(text: String) =
            onNode(hasText(text) and hasAnyAncestor(hasTestTag("range")), useUnmergedTree = true).getBoundsInRoot().left

        assertTrue(left("#2") < left("#5"))
    }

    @Test
    fun converterPanel_hiddenBalance_isMaskedAndCannotBeInserted() = runComposeUiTest {
        val hidden = converter.copy(balances = mapOf(usd.key to null))
        setContent { ComposeAppTheme { ConverterPanel(hidden, samples.texts, CoinPageActions()) } }

        onNodeWithTag("fillText:0", useUnmergedTree = true).assertTextEquals("***** USD")
        onNodeWithTag("fillfx:0").assertIsNotEnabled()
        assertEquals(false, isShown("fillfx:1"))
    }

    @Test
    fun converterPanel_rateIsMissingOrNotRefreshed_offersToRetry() = runComposeUiTest {
        var refreshes = 0
        var shown by mutableStateOf(converter)
        val actions = CoinPageActions(onRefreshConverter = { refreshes++ })
        setContent { ComposeAppTheme { ConverterPanel(shown, samples.texts, actions) } }
        assertEquals(false, isShown("retryfx"))

        val withoutRate = converter.converter.copy(quote = quote.copy(prices = mapOf(usd.key to one)))
        for (state in listOf(converter.copy(converter = withoutRate), converter.copy(status = LoadStatus.Error))) {
            shown = state
            waitForIdle()
            assertTrue(isShown("rateText"))
            onNodeWithTag("retryfx").performClick()
        }

        assertEquals(2, refreshes)
    }

    @Test
    fun marketSheet_coinIsTheQuote_rateIsLabelledWithTheTradedCoin() = runComposeUiTest {
        val row = CoinTabSamples.marketRows.first().copy(base = "ZEC", quote = "BTC", rate = "1")
        setContent { ComposeAppTheme { MarketSheetContent(row, {}, {}, {}) } }

        val label = hasText("ZEC", substring = true) and hasAnyAncestor(hasTestTag("mrate"))
        onNode(label, useUnmergedTree = true).assertExists()
    }

    @Test
    fun walletPanel_noHoldingAndNoNetworkToAdd_isNotShown() = runComposeUiTest {
        fun withNetworks(walletState: NetworkWalletState) = samples.bitcoin.copy(
            holding = null, networks = samples.bitcoin.networks.map { it.copy(walletState = walletState) },
        )
        var state by mutableStateOf(withNetworks(NetworkWalletState.Unavailable))
        showPage({ state })
        waitForIdle()
        val withoutNetworkToAdd = isShown("owalletPanel")

        state = withNetworks(NetworkWalletState.NotAdded)
        waitForIdle()

        assertEquals(listOf(false, true), listOf(withoutNetworkToAdd, isShown("owalletPanel")))
    }

    @Test
    fun walletPanel_coinCanBeStaked_offersStakingInsteadOfTheConverter() = runComposeUiTest {
        var opened = 0
        var actions by mutableStateOf(CoinPageActions())
        setContent {
            ComposeAppTheme { CoinPageScreen(samples.pirateCoin, converter, CoinPageUi(), samples.texts, actions) }
        }
        waitForIdle()
        val withoutStaking = listOf(isShown("ostake"), isShown("obalance"))

        actions = CoinPageActions(onOpenStaking = { opened++ })
        waitForIdle()
        val withStaking = listOf(isShown("ostake"), isShown("obalance"))
        onNodeWithTag("ostake").performScrollTo().performClick()

        assertEquals(listOf(listOf(false, true), listOf(true, false), 1), listOf(withoutStaking, withStaking, opened))
    }

    @Test
    fun walletSheet_coinCanBeStaked_endsWithTheLinkToStaking() = runComposeUiTest {
        var opened = 0
        var text = ""
        setContent {
            text = stringResource(Res.string.coin_staking_sheet, "PIRATE")
            val actions = CoinPageActions(onOpenStaking = { opened++ })
            ComposeAppTheme { WalletSheetContent(samples.pirateCoin, actions, {}, onClose = {}) }
        }

        onNode(hasText(text) and hasAnyAncestor(hasTestTag("ostake")), useUnmergedTree = true).assertExists()
        onNodeWithTag("ostake").performClick()

        assertEquals(listOf(true, 1), listOf(isShown("apply"), opened))
    }

    @Test
    fun linksSheet_rootAndDeepLinks_onlyADeepLinkHasASecondLine() = runComposeUiTest {
        val links = listOf(
            CoinLink("https://bitcoin.org/", "bitcoin.org"),
            CoinLink("https://github.com/bitcoin/bitcoin", "github.com"),
        )
        val group = LinkGroup(LinkGroupKind.Websites, links)
        setContent { ComposeAppTheme { LinksSheetContent(group, "Bitcoin", {}, {}) } }

        val texts = listOf("https://bitcoin.org/", "bitcoin/bitcoin").map {
            onAllNodes(hasText(it), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }

        assertEquals(listOf(false, true), texts)
    }

    @Test
    fun confirmNetworkSheet_hardwareWalletHasNoKey_tellsAboutTheScan() = runComposeUiTest {
        val row = samples.bitcoin.networks.first().copy(walletState = NetworkWalletState.NotAdded)
        var needsScan by mutableStateOf(false)
        var texts = emptyList<String>()
        setContent {
            texts = listOf(
                stringResource(Res.string.coin_confirm_add_text), stringResource(Res.string.coin_confirm_scan_text),
            )
            ComposeAppTheme { ConfirmNetworkSheetContent(row, "BTC", false, {}, {}, needsScan = needsScan) }
        }
        onNodeWithTag("sheetText").assertTextEquals(texts[0])

        needsScan = true
        waitForIdle()

        onNodeWithTag("sheetText").assertTextEquals(texts[1])
    }
}
