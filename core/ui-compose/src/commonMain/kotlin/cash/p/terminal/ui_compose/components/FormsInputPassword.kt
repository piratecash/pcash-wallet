package cash.p.terminal.ui_compose.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ic_eye_20
import cash.p.terminal.resources.ic_eye_off_20
import cash.p.terminal.ui_compose.entities.DataState
import cash.p.terminal.ui_compose.theme.ColoredTextStyle
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.painterResource
import cash.p.terminal.ui.compose.secureKeyboardEntry

@Composable
fun FormsInputPassword(
    modifier: Modifier = Modifier,
    hint: String,
    textColor: Color = ComposeAppTheme.colors.textPrimary,
    textStyle: TextStyle = ComposeAppTheme.typography.body,
    hintColor: Color = ComposeAppTheme.colors.textDisabled,
    hintStyle: TextStyle = ComposeAppTheme.typography.body,
    state: DataState<Any>? = null,
    maxLength: Int? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    onKeyboardAction: KeyboardActionHandler? = null,
    enabled: Boolean = true,
    textState: MutableState<TextFieldValue> = rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(
            TextFieldValue("")
        )
    },
    onValueChange: (String) -> Unit,
) {
    var hide by remember { mutableStateOf(true) }

    Column(modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 44.dp)
                .formsFrame(state),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FormsTextField(
                modifier = Modifier.secureKeyboardEntry()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .weight(1f),
                value = textState.value,
                hint = hint,
                textStyle = ColoredTextStyle(color = textColor, textStyle = textStyle),
                hintStyle = hintStyle.copy(color = hintColor),
                onValueChange = { value ->
                    if (maxLength == null || value.text.length <= maxLength) {
                        textState.value = value
                        onValueChange(value.text)
                    }
                },
                enabled = enabled,
                singleLine = true,
                hintMaxLines = 1,
                isMasked = hide,
                keyboardOptions = keyboardOptions,
                onKeyboardAction = onKeyboardAction,
            )

            if (state is DataState.Error) FormsStateIcon(state) else Spacer(modifier = Modifier.width(28.dp))

            Icon(
                modifier = Modifier
                    .size(20.dp)
                    .clickable(
                        onClick = { hide = !hide },
                        interactionSource = MutableInteractionSource(),
                        indication = null
                    ),
                painter = painterResource(if (hide) Res.drawable.ic_eye_off_20 else Res.drawable.ic_eye_20),
                contentDescription = null,
                tint = ComposeAppTheme.colors.iconSecondary
            )
            Spacer(Modifier.width(16.dp))
        }

        FormsCaution(state)
    }
}
