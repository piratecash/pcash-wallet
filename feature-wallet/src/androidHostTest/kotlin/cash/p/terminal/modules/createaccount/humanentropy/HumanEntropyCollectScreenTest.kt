package cash.p.terminal.modules.createaccount.humanentropy

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.rememberNavigationEventDispatcherOwner
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import io.horizontalsystems.hdwalletkit.Mnemonic
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The list is about 424 dp high here: a 640 dp phone with 3-button navigation. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "en-w360dp-h570dp")
class HumanEntropyCollectScreenTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private var uiState by mutableStateOf(HumanEntropyUiState())

    @Test
    fun collectScreen_outcomesAdded_neverMovesInput() {
        setContent(HumanEntropyUiState(source = HumanEntropySource.DieD16))

        assertInputStaysInPlace((0..40).toList()) {
            composeTestRule.onNodeWithText("of 32 outcomes").assertIsDisplayed()
        }
    }

    @Test
    fun collectScreen_cardScrolledAway_keepsInputPinnedAndLastOutcomeVisible() {
        setContent(HumanEntropyUiState(source = HumanEntropySource.Coin, entries = listOf(0)))
        scrollCardAway()

        assertInputStaysInPlace((1..60) + (59 downTo 1)) { count ->
            composeTestRule.onNodeWithText("$count of 128").assertIsDisplayed()
            composeTestRule.onAllNodesWithText("$count").onLast().assertIsDisplayed()
        }
    }

    @Test
    fun collectScreen_extraOutcomeNeeded_showsAlertOverLongHistory() {
        setContent(HumanEntropyUiState(source = HumanEntropySource.DieD6, entries = List(50) { 5 }))
        composeTestRule.onNodeWithText("fell just short", substring = true).assertIsDisplayed()
        scrollCardAway()

        composeTestRule.onNodeWithText("fell just short", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("Undo last").assertIsDisplayed()
    }

    @Test
    fun collectScreen_numberSource_showsLastOutcomeAsEntered() {
        setContent(HumanEntropyUiState(source = HumanEntropySource.CustomDie(100), entries = List(15) { 41 }))

        composeTestRule.onNodeWithText("last: 42", substring = true).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "en-w360dp-h450dp")
    fun collectScreen_numbersTypedIntoFocusedField_keepsInputInPlace() {
        setContent(HumanEntropyUiState(source = HumanEntropySource.CustomDie(100), entries = List(12) { 0 }))
        scrollCardAway()
        val pinnedTop = inputTop()
        composeTestRule.onNode(hasSetTextAction()).performClick()

        assertInputStaysInPlace((13..19).toList()) {
            uiState = uiState.copy(numericOutcomeInput = "42")
        }
        assertEquals(pinnedTop, inputTop())
    }

    @Test
    @Config(qualifiers = "en-w360dp-h400dp")
    fun collectScreen_inputTallerThanScreen_undoAndStartOverReachable() {
        val source = HumanEntropySource.Cards(CardDeckSize.Deck52, withReplacement = false)
        setContent(
            HumanEntropyUiState(source = source, entries = (51 downTo 3).toList()),
            strength = Mnemonic.EntropyStrength.High,
        )
        scrollCardAway()
        composeTestRule.onNodeWithText("Undo last").performScrollTo().assertIsDisplayed()

        uiState = uiState.copy(entries = uiState.entries + 2)

        composeTestRule.onNodeWithText("The deck is exhausted", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("Start over").assertIsDisplayed()
    }

    @Test
    fun collectScreen_deckExhausted_keepsRestartUndoAndLastCardVisible() {
        setContent(
            HumanEntropyUiState(
                source = HumanEntropySource.Cards(CardDeckSize.Deck52, withReplacement = false),
                entries = (51 downTo 2).toList(),
            ),
            strength = Mnemonic.EntropyStrength.High,
        )

        composeTestRule.onNodeWithText("The deck is exhausted", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("Start over").assertIsDisplayed()
        composeTestRule.onNodeWithText("Undo last").assertIsDisplayed()
        composeTestRule.onNodeWithText("last: A♦", substring = true).assertIsDisplayed()
    }

    private fun scrollCardAway() {
        composeTestRule.onNode(hasScrollToIndexAction()).performScrollToIndex(3)
    }

    private fun inputTop() = composeTestRule.onNodeWithText("Undo last").getUnclippedBoundsInRoot().top

    private fun assertInputStaysInPlace(counts: List<Int>, onEach: (Int) -> Unit = {}) {
        val positions = counts.map { count ->
            uiState = uiState.copy(entries = List(count) { 0 }, numericOutcomeInput = "")
            composeTestRule.waitForIdle()
            onEach(count)
            inputTop()
        }
        assertEquals(1, positions.distinct().size)
    }

    private fun setContent(
        state: HumanEntropyUiState,
        strength: Mnemonic.EntropyStrength = Mnemonic.EntropyStrength.Default,
    ) {
        uiState = state
        composeTestRule.setContent {
            ComposeAppTheme {
                CompositionLocalProvider(
                    LocalNavigationEventDispatcherOwner provides rememberNavigationEventDispatcherOwner(parent = null),
                ) {
                    HumanEntropyCollectScreen(
                        uiState = uiState,
                        strength = strength,
                        onAction = {},
                        onReviewClick = {},
                        onConfirmReset = {},
                        onBackClick = {},
                    )
                }
            }
        }
    }
}
