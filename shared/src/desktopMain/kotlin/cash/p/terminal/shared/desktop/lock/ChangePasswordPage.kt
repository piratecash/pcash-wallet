package cash.p.terminal.shared.desktop.lock

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cash.p.terminal.navigation.HSNavigation
import org.koin.compose.koinInject
import cash.p.terminal.shared.desktop.vault.DesktopVault
import cash.p.terminal.navigation.slideFromRight
import cash.p.terminal.navigation.rememberResultLauncher
import cash.p.terminal.ui_compose.components.body_leah
import cash.p.terminal.resources.Button_Save
import cash.p.terminal.resources.desktop_password_risk_set
import cash.p.terminal.resources.desktop_set_password_success
import cash.p.terminal.resources.desktop_set_password_required
import cash.p.terminal.resources.desktop_set_password_title
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.navigateUpFrom
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.resources.Button_Change
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.desktop_password_risk_change
import cash.p.terminal.resources.desktop_change_password_corrupted
import cash.p.terminal.resources.desktop_change_password_current_hint
import cash.p.terminal.resources.desktop_change_password_failed
import cash.p.terminal.resources.desktop_change_password_in_use
import cash.p.terminal.resources.desktop_change_password_new_hint
import cash.p.terminal.resources.desktop_change_password_success
import cash.p.terminal.resources.desktop_change_password_title
import cash.p.terminal.resources.desktop_password_mismatch
import cash.p.terminal.resources.desktop_password_repeat_hint
import cash.p.terminal.resources.desktop_unlock_wrong_password
import cash.p.terminal.shared.desktop.vault.ChangePasswordOutcome
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.HsBackButton
import cash.p.terminal.ui_compose.components.LocalHudMessenger
import cash.p.terminal.ui_compose.components.TextImportantWarning
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.subhead2_lucian
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.tooling.preview.Preview
import org.koin.compose.viewmodel.koinViewModel

/** Changes the app password, or sets the first one; [gated] says a feature waits for it. */
class ChangePasswordPage(private val gated: Boolean = false) : HSPage(screenshotEnabled = false) {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel: ChangePasswordViewModel = koinViewModel()
        val hudMessenger = LocalHudMessenger.current
        val successMessage = stringResource(
            if (viewModel.uiState.settingFirst) {
                Res.string.desktop_set_password_success
            } else {
                Res.string.desktop_change_password_success
            }
        )
        LaunchedEffect(viewModel.uiState.outcome) {
            if (viewModel.uiState.outcome == ChangePasswordOutcome.SUCCESS) {
                hudMessenger.showSuccess(successMessage)
                if (navigation.navigateUpFrom(this@ChangePasswordPage)) {
                    navigation.setResult(this@ChangePasswordPage, Result(success = true))
                }
            }
        }
        ChangePasswordContent(
            uiState = viewModel.uiState,
            gated = gated,
            onCurrentPasswordChange = viewModel::onCurrentPasswordChange,
            onNewPasswordChange = viewModel::onNewPasswordChange,
            onConfirmationChange = viewModel::onConfirmationChange,
            onChangeClick = viewModel::onChangeClick,
            onBack = navigation::navigateUpSafely,
        )
        PasswordRiskDialog(
            consent = viewModel.riskConsent,
            confirmTitle = stringResource(
                if (viewModel.uiState.settingFirst) {
                    Res.string.desktop_password_risk_set
                } else {
                    Res.string.desktop_password_risk_change
                }
            ),
            onConfirm = viewModel::onChangeClick,
        )
    }

    data class Result(val success: Boolean)
}

/**
 * As Android's `rememberEnsurePinSet`: with a password [authorized] runs, without one the password is set first
 * and then [action] runs, since the user has just proved it.
 */
@Composable
fun HSNavigation.rememberEnsurePasswordSet(action: () -> Unit, authorized: () -> Unit = action): () -> Unit {
    val vault = koinInject<DesktopVault>()
    val launcher = rememberResultLauncher<ChangePasswordPage.Result> { result -> if (result.success) action() }
    return {
        if (vault.passwordEmpty.value) launcher.slideFromRight(ChangePasswordPage(gated = true)) else authorized()
    }
}

/** Turning on needs a password; turning off passes through. */
@Composable
fun HSNavigation.rememberEnsurePasswordSetToggle(setter: (Boolean) -> Unit): (Boolean) -> Unit {
    val enable = rememberEnsurePasswordSet({ setter(true) })
    return { enabled -> if (enabled) enable() else setter(false) }
}

