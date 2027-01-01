package cash.p.terminal.ui_compose.components

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import cash.p.terminal.ui.compose.components.FormsInput
import cash.p.terminal.ui.compose.components.TextPreprocessor
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class AppTextFieldDesktopTest {
    private var text by mutableStateOf("")
    private val reported = mutableListOf<String>()

    @Test
    fun typing_callerRefusesCharacter_fieldShowsOnlyAcceptedText() = showText(::digitsOnly) {
        type("1a2")

        assertField("12", caret = 2)
        assertEquals("12", text)
    }

    @Test
    fun typing_severalKeysInOneFrame_noneIsLost() = showText({ it.replace(',', '.') }) {
        val insertText = config()[SemanticsActions.InsertTextAtCursor]
        runOnIdle { "1,25".forEach { insertText.action?.invoke(AnnotatedString(it.toString())) } }
        waitForIdle()

        assertField("1.25", caret = 4)
        assertEquals("1.25", text)
    }

    @Test
    fun undo_afterRefusedCharacter_doesNotBringItBack() = showText(::digitsOnly) {
        type("12a3")
        repeat(2) { undo() }

        assertField("12", caret = 2)
        assertEquals(1, reported.count { it == "12a" })
    }

    @Test
    fun typing_callerRewritesTextInTheMiddle_caretStays() = showText({ it.replace(',', '.') }, start = "1234") {
        moveCaret(2)
        type(",5")

        assertField("12.534", caret = 4)
    }

    @Test
    fun callerChangesText_whileEdited_fieldShowsItAndTypingContinues() = showText({ it }, start = "12") {
        moveCaret(2)
        type("3")
        runOnIdle { text = "77" }
        waitForIdle()
        type("8")

        assertField("778", caret = 3)
        assertEquals(listOf("123", "778"), reported)
    }

    @Test
    fun keyboardAction_rightAfterTheLastKey_callerAlreadyHasTheText() {
        var submitted: String? = null
        showContent({
            AppTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                onKeyboardAction = { submitted = text },
            )
        }) {
            val insertText = config()[SemanticsActions.InsertTextAtCursor]
            val submit = config()[SemanticsActions.OnImeAction]
            runOnIdle {
                insertText.action?.invoke(AnnotatedString("42"))
                submit.action?.invoke()
                assertEquals("42", submitted)
            }
        }
    }

    @Test
    fun selection_callerMovesCaret_fieldFollows() {
        var value by mutableStateOf(TextFieldValue("1234"))
        showContent({
            AppTextField(value = value, onValueChange = { value = it.copy(selection = TextRange(it.text.length)) })
        }) {
            moveCaret(1)

            assertField("1234", caret = 4)
        }
    }

    @Test
    fun formsInput_tooLongText_oldTextStays() {
        showContent({ FormsInput(hint = "", maxLength = 3, onValueChange = reported::add) }) {
            type("12345")
            assertField("123", caret = 3)
        }
        showContent({ FormsInput(hint = "", maxBytes = 5, onValueChange = reported::add) }) {
            type("яяя")
            assertField("яя", caret = 2)
        }
    }

    @Test
    fun formsInput_textPreprocessor_processedTextIsShownAndReported() {
        val dotForComma = object : TextPreprocessor {
            override fun process(text: String) = text.replace(',', '.')
        }
        showContent({ FormsInput(hint = "", textPreprocessor = dotForComma, onValueChange = reported::add) }) {
            type("1,5")

            assertField("1.5", caret = 3)
            assertEquals("1.5", reported.last())
        }
    }

    @Test
    fun formsInput_masked_showsDotsAndReportsText() =
        showContent({ FormsInput(hint = "", isMasked = true, singleLine = true, onValueChange = reported::add) }) {
            type("Ab1")

            assertField("•••", caret = 3)
            assertEquals("Ab1", reported.last())
        }

    @Test
    fun password_hidden_isNotGivenOutAsTextOrToClipboard() = showPassword {
        type("Secret1")
        field().performTextInputSelection(TextRange(0, 7))

        assertEquals("•••••••", config()[SemanticsProperties.EditableText].text)
        assertFalse(SemanticsActions.CopyText in config())
        assertEquals("Secret1", reported.last())
    }

    @Test
    fun masking_switchedWhileEdited_keepsFocusSelectionAndTyping() {
        var isMasked by mutableStateOf(true)
        var value by mutableStateOf(TextFieldValue(""))
        showContent({
            AppTextField(value = value, onValueChange = { value = it }, singleLine = true, isMasked = isMasked)
        }) {
            type("Ab12")
            field().performTextInputSelection(TextRange(1, 3))
            runOnIdle { isMasked = false }
            field().assertIsFocused()
            assertField("Ab12", TextRange(1, 3))

            type("x")
            runOnIdle { isMasked = true }

            field().assertIsFocused()
            assertField("•••", caret = 2)
            assertEquals("Ax2", value.text)
        }
    }

    @Test
    fun password_shown_canBeCopied() = showPassword {
        type("Ab1")
        clickEye()
        field().performTextInputSelection(TextRange(0, 3))

        assertTrue(SemanticsActions.CopyText in config())
    }

    private fun digitsOnly(text: String) = text.takeIf { it.all(Char::isDigit) }

    private fun showText(accept: (String) -> String?, start: String = "", block: ComposeUiTest.() -> Unit) {
        text = start
        showContent({
            AppTextField(
                value = text,
                onValueChange = {
                    reported += it
                    text = accept(it) ?: text
                },
            )
        }, block)
    }

    private fun showPassword(block: ComposeUiTest.() -> Unit) =
        showContent({ FormsInputPassword(hint = "", onValueChange = reported::add) }, block)

    private fun showContent(content: @Composable () -> Unit, block: ComposeUiTest.() -> Unit) = runComposeUiTest {
        setContent { ComposeAppTheme { content() } }
        block()
    }

    private fun ComposeUiTest.field() = onNode(hasSetTextAction())

    private fun ComposeUiTest.config(): SemanticsConfiguration = field().fetchSemanticsNode().config

    private fun ComposeUiTest.type(keys: String) = keys.forEach {
        field().performTextInput(it.toString())
        waitForIdle()
    }

    private fun ComposeUiTest.moveCaret(offset: Int) {
        field().performTextInputSelection(TextRange(offset))
        waitForIdle()
    }

    private fun ComposeUiTest.undo() {
        val modifier = if (System.getProperty("os.name").startsWith("Mac")) Key.MetaLeft else Key.CtrlLeft
        field().performKeyInput { withKeyDown(modifier) { pressKey(Key.Z) } }
        waitForIdle()
    }

    private fun ComposeUiTest.clickEye() {
        onNode(hasClickAction() and !hasSetTextAction()).performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.assertField(shown: String, caret: Int) = assertField(shown, TextRange(caret))

    private fun ComposeUiTest.assertField(shown: String, selection: TextRange) {
        assertEquals(shown, config()[SemanticsProperties.EditableText].text)
        assertEquals(selection, config().getOrNull(SemanticsProperties.TextSelectionRange))
    }
}
