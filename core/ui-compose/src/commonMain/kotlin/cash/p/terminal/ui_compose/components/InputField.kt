package cash.p.terminal.ui_compose.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ic_delete_20
import cash.p.terminal.ui.compose.secureKeyboardEntry
import cash.p.terminal.ui_compose.theme.ColoredTextStyle
import cash.p.terminal.ui_compose.theme.ComposeAppTheme

@Composable
fun InputField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholderText: String,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester = remember { FocusRequester() },
    keyboardType: KeyboardType = KeyboardType.Number,
    enabled: Boolean = true,
    textStyle: TextStyle = ComposeAppTheme.typography.headline2,
    imeAction: ImeAction = ImeAction.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    secureEntry: Boolean = false,
) {
    Column(modifier = modifier) {
        Column(
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .border(1.dp, ComposeAppTheme.colors.borderDefault, RoundedCornerShape(12.dp))
                .background(plateBackground()),
        ) {
            InputFieldRow(
                value = value,
                onValueChange = onValueChange,
                placeholderText = placeholderText,
                style = InputFieldStyle(
                    focusRequester = focusRequester,
                    keyboardType = keyboardType,
                    enabled = enabled,
                    textStyle = textStyle,
                    imeAction = imeAction,
                    keyboardActions = keyboardActions,
                    secureEntry = secureEntry,
                ),
            )
        }
    }
}

private data class InputFieldStyle(
    val focusRequester: FocusRequester,
    val keyboardType: KeyboardType,
    val enabled: Boolean,
    val textStyle: TextStyle,
    val imeAction: ImeAction,
    val keyboardActions: KeyboardActions,
    val secureEntry: Boolean,
)

@Composable
private fun InputFieldRow(
    value: String,
    onValueChange: (String) -> Unit,
    placeholderText: String,
    style: InputFieldStyle,
) {
    val textColor = if (style.enabled) ComposeAppTheme.colors.textPrimary else ComposeAppTheme.colors.textDisabled
    val showDeleteButton = value.isNotEmpty() && style.enabled
    Row(
        modifier = Modifier
            .height(44.dp)
            .fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicTextField(
            modifier = Modifier
                .padding(start = 16.dp, end = if (showDeleteButton) 0.dp else 16.dp)
                .weight(1f)
                .focusRequester(style.focusRequester)
                .then(if (style.secureEntry) Modifier.secureKeyboardEntry() else Modifier),
            value = value,
            enabled = style.enabled,
            singleLine = true,
            onValueChange = onValueChange,
            textStyle = ColoredTextStyle(color = textColor, textStyle = style.textStyle),
            keyboardOptions = KeyboardOptions(
                keyboardType = style.keyboardType,
                imeAction = style.imeAction,
                autoCorrectEnabled = !style.secureEntry,
            ),
            keyboardActions = style.keyboardActions,
            cursorBrush = SolidColor(ComposeAppTheme.colors.brandDefault),
            decorationBox = { innerTextField ->
                Box {
                    if (value.isEmpty()) {
                        body_disabled(
                            text = placeholderText,
                            overflow = TextOverflow.Ellipsis,
                            maxLines = 1,
                        )
                    }
                    innerTextField()
                }
            },
        )
        if (showDeleteButton) {
            ButtonSecondaryCircle(
                modifier = Modifier.padding(start = 8.dp, end = 16.dp),
                icon = Res.drawable.ic_delete_20,
                onClick = { onValueChange("") },
            )
        }
    }
}

@Preview
@Composable
private fun InputFieldStatesPreview() {
    ComposeAppTheme {
        Column(modifier = Modifier.padding(16.dp)) {
            InputField(value = "", onValueChange = {}, placeholderText = "Placeholder")
            Spacer(modifier = Modifier.height(12.dp))
            InputField(value = "123", onValueChange = {}, placeholderText = "Placeholder")
            Spacer(modifier = Modifier.height(12.dp))
            InputField(value = "456", onValueChange = {}, placeholderText = "Placeholder", enabled = false)
        }
    }
}
