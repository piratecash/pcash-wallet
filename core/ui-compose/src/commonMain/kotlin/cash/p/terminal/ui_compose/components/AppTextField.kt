package cash.p.terminal.ui_compose.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.editableText
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.ui_compose.theme.ComposeAppTheme

/**
 * A text field whose text and caret belong to the caller: an edit the caller refuses or rewrites is undone or
 * rewritten in the field too.
 * With [isMasked] it is a single-line password field that never gives its text to the clipboard.
 */
@Composable
fun AppTextField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    textStyle: TextStyle = TextStyle.Default,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    onKeyboardAction: KeyboardActionHandler? = null,
    singleLine: Boolean = false,
    maxLines: Int = Int.MAX_VALUE,
    cursorBrush: Brush = SolidColor(Color.Black),
    isMasked: Boolean = false,
    outputTransformation: OutputTransformation? = null,
    decorator: TextFieldDecorator? = null,
) {
    val link = remember { TextFieldLink(value) }
    // Read here so that every edit recomposes the field: a caller that refused it has nothing new to recompose with.
    val isOutdated = link.agreed != value.withoutComposition()
    SideEffect {
        link.onValueChange = onValueChange
        if (isOutdated) link.show(value.withoutComposition())
    }
    LaunchedEffect(link) { link.reportOtherChanges() }

    // Masked and plain text are two fields: the one that replaces a focused field takes its focus and selection over.
    val focusRequester = remember { FocusRequester() }
    var isFocused by remember { mutableStateOf(false) }
    val replacedSelection = remember(isMasked) { value.selection.takeIf { isFocused } }
    LaunchedEffect(isMasked) {
        replacedSelection?.let {
            focusRequester.requestFocus()
            link.state.edit { selection = it }
        }
    }
    val fieldModifier = modifier.focusRequester(focusRequester).onFocusChanged { isFocused = it.isFocused }

    if (isMasked) {
        BasicSecureTextField(
            state = link.state,
            modifier = fieldModifier.semantics {
                // The library field gives the real password to accessibility services.
                editableText = AnnotatedString("\u2022".repeat(link.state.text.length))
            },
            enabled = enabled,
            inputTransformation = link.reportEdit,
            textStyle = textStyle,
            keyboardOptions = keyboardOptions,
            onKeyboardAction = onKeyboardAction,
            cursorBrush = cursorBrush,
            decorator = decorator,
            textObfuscationMode = TextObfuscationMode.Hidden,
        )
    } else {
        BasicTextField(
            state = link.state,
            modifier = fieldModifier,
            enabled = enabled,
            inputTransformation = link.reportEdit,
            textStyle = textStyle,
            keyboardOptions = keyboardOptions,
            onKeyboardAction = onKeyboardAction,
            lineLimits = if (singleLine) {
                TextFieldLineLimits.SingleLine
            } else {
                TextFieldLineLimits.MultiLine(maxHeightInLines = maxLines)
            },
            cursorBrush = cursorBrush,
            outputTransformation = outputTransformation,
            decorator = decorator,
        )
    }
}

/** The same field for a caller that keeps only the text; the caret stays in the field. */
@Composable
fun AppTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    textStyle: TextStyle = TextStyle.Default,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    onKeyboardAction: KeyboardActionHandler? = null,
    singleLine: Boolean = false,
    maxLines: Int = Int.MAX_VALUE,
    cursorBrush: Brush = SolidColor(Color.Black),
    decorator: TextFieldDecorator? = null,
) {
    var fieldValue by remember { mutableStateOf(TextFieldValue(value)) }
    val shownValue = fieldValue.copy(text = value)
    SideEffect { fieldValue = shownValue }

    AppTextField(
        value = shownValue,
        onValueChange = {
            val isTextChanged = it.text != fieldValue.text
            fieldValue = it
            if (isTextChanged) onValueChange(it.text)
        },
        modifier = modifier,
        enabled = enabled,
        textStyle = textStyle,
        keyboardOptions = keyboardOptions,
        onKeyboardAction = onKeyboardAction,
        singleLine = singleLine,
        maxLines = maxLines,
        cursorBrush = cursorBrush,
        decorator = decorator,
    )
}

/** Keeps [state] and the caller's value in step. */
private class TextFieldLink(initial: TextFieldValue) {
    val state = TextFieldState(initial.text, initial.selection)
    var onValueChange: (TextFieldValue) -> Unit = {}

    /** The last value both sides know about. */
    var agreed by mutableStateOf(shown())
        private set

    /** Called inside the edit: a keyboard action right after a key already finds the new text at the caller. */
    val reportEdit = InputTransformation { report(TextFieldValue(asCharSequence().toString(), selection)) }

    /** Undo and redo change the text past [reportEdit]. */
    suspend fun reportOtherChanges() = snapshotFlow { shown() to agreed }.collect { (shown, _) -> report(shown) }

    fun show(value: TextFieldValue) {
        // An edit that is not reported yet is newer than the caller's value.
        if (shown() != agreed) return
        agreed = value
        val isTextChanged = !state.text.contentEquals(value.text)
        state.edit {
            if (isTextChanged) replace(0, length, value.text)
            selection = value.selection
        }
        // Otherwise undo brings back the text that the caller refused, again and again.
        if (isTextChanged) state.undoState.clearHistory()
    }

    private fun report(value: TextFieldValue) {
        if (value == agreed) return
        agreed = value
        onValueChange(value)
    }

    private fun shown() = TextFieldValue(state.text.toString(), state.selection)
}

private fun TextFieldValue.withoutComposition() = TextFieldValue(text, selection)

@Preview
@Composable
private fun AppTextFieldPreview() {
    ComposeAppTheme {
        Column(modifier = Modifier.padding(16.dp)) {
            AppTextField(value = "Plain text", onValueChange = {})
            AppTextField(value = TextFieldValue("password"), onValueChange = {}, isMasked = true)
        }
    }
}
