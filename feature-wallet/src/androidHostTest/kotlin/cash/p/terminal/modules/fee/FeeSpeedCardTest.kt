package cash.p.terminal.modules.fee

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import cash.p.terminal.core.providers.FeeSpeed
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class FeeSpeedCardTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val events = mutableListOf<Any>()
    private val state = FeeSpeedUiState(
        selectedSpeed = FeeSpeed.Standard,
        feeRate = "0.837",
        fee = STANDARD_FEE,
        options = listOf(
            FeeSpeedOption(FeeSpeed.Slow, "0.375", SLOW_FEE),
            FeeSpeedOption(FeeSpeed.Standard, "0.837", STANDARD_OPTION_FEE),
        ),
        choiceEnabled = true,
        expanded = true,
    )

    @Test
    fun card_expanded_marksSelectedAndReportsChoice() {
        setContent(state)

        composeTestRule.onNodeWithText(STANDARD_OPTION_FEE).assertIsSelected()
        composeTestRule.onNodeWithText(SLOW_FEE).assertIsNotSelected().performClick()

        assertEquals(listOf<Any>(FeeSpeed.Slow), events)
    }

    @Test
    fun card_collapsed_hidesOptionsAndTogglesOnClick() {
        setContent(state.copy(expanded = false))

        composeTestRule.onNodeWithText(SLOW_FEE).assertDoesNotExist()
        composeTestRule.onNodeWithText(STANDARD_FEE).performClick()

        assertEquals(listOf<Any>(TOGGLE), events)
    }

    @Test
    fun card_closed_foldsGradually() {
        var current by mutableStateOf(state)
        setContent { current }
        composeTestRule.mainClock.autoAdvance = false

        current = state.copy(expanded = false)
        composeTestRule.mainClock.advanceTimeBy(100)
        composeTestRule.onNodeWithText(SLOW_FEE).assertExists()

        composeTestRule.mainClock.advanceTimeBy(500)
        composeTestRule.onNodeWithText(SLOW_FEE).assertDoesNotExist()
    }

    @Test
    fun card_automaticRate_showsFeeWithoutChoice() {
        setContent(state.copy(choiceEnabled = false, selectedSpeed = null))

        composeTestRule.onNodeWithText(STANDARD_FEE).assertIsDisplayed().performClick()
        composeTestRule.onNodeWithText(SLOW_FEE).assertDoesNotExist()

        assertEquals(emptyList<Any>(), events)
    }

    @Test
    fun card_loading_showsProgressInsteadOfFee() {
        var current by mutableStateOf(state.copy(expanded = false, loading = true))
        setContent { current }
        val progress = composeTestRule.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate))

        progress.assertIsDisplayed()
        composeTestRule.onNodeWithText(STANDARD_FEE).assertDoesNotExist()

        current = current.copy(loading = false)
        composeTestRule.onNodeWithText(STANDARD_FEE).assertIsDisplayed()
        progress.assertDoesNotExist()
    }

    @Test
    fun card_balanceHidden_hidesEveryFee() {
        setContent(state, balanceHidden = true)

        composeTestRule.onNodeWithText(STANDARD_FEE).assertDoesNotExist()
        composeTestRule.onNodeWithText(SLOW_FEE).assertDoesNotExist()
    }

    private fun setContent(state: FeeSpeedUiState, balanceHidden: Boolean = false) =
        setContent(balanceHidden) { state }

    private fun setContent(balanceHidden: Boolean = false, state: () -> FeeSpeedUiState) = composeTestRule.setContent {
        ComposeAppTheme {
            FeeSpeedCard(
                state = state(),
                balanceHidden = balanceHidden,
                onToggle = { events += TOGGLE },
                onSelect = { events += it },
                onManualClick = {},
            )
        }
    }

    private companion object {
        const val STANDARD_FEE = "0.00000118 BTC"
        const val STANDARD_OPTION_FEE = "0.00000119 BTC"
        const val SLOW_FEE = "0.00000053 BTC"
        const val TOGGLE = "toggle"
    }
}
