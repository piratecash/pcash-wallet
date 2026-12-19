package cash.p.terminal.featureStacking.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import cash.p.terminal.featureStacking.ui.calculatorScreen.CalculatorActions
import cash.p.terminal.featureStacking.ui.calculatorScreen.CalculatorUIState
import cash.p.terminal.featureStacking.ui.staking.CalculatorSheet
import cash.p.terminal.featureStacking.ui.staking.StackingType
import cash.p.terminal.featureStacking.ui.stackingCoinScreen.MasternodePoolCard
import cash.p.terminal.featureStacking.ui.stackingCoinScreen.NoOpStackingCoinActions
import cash.p.terminal.featureStacking.ui.stackingCoinScreen.StackingCoinActions
import cash.p.terminal.featureStacking.ui.stackingCoinScreen.StackingCoinScreenContent
import cash.p.terminal.featureStacking.ui.stackingCoinScreen.StakingHistoryCard
import cash.p.terminal.featureStacking.ui.stackingCoinScreen.StakingHistoryUi
import cash.p.terminal.featureStacking.ui.stackingCoinScreen.StakingPayoutStage
import cash.p.terminal.featureStacking.ui.stackingCoinScreen.StakingPoolUi
import cash.p.terminal.featureStacking.ui.stackingCoinScreen.StakingScreenKind
import cash.p.terminal.featureStacking.ui.stackingCoinScreen.previewPayoutRows
import cash.p.terminal.featureStacking.ui.stackingCoinScreen.previewPirateActive
import cash.p.terminal.premium.domain.usecase.PremiumType
import cash.p.terminal.resources.Button_Retry
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.buy_to_activate_premium
import cash.p.terminal.resources.staking_pool_title
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import kotlinx.coroutines.runBlocking
import org.jetbrains.compose.resources.getString
import org.junit.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class StakingUiDesktopTest {

    @Test
    fun calculatorSheet_balanceHiddenWhileOpen_reopensWithExampleAmount() = runComposeUiTest {
        val opened = mutableListOf<Pair<StackingType, String>>()
        var coinState by mutableStateOf(previewPirateActive().copy(calculatorPrefill = "123456"))
        val actions = CalculatorActions(onOpen = { type, amount -> opened += type to amount }, onValueChange = {})
        setContent {
            ComposeAppTheme { CalculatorSheet(CalculatorUIState(), actions, coinState, onDismiss = {}) }
        }
        waitForIdle()
        assertEquals(emptyList(), opened)

        coinState = previewPirateActive(hidden = true).copy(calculatorPrefill = "10000")
        waitForIdle()

        assertEquals(listOf(StackingType.PCASH to "10000"), opened)
    }

    @Test
    fun historyCard_sentOnAnotherDay_showsWholeDateAndMinutes() = runComposeUiTest {
        val row = previewPayoutRows().first { it.stage == StakingPayoutStage.CONFIRMED }
            .copy(sentTime = "19 Dec, 10:11:12")
        setContent {
            ComposeAppTheme { StakingHistoryCard(row, false, {}, NoOpStackingCoinActions, StackingType.WDASH) }
        }

        onNodeWithText("19 Dec, 10:11", useUnmergedTree = true).assertExists()
    }

    @Test
    fun emptyCoin_premiumAlreadyActive_hasNoPremiumHint() = runComposeUiTest {
        val hint = runBlocking { getString(Res.string.buy_to_activate_premium) }
        val noCoins = emptyPirate().copy(screen = StakingScreenKind.NO_COINS)
        var uiState by mutableStateOf(noCoins.copy(premiumType = PremiumType.NONE))
        setContent { ComposeAppTheme { StackingCoinScreenContent(uiState, NoOpStackingCoinActions) } }
        onNodeWithText(hint).assertExists()

        uiState = uiState.copy(premiumType = PremiumType.PIRATE)
        waitForIdle()

        onNodeWithText(hint).assertDoesNotExist()
    }

    @Test
    fun history_firstPageHasNothingToShow_asksForNextPage() = runComposeUiTest {
        var requests = 0
        val actions = object : StackingCoinActions by NoOpStackingCoinActions {
            override fun onLoadMoreHistory() {
                requests++
            }
        }
        val uiState = emptyPirate().copy(history = StakingHistoryUi(canLoadMore = true))
        setContent { ComposeAppTheme { StackingCoinScreenContent(uiState, actions) } }
        waitForIdle()

        assertEquals(1, requests)
    }

    private fun emptyPirate() =
        previewPirateActive().copy(notice = null, summary = null, chart = null, history = StakingHistoryUi())

    @Test
    fun poolCard_loadFailed_sheetOpensWithRetry() = runComposeUiTest {
        var retries = 0
        setContent { ComposeAppTheme { MasternodePoolCard(StakingPoolUi.Error, onRetry = { retries++ }) } }
        val retry = runBlocking { getString(Res.string.Button_Retry) }
        onAllNodesWithText(retry).assertCountEquals(1)

        onNodeWithText(runBlocking { getString(Res.string.staking_pool_title) }).performClick()
        waitForIdle()

        onAllNodesWithText(retry).assertCountEquals(2)
        onAllNodesWithText(retry).onLast().performClick()
        assertEquals(1, retries)
    }
}
