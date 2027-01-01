package cash.p.terminal.modules.restoreaccount.restoremnemonic

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.input.TextFieldValue
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
class PhraseInputFieldDesktopTest {

    @Test
    fun invalidWords_areHighlighted() =
        assertEquals(listOf("wrongg", "figgy"), highlighted("apple wrongg cherry figgy", listOf(6..11, 20..24)))

    @Test
    fun invalidWords_rangesOfLongerText_areIgnored() =
        assertEquals(listOf("apple"), highlighted("apple", listOf(0..4, 6..11)))

    @Test
    fun invalidWords_changeWhileTyping_keyboardIsNotRestarted() = runComposeUiTest {
        var keyboardStarts = 0
        var value by mutableStateOf(TextFieldValue(""))
        setContent {
            ComposeAppTheme {
                InterceptPlatformTextInput({ request, next -> keyboardStarts++; next.startInputMethod(request) }) {
                    Phrase(value, listOfNotNull(value.text.indices.takeUnless { it.isEmpty() })) { value = it }
                }
            }
        }
        "wrongg".forEach {
            onNode(hasSetTextAction()).performTextInput(it.toString())
            waitForIdle()
        }

        assertEquals("wrongg", value.text)
        assertEquals(1, keyboardStarts)
    }

    private fun highlighted(text: String, invalidWordRanges: List<IntRange>): List<String> {
        val layouts = mutableListOf<TextLayoutResult>()
        runComposeUiTest {
            setContent {
                ComposeAppTheme {
                    Phrase(TextFieldValue(text), invalidWordRanges) {}
                }
            }
            val field = onNode(hasSetTextAction()).fetchSemanticsNode()
            runOnIdle { field.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts) }
        }
        val shown = layouts.single().layoutInput.text
        return shown.spanStyles.map { shown.text.substring(it.start, it.end) }
    }

    @Composable
    private fun Phrase(
        value: TextFieldValue,
        invalidWordRanges: List<IntRange>,
        onValueChange: (TextFieldValue) -> Unit,
    ) = PhraseInputField(
        textState = value,
        invalidWordRanges = invalidWordRanges,
        isError = true,
        onValueChange = onValueChange,
        onTextReplace = {},
        onScanClick = {},
        onFocusChange = {},
    )
}
