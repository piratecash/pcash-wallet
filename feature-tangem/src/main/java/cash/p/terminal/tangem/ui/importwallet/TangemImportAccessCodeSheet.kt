package cash.p.terminal.tangem.ui.importwallet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.SecureFlagPolicy
import cash.p.terminal.resources.Button_Continue
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.access_code
import cash.p.terminal.resources.icon_24_lock
import cash.p.terminal.resources.icon_lock_48
import cash.p.terminal.resources.onboarding_access_code_intro_title
import cash.p.terminal.resources.repeat_access_code
import cash.p.terminal.resources.tangem_import_access_code_description
import cash.p.terminal.resources.tangem_import_access_code_error_default
import cash.p.terminal.resources.tangem_import_access_code_error_mismatch
import cash.p.terminal.resources.tangem_import_access_code_error_too_short
import cash.p.terminal.resources.tangem_import_access_code_error_whitespace
import cash.p.terminal.resources.tangem_import_access_code_helper
import cash.p.terminal.ui_compose.BottomSheetHeader
import cash.p.terminal.ui_compose.TransparentModalBottomSheet
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.FormsInputPassword
import cash.p.terminal.ui_compose.components.InfoText
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.headline1_leah
import cash.p.terminal.ui_compose.entities.DataState
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/** Marker error with null message so FormsInputPassword shows error border/icon without an inner caption. */
private class BorderOnlyInputError : Exception(null as String?)

@Composable
internal fun TangemImportAccessCodeBackground(
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(start = 24.dp, end = 24.dp, top = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(96.dp)
                .clip(CircleShape)
                .background(ComposeAppTheme.colors.surfacePrimary),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(Res.drawable.icon_lock_48),
                contentDescription = null,
                tint = ComposeAppTheme.colors.brandDefault,
                modifier = Modifier.size(48.dp),
            )
        }
        VSpacer(24.dp)
        headline1_leah(
            text = stringResource(Res.string.onboarding_access_code_intro_title),
            textAlign = TextAlign.Center,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TangemImportAccessCodeSheet(
    uiState: TangemImportAccessCodeUiState,
    isBusy: Boolean,
    onCodeChange: (String) -> Unit,
    onConfirmationChange: (String) -> Unit,
    onConfirmClick: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val closeSheet: () -> Unit = {
        scope.launch { sheetState.hide() }.invokeOnCompletion { cause ->
            if (cause == null) onDismiss()
        }
    }

    TransparentModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        properties = ModalBottomSheetProperties(securePolicy = SecureFlagPolicy.SecureOn),
    ) {
        // TransparentModalBottomSheet leaves the IME inset unhandled; the code fields need it.
        Column(modifier = modifier.imePadding()) {
            TangemImportAccessCodeSheetContent(
                uiState = uiState,
                isBusy = isBusy,
                onCodeChange = onCodeChange,
                onConfirmationChange = onConfirmationChange,
                onConfirmClick = {
                    if (uiState.confirmEnabled && !isBusy) {
                        onConfirmClick()
                    }
                },
                onCloseClick = closeSheet,
            )
        }
    }
}

@Composable
private fun TangemImportAccessCodeSheetContent(
    uiState: TangemImportAccessCodeUiState,
    isBusy: Boolean,
    onCodeChange: (String) -> Unit,
    onConfirmationChange: (String) -> Unit,
    onConfirmClick: () -> Unit,
    onCloseClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BottomSheetHeader(
        modifier = modifier,
        iconPainter = painterResource(Res.drawable.icon_24_lock),
        iconTint = ColorFilter.tint(ComposeAppTheme.colors.iconSecondary),
        title = stringResource(Res.string.access_code),
        onCloseClick = onCloseClick,
    ) {
        InfoText(
            text = stringResource(Res.string.tangem_import_access_code_description),
            paddingStart = 48.dp,
            paddingEnd = 48.dp,
        )
        VSpacer(12.dp)
        AccessCodePasswordFields(
            uiState = uiState,
            onCodeChange = onCodeChange,
            onConfirmationChange = onConfirmationChange,
        )
        VSpacer(12.dp)
        InfoText(
            text = stringResource(Res.string.tangem_import_access_code_helper),
            paddingStart = 48.dp,
            paddingEnd = 48.dp,
        )
        VSpacer(20.dp)
        ButtonPrimaryYellow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            title = stringResource(Res.string.Button_Continue),
            enabled = uiState.confirmEnabled && !isBusy,
            onClick = onConfirmClick,
        )
        VSpacer(32.dp)
    }
}

@Composable
private fun AccessCodePasswordFields(
    uiState: TangemImportAccessCodeUiState,
    onCodeChange: (String) -> Unit,
    onConfirmationChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        AccessCodePasswordInput(
            value = uiState.code,
            hint = stringResource(Res.string.access_code),
            error = uiState.codeError,
            imeAction = ImeAction.Next,
            onValueChange = onCodeChange,
        )
        VSpacer(12.dp)
        AccessCodePasswordInput(
            value = uiState.confirmation,
            hint = stringResource(Res.string.repeat_access_code),
            error = uiState.confirmationError,
            imeAction = ImeAction.Done,
            onValueChange = onConfirmationChange,
        )
    }
}

@Composable
private fun AccessCodePasswordInput(
    value: String,
    hint: String,
    error: AccessCodeValidationError?,
    imeAction: ImeAction,
    onValueChange: (String) -> Unit,
) {
    // Non-saveable state prevents plaintext access code from entering Android saved instance state.
    val textState = remember { mutableStateOf(TextFieldValue(value)) }
    LaunchedEffect(value) {
        if (value.isEmpty() && textState.value.text.isNotEmpty()) {
            textState.value = TextFieldValue("")
        }
    }

    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(ComposeAppTheme.colors.surfacePrimary),
        ) {
            FormsInputPassword(
                hint = hint,
                state = error?.let { DataState.Error(BorderOnlyInputError()) },
                textState = textState,
                onValueChange = onValueChange,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = imeAction,
                ),
            )
        }
        error?.let { validationError ->
            Text(
                modifier = Modifier.padding(start = 8.dp, top = 8.dp, end = 8.dp),
                text = validationError.toMessage(),
                color = ComposeAppTheme.colors.statusError,
                style = ComposeAppTheme.typography.caption,
            )
        }
    }
}

@Composable
private fun AccessCodeValidationError.toMessage(): String = when (this) {
    AccessCodeValidationError.TOO_SHORT -> stringResource(Res.string.tangem_import_access_code_error_too_short)
    AccessCodeValidationError.WHITESPACE -> stringResource(Res.string.tangem_import_access_code_error_whitespace)
    AccessCodeValidationError.DEFAULT_CODE -> stringResource(Res.string.tangem_import_access_code_error_default)
    AccessCodeValidationError.MISMATCH -> stringResource(Res.string.tangem_import_access_code_error_mismatch)
}

@Preview(showBackground = true)
@Composable
private fun TangemImportAccessCodeSheetPreview() {
    ComposeAppTheme(darkTheme = true) {
        TangemImportAccessCodeSheetContent(
            uiState = TangemImportAccessCodeUiState(),
            isBusy = false,
            onCodeChange = {},
            onConfirmationChange = {},
            onConfirmClick = {},
            onCloseClick = {},
        )
    }
}
