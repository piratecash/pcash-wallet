package cash.p.terminal.modules.amount

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import cash.p.terminal.ui_compose.components.AppTextField
import cash.p.terminal.ui_compose.theme.ComposeAppTheme

/** With [sats] the digits are shown grouped and with the unit, but are copied as they were typed. */
@Composable
internal fun AmountField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    sats: SatsVisualTransformation?,
    keyboardType: KeyboardType,
    textStyle: TextStyle,
    decorator: TextFieldDecorator,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val clipboard = LocalClipboard.current
    val digitsClipboard = remember(clipboard) { DigitsClipboard(clipboard) }
    val isGrouped = sats?.groups(value.text) == true
    CompositionLocalProvider(LocalClipboard provides if (isGrouped) digitsClipboard else clipboard) {
        AppTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = modifier,
            enabled = enabled,
            textStyle = textStyle,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
            singleLine = true,
            cursorBrush = SolidColor(ComposeAppTheme.colors.brandDefault),
            outputTransformation = sats,
            decorator = { innerTextField ->
                decorator.Decoration { AmountWithUnit(value.text, sats, textStyle, innerTextField) }
            },
        )
    }
}

private class DigitsClipboard(private val clipboard: Clipboard) : Clipboard by clipboard {
    override suspend fun setClipEntry(clipEntry: ClipEntry?) = clipboard.setClipEntry(clipEntry?.digitsOnly())
}

internal expect fun ClipEntry.digitsOnly(): ClipEntry
