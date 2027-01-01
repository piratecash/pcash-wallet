package cash.p.terminal.modules.amount

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.NativeClipboard
import androidx.compose.ui.platform.asAwtTransferable
import androidx.compose.ui.semantics.AccessibilityAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import java.awt.datatransfer.DataFlavor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
class AmountFieldDesktopTest {
    private val clipboard = FakeClipboard()
    private var amount by mutableStateOf(TextFieldValue(""))

    @Test
    fun unit_followsTheNumberWithoutGap() = listOf("1", "1240000").forEach { text ->
        showField(text) {
            val layouts = mutableListOf<TextLayoutResult>()
            val field = onNode(hasSetTextAction()).fetchSemanticsNode()
            runOnIdle { field.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts) }
            val numberEnd = field.boundsInRoot.left + layouts.single().getLineRight(0)
            val unitStart = onNodeWithText(" sats", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.left

            assertTrue(unitStart - numberEnd in -1f..1f, "$text: the gap is ${unitStart - numberEnd}")
        }
    }

    @Test
    fun typing_insideTheGroupedNumber_digitLandsAtTheCaret() = showField("1240000") {
        onNode(hasSetTextAction()).performTextInputSelection(TextRange("124".length))
        onNode(hasSetTextAction()).performTextInput("9")
        waitForIdle()

        assertEquals("12490000", amount.text)
        val shown = onNode(hasSetTextAction()).fetchSemanticsNode().config[SemanticsProperties.EditableText].text
        assertEquals("12,490,000", shown)
    }

    @Test
    fun copy_groupedNumber_clipboardHasOnlyDigits() = showField("1240000") {
        copyAll()

        assertEquals("1240000", clipboard.text)
    }

    @Test
    fun cut_amountWithDecimalPoint_pointStays() = showField("12345678.9") {
        copyAll(SemanticsActions.CutText)

        assertEquals("12345678.9", clipboard.text)
        assertEquals("", amount.text)
    }

    @Test
    fun cut_groupedNumber_clipboardHasOnlyDigits() = showField("1240000") {
        copyAll(SemanticsActions.CutText)

        assertEquals("1240000", clipboard.text)
        assertEquals("", amount.text)
    }

    private fun ComposeUiTest.copyAll(
        action: SemanticsPropertyKey<AccessibilityAction<() -> Boolean>> = SemanticsActions.CopyText,
    ) {
        onNode(hasSetTextAction()).performTextInputSelection(TextRange(0, amount.text.length))
        onNode(hasSetTextAction()).performSemanticsAction(action)
        waitForIdle()
    }

    private fun showField(text: String, block: ComposeUiTest.() -> Unit) = runComposeUiTest {
        amount = TextFieldValue(text)
        setContent {
            ComposeAppTheme {
                val sats = previewSatsTransformation()
                CompositionLocalProvider(LocalClipboard provides clipboard) {
                    AmountField(
                        value = amount,
                        onValueChange = { amount = it },
                        sats = sats,
                        keyboardType = KeyboardType.Number,
                        textStyle = TextStyle.Default,
                        decorator = { innerTextField -> innerTextField() },
                    )
                }
            }
        }
        block()
    }
}

@OptIn(ExperimentalComposeUiApi::class)
private class FakeClipboard : Clipboard {
    private var entry: ClipEntry? = null
    val text get() = entry?.asAwtTransferable?.getTransferData(DataFlavor.stringFlavor)

    override val nativeClipboard: NativeClipboard get() = error("Not used")
    override suspend fun getClipEntry() = entry
    override suspend fun setClipEntry(clipEntry: ClipEntry?) {
        entry = clipEntry
    }
}