@Composable
internal fun ChangePasswordContent(
    uiState: ChangePasswordUiState,
    gated: Boolean,
    onCurrentPasswordChange: (String) -> Unit,
    onNewPasswordChange: (String) -> Unit,
    onConfirmationChange: (String) -> Unit,
    onChangeClick: () -> Unit,
    onBack: () -> Unit,
) {
    Scaffold(
        containerColor = ComposeAppTheme.colors.backgroundBase,
        topBar = {
            AppBar(
                title = stringResource(uiState.title),
                navigationIcon = { HsBackButton(onClick = onBack) },
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .padding(paddingValues)
                .centeredForm(rememberScrollState()),
        ) {
            VSpacer(24.dp)
            if (gated) {
                body_leah(text = stringResource(Res.string.desktop_set_password_required))
                VSpacer(16.dp)
            }
            if (!uiState.settingFirst) {
                CurrentPasswordField(uiState, onCurrentPasswordChange, onChangeClick)
                VSpacer(16.dp)
            }
            DesktopPasswordField(
                value = uiState.newPassword,
                hint = stringResource(Res.string.desktop_change_password_new_hint),
                onValueChange = onNewPasswordChange,
                onSubmit = onChangeClick,
                enabled = !uiState.inProgress,
                error = stringResource(Res.string.desktop_change_password_in_use)
                    .takeIf { uiState.outcome == ChangePasswordOutcome.PASSWORD_IN_USE },
            )
            VSpacer(16.dp)
            DesktopPasswordField(
                value = uiState.confirmation,
                hint = stringResource(Res.string.desktop_password_repeat_hint),
                onValueChange = onConfirmationChange,
                onSubmit = onChangeClick,
                enabled = !uiState.inProgress,
                error = stringResource(Res.string.desktop_password_mismatch).takeIf { uiState.mismatch },
            )
            VSpacer(16.dp)
            PasswordRequirements(uiState.unmetRequirements, uiState.invalidCharacters)
            VSpacer(24.dp)
            ButtonPrimaryYellow(
                modifier = Modifier.fillMaxWidth(),
                title = stringResource(if (uiState.settingFirst) Res.string.Button_Save else Res.string.Button_Change),
                onClick = onChangeClick,
                enabled = uiState.canSubmit,
                loadingIndicator = uiState.inProgress,
            )
            OutcomeMessage(uiState)
            VSpacer(24.dp)
        }
    }
}

@Composable
private fun CurrentPasswordField(
    uiState: ChangePasswordUiState,
    onValueChange: (String) -> Unit,
    onSubmit: () -> Unit,
) {
    DesktopPasswordField(
        value = uiState.currentPassword,
        hint = stringResource(Res.string.desktop_change_password_current_hint),
        onValueChange = onValueChange,
        onSubmit = onSubmit,
        enabled = !uiState.inProgress,
        error = stringResource(Res.string.desktop_unlock_wrong_password)
            .takeIf { uiState.outcome == ChangePasswordOutcome.WRONG_PASSWORD },
    )
}

private val ChangePasswordUiState.title: StringResource
    get() = if (settingFirst) Res.string.desktop_set_password_title else Res.string.desktop_change_password_title

@Composable
private fun OutcomeMessage(uiState: ChangePasswordUiState) {
    uiState.lockedOutUntil?.let {
        VSpacer(12.dp)
        LockedOutUntilText(it)
    }
    when (uiState.outcome) {
        ChangePasswordOutcome.FAILED -> {
            VSpacer(12.dp)
            subhead2_lucian(text = stringResource(Res.string.desktop_change_password_failed))
        }
        ChangePasswordOutcome.CORRUPTED -> {
            VSpacer(12.dp)
            TextImportantWarning(text = stringResource(Res.string.desktop_change_password_corrupted))
        }
        else -> Unit
    }
}

@Composable
private fun ChangePasswordContentPreview(uiState: ChangePasswordUiState, gated: Boolean = false) {
    ComposeAppTheme {
        ChangePasswordContent(
            uiState = uiState,
            gated = gated,
            onCurrentPasswordChange = {},
            onNewPasswordChange = {},
            onConfirmationChange = {},
            onChangeClick = {},
            onBack = {},
        )
    }
}

@Preview
@Composable
private fun ChangePasswordContentChangePreview() = ChangePasswordContentPreview(
    ChangePasswordUiState(currentPassword = "old", outcome = ChangePasswordOutcome.WRONG_PASSWORD),
)

@Preview
@Composable
private fun ChangePasswordContentSetPreview() = ChangePasswordContentPreview(ChangePasswordUiState(settingFirst = true))

@Preview
@Composable
private fun ChangePasswordContentSetGatedPreview() =
    ChangePasswordContentPreview(ChangePasswordUiState(settingFirst = true, newPassword = "battery1"), gated = true)
