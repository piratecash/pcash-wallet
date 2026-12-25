package cash.p.terminal.modules.market.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.dp
import cash.p.terminal.modules.market.MarketModule.Tab
import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class MarketHomeDesktopTest {

    private val samples = MarketHomeSamples
    private val watchlist = samples.homeState(tab = Tab.Watchlist).copy(showCollections = false)
    private val opened = mutableListOf<Pair<String, ChartPeriod>>()
    private var visible = emptyList<String>()
    private val swipes = mutableListOf<Boolean>()
    private val actions = MarketHomeActions(
        onOpenCoin = { id, period -> opened += id to period },
        onVisibleRows = { visible = it },
        onSwipeMetric = { swipes += it },
    )

    private fun ComposeUiTest.show(state: MarketHomeState) = setContent {
        ComposeAppTheme { MarketHomeScreen(state, actions) }
    }

    @Test
    fun marketHomeScreen_wideDesktopWindow_listColumnIsCappedAndCentred() = runComposeUiTest {
        setContent {
            ComposeAppTheme {
                Box(Modifier.testTag("window").requiredSize(1280.dp, 800.dp)) { MarketHomeScreen(watchlist, actions) }
            }
        }

        val window = onNodeWithTag("window").getBoundsInRoot()
        val row = onAllNodesWithTag("row").onFirst().getBoundsInRoot()

        assertEquals(listOf(800.dp, row.left - window.left), listOf(row.right - row.left, window.right - row.right))
    }

    @Test
    fun rowAndPickCard_click_opensTheCoinWithThePeriodOfEach() = runComposeUiTest {
        show(samples.volume.copy(period = ChartPeriod.MONTH, rowPeriod = ChartPeriod.WEEK))

        onAllNodesWithTag("asset").onFirst().performClick()
        onAllNodesWithTag("pickCard").onFirst().performClick()

        assertEquals(listOf("btc" to ChartPeriod.WEEK, "aeth" to ChartPeriod.DAY), opened)
    }

    @Test
    fun visibleRows_serviceItems_areNotReported() = runComposeUiTest {
        show(samples.home)
        waitForIdle()

        assertEquals(samples.coinRows.map { it.id }.take(visible.size), visible)
        assertEquals("btc", visible.first())
    }

    @Test
    fun visibleRows_otherTabWithTheSameRows_areReportedAgain() = runComposeUiTest {
        val reports = mutableListOf<List<String>>()
        var state by mutableStateOf(samples.home)
        setContent {
            ComposeAppTheme { MarketHomeScreen(state, MarketHomeActions(onVisibleRows = { reports += it })) }
        }
        waitForIdle()
        val shown = reports.last()
        assertTrue(shown.isNotEmpty())
        reports.clear()

        state = state.copy(tab = Tab.Watchlist)
        waitForIdle()

        assertEquals(shown, reports.lastOrNull())
    }

    @Test
    fun walletRow_partlyExcluded_isMarked() = runComposeUiTest {
        val rows = samples.walletRows.mapIndexed { i, row ->
            row.copy(holding = row.holding?.copy(isPartlyExcluded = i == 0))
        }
        show(samples.homeState(tab = Tab.Wallet, rows = rows).copy(showCollections = false))

        onAllNodesWithText("Excluded", useUnmergedTree = true).assertCountEquals(1)
    }

    @Test
    fun walletRow_horizontalSwipe_leavesTheMetricAlone() = runComposeUiTest {
        show(samples.homeState(tab = Tab.Wallet, rows = samples.walletRows).copy(showCollections = false))

        onAllNodesWithTag("asset").onFirst().performTouchInput { swipeLeft() }
        waitForIdle()

        assertTrue(swipes.isEmpty())
    }

    @Test
    fun rows_chartsOff_haveNoPlaceForTheChart() = runComposeUiTest {
        show(samples.home.copy(showSparklines = false))

        onAllNodesWithTag("spark", useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun pickStrip_loading_showsOneSpinnerCardInsteadOfBlankOnes() = runComposeUiTest {
        show(samples.home.copy(picks = PicksState()))

        onNodeWithTag("cards").onChildren().assertCountEquals(1)
        val spinner = hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)
        onAllNodes(spinner and hasAnyAncestor(hasTestTag("cards"))).assertCountEquals(1)
    }

    @Test
    fun showMore_whileTheListReloads_showsItIsBusy() = runComposeUiTest {
        show(samples.homeState(rows = samples.coinRows.take(2), status = LoadStatus.Loading))

        val spinner = hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)
        onAllNodes(spinner and hasAnyAncestor(hasTestTag("showMore"))).assertCountEquals(1)
    }

    @Test
    fun pick_loadedButEmpty_saysSoInsteadOfSpinning() = runComposeUiTest {
        val empty = samples.pickState.copy(pick = PickKind.Losers, items = emptyList())
        setContent { ComposeAppTheme { MarketPickContent(empty, MarketPickActions()) } }

        onNodeWithText("Coin not found").assertIsDisplayed()
    }

    @Test
    fun pickStrip_loadedButEmpty_saysSoInsteadOfPlaceholders() = runComposeUiTest {
        show(samples.homeState(pick = PickKind.Losers, picks = emptyList()))

        onNodeWithText("Coin not found").assertIsDisplayed()
    }
}
