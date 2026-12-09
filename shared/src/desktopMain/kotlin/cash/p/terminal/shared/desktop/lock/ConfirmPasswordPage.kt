package cash.p.terminal.shared.desktop.lock

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.navigation.DesktopPresentation
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.navigateUpFrom
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.resources.Button_Cancel
import cash.p.terminal.resources.Button_Confirm
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Unlock_Title
import cash.p.terminal.resources.desktop_transactions_hide_password_enter
import cash.p.terminal.resources.desktop_unlock_title
import cash.p.terminal.shared.desktop.vault.UnlockOutcome
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.ButtonPrimaryTransparent
import cash.p.terminal.ui_compose.components.HsBackButton
import cash.p.terminal.ui_compose.components.PageScaffold
import cash.p.terminal.ui_compose.components.SheetButtons
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.subhead2_grey
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

/** The desktop counterpart of Android's ConfirmPinPage: the app password again, under the unlock lockout. */
class ConfirmPasswordPage(private val check: Check = Check.APP_PASSWORD) : HSPage(
    screenshotEnabled = false,
    desktopPresentation = DesktopPresentation.Window(closeOnClickOutside = false),
) {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel: ConfirmPasswordViewModel = koinViewModel { parametersOf(check) }
        LaunchedEffect(viewModel.confirmed) {
            // A page already popped by Back was cancelled, even if the check finishes while it animates out.
            if (viewModel.confirmed && navigation.navigateUpFrom(this@ConfirmPasswordPage)) {
                navigation.setResult(this@ConfirmPasswordPage, Result(success = true))
            }
        }
        ConfirmPasswordContent(
            uiState = viewModel.uiState,
            description = check.description,
            onPasswordChange = viewModel::onPasswordChange,
            onConfirmClick = viewModel::onSubmitClick,
            onBack = navigation::navigateUpSafely,
        )
    }

    data class Result(val success: Boolean)

    enum class Check(val description: StringResource) {
        APP_PASSWORD(Res.string.desktop_unlock_title),
        TRANSACTIONS_HIDE(Res.string.desktop_transactions_hide_password_enter),
    }
}

@Composable
internal fun ConfirmPasswordContent(
    uiState: PasswordCheckUiState,
    onPasswordChange: (String) -> Unit,
    onConfirmClick: () -> Unit,
    onBack: () -> Unit,
    description: StringResource = Res.string.desktop_unlock_title,
) {
    val submitTitle = stringResource(Res.string.Button_Confirm)
    PageScaffold(
        title = stringResource(Res.string.Unlock_Title),
        onClose = onBack,
        closeIcon = false,
        screen = {
            Scaffold(
                containerColor = ComposeAppTheme.colors.backgroundBase,
                topBar = {
                    AppBar(
                        title = stringResource(Res.string.Unlock_Title),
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
                    subhead2_grey(text = stringResource(description))
                    VSpacer(16.dp)
                    PasswordCheckForm(uiState, submitTitle, onPasswordChange, onConfirmClick)
                    VSpacer(24.dp)
                }
            }
        },
    ) {
        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
        ) {
            VSpacer(4.dp)
            subhead2_grey(text = stringResource(description))
            VSpacer(16.dp)
            PasswordCheckForm(uiState, submitTitle, onPasswordChange, onConfirmClick, showSubmit = false)
        }
        SheetButtons(
            primaryModifier = Modifier.fillMaxWidth().padding(start = 24.dp, top = 24.dp, end = 24.dp),
            secondaryModifier = Modifier.fillMaxWidth().padding(start = 24.dp, top = 12.dp, end = 24.dp),
            primary = { PasswordSubmitButton(uiState, submitTitle, onConfirmClick, it) },
            secondary = {
                ButtonPrimaryTransparent(
                    modifier = it,
                    title = stringResource(Res.string.Button_Cancel),
                    onClick = onBack,
                )
            },
        )
        VSpacer(24.dp)
    }
}

@Preview
@Composable
private fun ConfirmPasswordContentPreview() {
    ComposeAppTheme {
        ConfirmPasswordContent(
            uiState = PasswordCheckUiState(
                password = "secret",
                outcome = UnlockOutcome.WrongPassword(attemptsLeft = 3),
            ),
            description = Res.string.desktop_transactions_hide_password_enter,
            onPasswordChange = {},
            onConfirmClick = {},
            onBack = {},
        )
    }
}
