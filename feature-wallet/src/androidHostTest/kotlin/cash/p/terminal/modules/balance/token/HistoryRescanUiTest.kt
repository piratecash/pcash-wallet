package cash.p.terminal.modules.balance.token

import android.app.Application
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import cash.p.terminal.modules.balance.token.TokenBalanceModule.HistoryRescanCardState
import cash.p.terminal.modules.balance.token.TokenBalanceModule.HistoryRescanRowState
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class HistoryRescanUiTest {
    @get:Rule val composeTestRule = createComposeRule()

    private var clicks = 0

    @Test
    fun historyRescanSection_available_namesNetworkAndIsClickable() {
        setSection(HistoryRescanRowState.Available)

        composeTestRule.onNodeWithText("history of Ethereum", substring = true).assertExists()
        composeTestRule.onNodeWithText("Rescan history").performClick()

        assertEquals(1, clicks)
    }

    @Test
    fun historyRescanSection_running_ignoresClick() = assertNotClickable(
        HistoryRescanRowState.Running, "Rescanning…", "history of Ethereum"
    )

    @Test
    fun historyRescanSection_awaitingSync_ignoresClickAndExplains() = assertNotClickable(
        HistoryRescanRowState.AwaitingSync, "Rescan history", "Available after synchronization is complete."
    )

    @Test
    fun historyRescanSection_offline_ignoresClickAndExplains() = assertNotClickable(
        HistoryRescanRowState.Offline, "Rescan history", "Not available in offline mode"
    )

    @Test
    fun historyRescanCard_failed_retryCallsOnRetry() {
        setCard(HistoryRescanCardState.Failed(retryEnabled = true))

        composeTestRule.onNodeWithText("Couldn't rescan").assertExists()
        composeTestRule.onNodeWithText("Try Again").performClick()

        assertEquals(1, clicks)
    }

    @Test
    fun historyRescanCard_retryDisabled_ignoresClick() {
        setCard(HistoryRescanCardState.Failed(retryEnabled = false))

        composeTestRule.onNodeWithText("Try Again").performClick()

        assertEquals(0, clicks)
    }

    @Test
    fun historyRescanCard_running_hasNoRetry() {
        setCard(HistoryRescanCardState.Running)

        composeTestRule.onNodeWithText("Rescanning history…").assertExists()
        composeTestRule.onNodeWithText("Try Again").assertDoesNotExist()
    }

    private fun assertNotClickable(row: HistoryRescanRowState, title: String, description: String) {
        setSection(row)

        composeTestRule.onNodeWithText(description, substring = true).assertExists()
        composeTestRule.onNodeWithText(title).performClick()

        assertEquals(0, clicks)
    }

    private fun setSection(row: HistoryRescanRowState) = composeTestRule.setContent {
        ComposeAppTheme { HistoryRescanSection(row = row, blockchainName = "Ethereum", onClick = { clicks++ }) }
    }

    private fun setCard(state: HistoryRescanCardState) = composeTestRule.setContent {
        ComposeAppTheme { HistoryRescanCard(state, onRetry = { clicks++ }) }
    }
}
