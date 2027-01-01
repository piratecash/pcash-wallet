package cash.p.terminal.ui.compose.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.rememberQrScannerLauncher
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ic_delete_20
import cash.p.terminal.ui_compose.components.body_grey
import cash.p.terminal.ui_compose.components.FormsCaution
import cash.p.terminal.ui_compose.components.formsFrame
import cash.p.terminal.ui_compose.components.FormsIconButton
import cash.p.terminal.ui_compose.components.FormsPasteButton
import cash.p.terminal.ui_compose.components.FormsScanButton
import cash.p.terminal.ui_compose.components.FormsStateIcon
import cash.p.terminal.ui_compose.components.FormsTextField
import cash.p.terminal.ui_compose.components.rememberFormsText
import cash.p.terminal.ui_compose.entities.DataState
import cash.p.terminal.ui_compose.theme.ColoredTextStyle
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.DrawableResource
import org.koin.compose.koinInject

@Composable
fun FormsInput(
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    initial: String? = null,
    hint: String,
    prefix: String? = null,
    textColor: Color = ComposeAppTheme.colors.textPrimary,
    textStyle: TextStyle = ComposeAppTheme.typography.body,
    hintColor: Color = ComposeAppTheme.colors.textDisabled,
    hintStyle: TextStyle = ComposeAppTheme.typography.body,
    singleLine: Boolean = false,
    state: DataState<Any>? = null,
    qrScannerTitle: String? = null,
    qrScannerNavigation: HSNavigation? = null,
    pasteEnabled: Boolean = true,
    trailingIcon: DrawableResource? = null,
    onTrailingIconClick: (() -> Unit)? = null,
    showDeleteButton: Boolean = true,
    maxLength: Int? = null,
    maxBytes: Int? = null,
    isMasked: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    textPreprocessor: TextPreprocessor = TextPreprocessorImpl,
    onChangeFocus: ((Boolean) -> Unit)? = null,
    onValueChange: (String) -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    var textState by rememberFormsText(initial, TextRange(initial.orEmpty().length))
    val setValue = { value: TextFieldValue ->
        textState = value
        onValueChange(value.text)
    }
    val setText = { text: String -> setValue(textPreprocessor.process(text).withCaretAtEnd()) }
    // After rememberFormsText: on re-entry the initial sync must not overwrite a buffered scan.
    val qrScanner = qrScannerNavigation?.rememberQrScannerLauncher(koinInject(), setText)

    Column(modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 44.dp)
                .formsFrame(state),
            verticalAlignment = Alignment.CenterVertically
        ) {
            prefix?.let { body_grey(modifier = Modifier.padding(start = 12.dp), text = it) }

            FormsTextField(
                modifier = Modifier
                    .focusRequester(focusRequester)
                    .onFocusChanged { onChangeFocus?.invoke(it.isFocused) }
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .weight(1f),
                value = textState,
                hint = hint,
                textStyle = ColoredTextStyle(color = textColor, textStyle = textStyle),
                hintStyle = hintStyle.copy(color = hintColor),
                onValueChange = { it.accepted(textPreprocessor, maxLength, maxBytes)?.let(setValue) },
                enabled = enabled,
                singleLine = singleLine,
                hintMaxLines = 1,
                isMasked = isMasked,
                keyboardOptions = keyboardOptions,
            )

            if (state == null) Spacer(modifier = Modifier.width(28.dp)) else FormsStateIcon(state)

            trailingIcon?.let { FormsIconButton(it, isLast = !pasteEnabled) { onTrailingIconClick?.invoke() } }

            if (textState.text.isNotEmpty() && showDeleteButton) {
                FormsIconButton(Res.drawable.ic_delete_20, isLast = true) {
                    setText("")
                    focusRequester.requestFocus()
                }
            } else {
                qrScanner?.let { FormsScanButton(qrScannerTitle, isLast = !pasteEnabled, onScan = it::open) }
                if (pasteEnabled) FormsPasteButton { it?.let(setText) }
            }
        }

        FormsCaution(state)
    }
}

@Composable
fun FormsInputMultiline(
    modifier: Modifier = Modifier,
    initial: String? = null,
    enabled: Boolean = true,
    hint: String,
    textColor: Color = ComposeAppTheme.colors.textPrimary,
    textStyle: TextStyle = ComposeAppTheme.typography.body,
    hintColor: Color = ComposeAppTheme.colors.textDisabled,
    hintStyle: TextStyle = ComposeAppTheme.typography.body,
    state: DataState<Any>? = null,
    pasteEnabled: Boolean = true,
    qrScannerTitle: String? = null,
    qrScannerNavigation: HSNavigation? = null,
    textPreprocessor: TextPreprocessor = TextPreprocessorImpl,
    onChangeFocus: ((Boolean) -> Unit)? = null,
    maxLength: Int? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    onValueChange: (String) -> Unit,
    onClear: (() -> Unit)? = null,
    onPaste: (() -> Unit)? = null,
    onScanQR: (() -> Unit)? = null
) {
    var textState by rememberFormsText(initial)
    val setValue = { value: TextFieldValue ->
        textState = value
        onValueChange(value.text)
    }
    val setText = { text: String -> setValue(textPreprocessor.process(text).withCaretAtEnd()) }
    // After rememberFormsText: on re-entry the initial sync must not overwrite a buffered scan.
    val qrScanner = qrScannerNavigation?.rememberQrScannerLauncher(koinInject(), setText)

    Column(modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .formsFrame(state)
                .padding(top = 12.dp, bottom = 4.dp),
        ) {
            FormsTextField(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 64.dp)
                    .onFocusChanged { onChangeFocus?.invoke(it.isFocused) }
                    .padding(horizontal = 16.dp),
                value = textState,
                hint = hint,
                textStyle = ColoredTextStyle(color = textColor, textStyle = textStyle),
                hintStyle = hintStyle.copy(color = hintColor),
                onValueChange = { it.accepted(textPreprocessor, maxLength)?.let(setValue) },
                enabled = enabled,
                keyboardOptions = keyboardOptions,
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                state?.let { FormsStateIcon(it) }

                if (textState.text.isNotEmpty()) {
                    FormsIconButton(Res.drawable.ic_delete_20, isLast = true) {
                        setText("")
                        onClear?.invoke()
                    }
                } else {
                    qrScanner?.let {
                        FormsScanButton(qrScannerTitle, isLast = !pasteEnabled) { title ->
                            it.open(title)
                            onScanQR?.invoke()
                        }
                    }
                    if (pasteEnabled) FormsPasteButton { copiedText ->
                        copiedText?.let(setText)
                        onPaste?.invoke()
                    }
                }
            }
        }

        FormsCaution(state)
    }
}

private fun String.withCaretAtEnd() = TextFieldValue(this, TextRange(length))

/** The edit after the [preprocessor], or null when it is over a limit. */
private fun TextFieldValue.accepted(
    preprocessor: TextPreprocessor,
    maxLength: Int?,
    maxBytes: Int? = null,
): TextFieldValue? = copy(text = preprocessor.process(text)).takeIf {
    (maxLength == null || it.text.length <= maxLength) &&
        (maxBytes == null || it.text.encodeToByteArray().size <= maxBytes)
}

interface TextPreprocessor {
    fun process(text: String): String
}

object TextPreprocessorImpl : TextPreprocessor {
    override fun process(text: String) = text
}

/** Strips every non-digit character. Applied to typed, pasted and scanned text alike, so letters
 *  can never reach a digits-only field regardless of input method. */
object DigitsOnlyTextPreprocessor : TextPreprocessor {
    override fun process(text: String) = text.replace("[^0-9]".toRegex(), "")
}
