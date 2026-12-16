package cash.p.terminal.modules.createaccount.humanentropy

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventDispatcherOwner
import androidx.navigationevent.compose.rememberNavigationEventState
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.human_entropy_collect_check
import cash.p.terminal.resources.human_entropy_mode_password_title
import cash.p.terminal.resources.human_entropy_password_label
import cash.p.terminal.resources.human_entropy_password_note
import cash.p.terminal.resources.human_entropy_password_placeholder
import cash.p.terminal.resources.human_entropy_pbkdf2_formula
import cash.p.terminal.resources.human_entropy_salt_label
import cash.p.terminal.resources.human_entropy_salt_note
import cash.p.terminal.resources.human_entropy_salt_placeholder
import cash.p.terminal.resources.human_entropy_weak_password_title
import cash.p.terminal.resources.human_entropy_weak_reason_blank_only
import cash.p.terminal.resources.human_entropy_weak_reason_common_pattern
import cash.p.terminal.resources.human_entropy_weak_reason_repeated_pattern
import cash.p.terminal.resources.human_entropy_weak_reason_short_digits_only
import cash.p.terminal.resources.human_entropy_weak_reason_too_short
import cash.p.terminal.resources.ic_attention_20
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.ButtonsGroupWithShade
import cash.p.terminal.ui_compose.components.FormsInputPassword
import cash.p.terminal.ui_compose.components.HeaderText
import cash.p.terminal.ui_compose.components.HsBackButton
import cash.p.terminal.ui_compose.components.InfoText
import cash.p.terminal.ui_compose.components.InputField
import cash.p.terminal.ui_compose.components.TextImportantWarning
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.entities.DataState
import cash.p.terminal.ui_compose.entities.FormsInputStateWarning
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun HumanEntropyPasswordScreen(
    uiState: HumanEntropyUiState,
    onAction: (PasswordInputAction) -> Unit,
    onReviewClick: () -> Unit,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = true,
        onBackCompleted = onBackClick,
    )

    Scaffold(
        modifier = modifier,
        containerColor = ComposeAppTheme.colors.backgroundBase,
        topBar = {
            AppBar(
                title = stringResource(Res.string.human_entropy_mode_password_title),
                navigationIcon = { HsBackButton(onClick = onBackClick) },
            )
        },
        bottomBar = {
            ButtonsGroupWithShade(modifier = Modifier.navigationBarsPadding()) {
                ButtonPrimaryYellow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    title = stringResource(Res.string.human_entropy_collect_check),
                    enabled = uiState.canProceedFromPassword,
                    onClick = onReviewClick,
                )
            }
        },
    ) { paddingValues ->
        PasswordScreenBody(
            uiState = uiState,
            onAction = onAction,
            modifier = Modifier.padding(paddingValues),
        )
    }
}

@Composable
private fun PasswordScreenBody(
    uiState: HumanEntropyUiState,
    onAction: (PasswordInputAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        VSpacer(12.dp)
        PasswordFieldSection(
            password = uiState.password,
            weakReason = uiState.weakPasswordReason,
            onPasswordChange = { onAction(PasswordInputAction.SetPassword(it)) },
        )
        VSpacer(12.dp)
        SaltFieldSection(
            salt = uiState.salt,
            onSaltChange = { onAction(PasswordInputAction.SetSalt(it)) },
        )
        if (uiState.acceptedTerms.isNotEmpty()) {
            VSpacer(12.dp)
            AcceptedTermsAccordion(terms = uiState.acceptedTerms)
        }
        VSpacer(32.dp)
    }
}

@Composable
private fun PasswordFieldSection(
    password: String,
    weakReason: WeakPasswordReason?,
    onPasswordChange: (String) -> Unit,
) {
    val passwordTextState = remember { mutableStateOf(TextFieldValue(password)) }
    LaunchedEffect(password) {
        if (password.isEmpty() && passwordTextState.value.text.isNotEmpty()) {
            passwordTextState.value = TextFieldValue("")
        }
    }
    val warningState = weakReason?.let { DataState.Error(FormsInputStateWarning(null)) }

    Column {
        HeaderText(stringResource(Res.string.human_entropy_password_label))
        FormsInputPassword(
            modifier = Modifier.padding(horizontal = 16.dp),
            hint = stringResource(Res.string.human_entropy_password_placeholder),
            state = warningState,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                autoCorrectEnabled = false,
            ),
            textState = passwordTextState,
            onValueChange = onPasswordChange,
        )
        weakReason?.let { reason ->
            VSpacer(12.dp)
            TextImportantWarning(
                modifier = Modifier.padding(horizontal = 16.dp),
                title = stringResource(Res.string.human_entropy_weak_password_title),
                text = weakPasswordReasonText(reason),
                icon = Res.drawable.ic_attention_20,
            )
        }
        InfoText(stringResource(Res.string.human_entropy_password_note))
    }
}

@Composable
private fun SaltFieldSection(
    salt: String,
    onSaltChange: (String) -> Unit,
) {
    Column {
        HeaderText(stringResource(Res.string.human_entropy_salt_label))
        InputField(
            value = salt,
            onValueChange = onSaltChange,
            placeholderText = stringResource(Res.string.human_entropy_salt_placeholder),
            modifier = Modifier.padding(horizontal = 16.dp),
            keyboardType = KeyboardType.Password,
            textStyle = ComposeAppTheme.typography.body,
            secureEntry = true,
        )
        InfoText(stringResource(Res.string.human_entropy_salt_note))
        InfoText(stringResource(Res.string.human_entropy_pbkdf2_formula))
    }
}

@Composable
private fun weakPasswordReasonText(reason: WeakPasswordReason): String {
    val res = when (reason) {
        WeakPasswordReason.BlankOnly -> Res.string.human_entropy_weak_reason_blank_only
        WeakPasswordReason.RepeatedPattern -> Res.string.human_entropy_weak_reason_repeated_pattern
        WeakPasswordReason.ShortDigitsOnly -> Res.string.human_entropy_weak_reason_short_digits_only
        WeakPasswordReason.CommonPattern -> Res.string.human_entropy_weak_reason_common_pattern
        WeakPasswordReason.TooShort -> Res.string.human_entropy_weak_reason_too_short
    }
    return stringResource(res)
}

@Composable
private fun PasswordPreviewHost(uiState: HumanEntropyUiState) {
    ComposeAppTheme {
        CompositionLocalProvider(
            LocalNavigationEventDispatcherOwner provides rememberNavigationEventDispatcherOwner(parent = null),
        ) {
            HumanEntropyPasswordScreen(
                uiState = uiState,
                onAction = {},
                onReviewClick = {},
                onBackClick = {},
            )
        }
    }
}

@Preview
@Composable
private fun HumanEntropyPasswordNormalPreview() {
    PasswordPreviewHost(
        HumanEntropyUiState(
            selectedMode = HumanEntropyMode.Password,
            acceptedTerms = listOf(
                "I understand the risk of losing funds.",
                "I will back up the recovery phrase.",
            ),
        ),
    )
}

@Preview
@Composable
private fun HumanEntropyPasswordWeakPreview() {
    PasswordPreviewHost(
        HumanEntropyUiState(
            selectedMode = HumanEntropyMode.Password,
            password = "sample-weak-input",
            salt = "wallet-salt",
            weakPasswordReason = WeakPasswordReason.TooShort,
            acceptedTerms = listOf(
                "I understand the risk of losing funds.",
            ),
        ),
    )
}
