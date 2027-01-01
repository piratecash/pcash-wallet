package cash.p.terminal.ui.compose.components.swapinput

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import cash.p.terminal.modules.amount.SatsVisualTransformation
import cash.p.terminal.modules.multiswap.SwapInputMode
import cash.p.terminal.modules.premium.previewNumberFormatter
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class)
class SwapPairInputTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val emptySide = PairInputSide(
        label = "You pay",
        token = null,
        coinText = "",
        fiatText = "",
        fiatSymbol = "$",
        fiatCode = "USD",
        fiatEditable = false,
        priceText = null,
        badge = null,
        coinError = false,
        fiatError = false,
        blockError = false,
        pending = false,
    )

    private fun setContent(
        top: PairInputSide,
        bottom: PairInputSide = emptySide.copy(label = "You get"),
        clearVisible: Boolean = false,
        topFocusRequester: FocusRequester = FocusRequester(),
        onFocusChange: (PairSide, SwapInputMode, Boolean) -> Unit = { _, _, _ -> },
        onText: (PairSide, SwapInputMode, String) -> Unit = { _, _, _ -> },
    ) {
        composeRule.setContent {
            ComposeAppTheme {
                SwapPairInput(
                    top = top,
                    bottom = bottom,
                    maxEnabled = true,
                    clearVisible = clearVisible,
                    intermediateToken = null,
                    callbacks = SwapPairInputCallbacks(onText, {}, onFocusChange, {}, {}, {}),
                    topFocusRequester = topFocusRequester,
                )
            }
        }
    }

    @Test
    fun typing_inTopField_sendsTextWithSideAndMode() {
        val events = mutableListOf<Triple<PairSide, SwapInputMode, String>>()
        setContent(top = emptySide) { side, mode, text -> events += Triple(side, mode, text) }

        composeRule.onNodeWithContentDescription("You pay").performTextInput("12")

        assertEquals(Triple(PairSide.Top, SwapInputMode.Token, "12"), events.last())
    }

    @Test
    fun selectionChange_sameText_doesNotSendText() {
        val events = mutableListOf<String>()
        setContent(top = emptySide.copy(coinText = "12")) { _, _, text -> events += text }

        composeRule.onNodeWithContentDescription("You pay").performTextInputSelection(TextRange(0, 1))

        assertEquals(emptyList<String>(), events)
    }

    @Test
    fun topFocusRequester_bottomFocused_movesFocusToTopField() {
        val requester = FocusRequester()
        setContent(top = emptySide, topFocusRequester = requester)
        composeRule.onNodeWithContentDescription("You get").performClick()

        composeRule.runOnIdle { requester.requestFocus() }

        composeRule.onNodeWithContentDescription("You pay").assertIsFocused()
    }

    @Test
    fun externalTextChange_replacesFieldContent() {
        val top = mutableStateOf(emptySide.copy(coinText = "1"))
        composeRule.setContent {
            ComposeAppTheme {
                SwapPairInput(
                    top = top.value,
                    bottom = emptySide.copy(label = "You get"),
                    maxEnabled = true,
                    clearVisible = false,
                    intermediateToken = null,
                    callbacks = SwapPairInputCallbacks({ _, _, _ -> }, {}, { _, _, _ -> }, {}, {}, {}),
                )
            }
        }

        top.value = emptySide.copy(coinText = "250")

        composeRule.onNodeWithText("250").assertIsDisplayed()
    }

    @Test
    fun sameTextUpdate_existingSelection_isPreserved() {
        val top = mutableStateOf(emptySide.copy(coinText = "12345"))
        composeRule.setContent {
            ComposeAppTheme {
                SwapPairInput(
                    top = top.value,
                    bottom = emptySide.copy(label = "You get"),
                    maxEnabled = true,
                    clearVisible = false,
                    intermediateToken = null,
                    callbacks = SwapPairInputCallbacks({ _, _, _ -> }, {}, { _, _, _ -> }, {}, {}, {}),
                )
            }
        }
        val field = composeRule.onNodeWithContentDescription("You pay")
        field.performClick()
        field.performTextInputSelection(TextRange(0, 0))
        field.performTextInputSelection(TextRange(1, 3))

        top.value = top.value.copy(fiatText = "5", pending = true)
        composeRule.waitForIdle()

        val selection = field.fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange]
        assertEquals(TextRange(1, 3), selection)
    }

    @Test
    fun clearButton_emptyFields_isHidden() {
        setContent(top = emptySide, clearVisible = false)

        composeRule.onNodeWithTag(CLEAR_TEST_TAG).assertDoesNotExist()
    }

    @Test
    fun clearButton_filledFields_isShown() {
        setContent(top = emptySide.copy(coinText = "1"), clearVisible = true)

        composeRule.onNodeWithTag(CLEAR_TEST_TAG).assertIsDisplayed()
    }

    private val fiatDescription = "You pay, amount in USD"

    @Test
    fun typing_inFiatField_sendsTextWithFiatMode() {
        val events = mutableListOf<Triple<PairSide, SwapInputMode, String>>()
        setContent(top = emptySide.copy(fiatEditable = true)) { side, mode, text -> events += Triple(side, mode, text) }

        composeRule.onNodeWithContentDescription(fiatDescription).performTextInput("5")

        assertEquals(Triple(PairSide.Top, SwapInputMode.Fiat, "5"), events.last())
    }

    @Test
    fun fiatField_noRate_isDisabledAndCoinFieldStaysEnabled() {
        setContent(top = emptySide.copy(fiatEditable = false))

        composeRule.onNodeWithContentDescription(fiatDescription).assertIsNotEnabled()
        composeRule.onNodeWithContentDescription("You pay").assertIsEnabled()
    }

    @Test
    fun focus_fieldsOfTopBlock_reportsSideAndMode() {
        val events = mutableListOf<Triple<PairSide, SwapInputMode, Boolean>>()
        setContent(
            top = emptySide.copy(fiatEditable = true),
            onFocusChange = { side, mode, focused -> events += Triple(side, mode, focused) },
        )

        composeRule.onNodeWithContentDescription(fiatDescription).performClick()

        assertTrue(events.contains(Triple(PairSide.Top, SwapInputMode.Fiat, true)))
    }

    @Test
    fun longCoinAmount_scrollsInsideItsField_keepsLayoutFocusAndCaret() {
        val top = mutableStateOf(emptySide.copy(coinText = "123", fiatEditable = true))
        composeRule.setContent {
            ComposeAppTheme {
                SwapPairInput(
                    top = top.value,
                    bottom = emptySide.copy(label = "You get"),
                    maxEnabled = true,
                    clearVisible = false,
                    intermediateToken = null,
                    callbacks = SwapPairInputCallbacks(
                        { _, _, text -> top.value = top.value.copy(coinText = text) },
                        {}, { _, _, _ -> }, {}, {}, {},
                    ),
                )
            }
        }
        val coin = composeRule.onNodeWithContentDescription("You pay")
        coin.performClick()
        val boundsBefore = coin.getBoundsInRoot()

        coin.performTextInput("45678901234567890123456789012345678901234567890")
        coin.assertIsFocused()
        coin.performTextInput("1")

        coin.assertIsFocused()
        assertTrue(top.value.coinText.endsWith("1"))
        val caret = coin.fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange].end
        assertEquals(top.value.coinText.length, caret)
        assertEquals(boundsBefore, coin.getBoundsInRoot())
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp")
    fun longSatsAmount_narrowScreen_fitsTogetherWithItsUnit() {
        val sats = SatsVisualTransformation(previewNumberFormatter(), "sats", Color.Gray)
        setContent(emptySide.copy(coinText = "2100000000000000", sats = sats))

        val field = composeRule.onNodeWithContentDescription("You pay, amount in sats").fetchSemanticsNode()
        val layouts = mutableListOf<TextLayoutResult>()
        field.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)

        val unit = composeRule.onNodeWithText(" sats", useUnmergedTree = true).fetchSemanticsNode()

        assertEquals("2,100,000,000,000,000", layouts.single().layoutInput.text.text)
        assertTrue(layouts.single().size.width + unit.size.width <= field.size.width)
    }

    @Test
    fun switchButton_topFiatFocused_staysAtLeast8dpBelowTheFiatAmount() {
        setContent(top = emptySide.copy(fiatEditable = true, fiatText = "120"))
        val fiat = composeRule.onNodeWithContentDescription(fiatDescription)
        fiat.performClick()
        val layouts = mutableListOf<TextLayoutResult>()
        fiat.fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        val textHeight = with(composeRule.density) { layouts.first().size.height.toDp() }
        val field = fiat.getBoundsInRoot()
        // The amount is centred vertically in its field
        val textBottom = field.bottom - (field.bottom - field.top - textHeight) / 2

        val gap = composeRule.onNodeWithContentDescription("Switch pair").getBoundsInRoot().top - textBottom

        assertTrue("gap was $gap", gap >= 8.dp)
    }
}
