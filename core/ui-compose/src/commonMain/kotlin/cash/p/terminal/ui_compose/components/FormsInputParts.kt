package cash.p.terminal.ui_compose.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cash.p.terminal.core.IClipboardManager
import cash.p.terminal.core.copiedTextOrNull
import cash.p.terminal.core.getKoinInstance
import cash.p.terminal.core.launchAfterClearingFocus
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Send_Button_Paste
import cash.p.terminal.resources.ic_attention_20
import cash.p.terminal.resources.ic_check_20
import cash.p.terminal.resources.ic_qr_scan_20
import cash.p.terminal.resources.qr_scanner_title_smart_scan
import cash.p.terminal.ui_compose.entities.DataState
import cash.p.terminal.ui_compose.entities.FormsInputStateWarning
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** The typed text; a new [initial] replaces it. */
@Composable
internal fun rememberFormsText(initial: String?, selection: TextRange = TextRange.Zero): MutableState<TextFieldValue> {
    val textState = rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(initial.orEmpty(), selection))
    }
    LaunchedEffect(initial) {
        val incoming = initial.orEmpty()
        if (incoming != textState.value.text) {
            textState.value = TextFieldValue(incoming, TextRange(incoming.length))
        }
    }
    return textState
}

@Composable
internal fun Modifier.formsFrame(state: DataState<Any>?): Modifier {
    val borderColor = when {
        state !is DataState.Error -> ComposeAppTheme.colors.borderDefault
        state.error is FormsInputStateWarning -> ComposeAppTheme.colors.statusWarning50
        else -> ComposeAppTheme.colors.statusError50
    }
    val shape = RoundedCornerShape(12.dp)
    return clip(shape)
        .border(1.dp, borderColor, shape)
        .background(plateBackground())
}

@Composable
private fun cautionColor(error: Throwable): Color =
    if (error is FormsInputStateWarning) ComposeAppTheme.colors.statusWarning else ComposeAppTheme.colors.statusError

@Composable
internal fun FormsTextField(
    value: TextFieldValue,
    hint: String,
    textStyle: TextStyle,
    hintStyle: TextStyle,
    onValueChange: (TextFieldValue) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    singleLine: Boolean = false,
    hintMaxLines: Int = Int.MAX_VALUE,
    isMasked: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    onKeyboardAction: KeyboardActionHandler? = null,
) {
    AppTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        enabled = enabled,
        textStyle = textStyle,
        keyboardOptions = keyboardOptions,
        onKeyboardAction = onKeyboardAction,
        singleLine = singleLine,
        cursorBrush = SolidColor(ComposeAppTheme.colors.brandDefault),
        isMasked = isMasked,
        decorator = { innerTextField ->
            if (value.text.isEmpty()) {
                Text(text = hint, overflow = TextOverflow.Ellipsis, maxLines = hintMaxLines, style = hintStyle)
            }
            innerTextField()
        },
    )
}

@Composable
internal fun FormsStateIcon(state: DataState<Any>) {
    when (state) {
        is DataState.Loading -> HSCircularProgressIndicator()

        is DataState.Error -> Icon(
            modifier = Modifier.padding(end = 8.dp),
            painter = painterResource(Res.drawable.ic_attention_20),
            contentDescription = null,
            tint = cautionColor(state.error)
        )

        is DataState.Success -> Icon(
            modifier = Modifier.padding(end = 8.dp),
            painter = painterResource(Res.drawable.ic_check_20),
            contentDescription = null,
            tint = ComposeAppTheme.colors.statusSuccess
        )
    }
}

@Composable
internal fun FormsCaution(state: DataState<Any>?) {
    val error = state?.errorOrNull ?: return
    Text(
        modifier = Modifier.padding(start = 8.dp, top = 8.dp, end = 8.dp),
        text = error.localizedMessage ?: return,
        color = cautionColor(error),
        style = ComposeAppTheme.typography.caption
    )
}

@Composable
internal fun FormsIconButton(icon: DrawableResource, isLast: Boolean, onClick: () -> Unit) {
    ButtonSecondaryCircle(
        modifier = Modifier.padding(end = if (isLast) 16.dp else 8.dp),
        icon = icon,
        onClick = onClick
    )
}

@Composable
internal fun FormsScanButton(title: String?, isLast: Boolean, onScan: (title: String) -> Unit) {
    val focusManager = LocalFocusManager.current
    val coroutineScope = rememberCoroutineScope()
    val scannerTitle = title ?: stringResource(Res.string.qr_scanner_title_smart_scan)
    FormsIconButton(Res.drawable.ic_qr_scan_20, isLast) {
        coroutineScope.launchAfterClearingFocus(focusManager) { onScan(scannerTitle) }
    }
}

@Composable
internal fun FormsPasteButton(onPaste: (copiedText: String?) -> Unit) {
    ButtonSecondaryDefault(
        modifier = Modifier
            .padding(end = 16.dp)
            .height(28.dp),
        title = stringResource(Res.string.Send_Button_Paste),
        onClick = { onPaste(getKoinInstance<IClipboardManager>().copiedTextOrNull()) },
    )
}
