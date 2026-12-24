package cash.p.terminal.modules.walletconnect

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cash.p.terminal.modules.manageaccounts.ManageAccountsModule
import cash.p.terminal.modules.manageaccounts.ManageAccountsPage
import cash.p.terminal.navigation.DesktopPresentation
import cash.p.terminal.navigation.HSBottomSheet
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.resources.Button_Switch
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.WalletConnect_Title
import cash.p.terminal.resources.account_not_supported_by
import cash.p.terminal.resources.ic_wallet_connect_24
import cash.p.terminal.ui_compose.BottomSheetHeader
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.TextImportantWarning
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

class AccountTypeNotSupportedSheet(val input: Input) : HSBottomSheet(
    DesktopPresentation.Window(closeOnClickOutside = true)
) {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel = koinViewModel<AccountTypeNotSupportedViewModel> {
            parametersOf(input)
        }
        val uiState by viewModel.uiState.collectAsStateWithLifecycle()

        AccountTypeNotSupportedScreen(
            uiState = uiState,
            onCloseClick = {
                navigation.navigateUpSafely()
            },
            onSwitchClick = {
                navigation.navigateUpSafely()
                navigation.slideFromRight(ManageAccountsPage(ManageAccountsModule.Mode.Manage))
            }
        )
    }

    data class Input(
        val icon: DrawableResource,
        val title: StringResource,
        val connectionLabel: String
    )
}

@Composable
private fun AccountTypeNotSupportedScreen(
    uiState: AccountTypeNotSupportedUiState,
    onCloseClick: () -> Unit,
    onSwitchClick: () -> Unit
) {
    BottomSheetHeader(
        iconPainter = painterResource(uiState.icon),
        iconTint = ColorFilter.tint(ComposeAppTheme.colors.brandDefault),
        title = stringResource(uiState.title),
        onCloseClick = onCloseClick
    ) {
        TextImportantWarning(
            modifier = Modifier.padding(vertical = 12.dp, horizontal = 16.dp),
            text = stringResource(
                Res.string.account_not_supported_by,
                uiState.accountTypeDescription,
                uiState.connectionLabel
            )
        )
        ButtonPrimaryYellow(
            modifier = Modifier
                .padding(vertical = 20.dp, horizontal = 24.dp)
                .fillMaxWidth(),
            title = stringResource(Res.string.Button_Switch),
            onClick = onSwitchClick
        )
        Spacer(Modifier.height(12.dp))
    }
}

@Preview
@Composable
private fun AccountTypeNotSupportedScreenPreview() {
    ComposeAppTheme {
        AccountTypeNotSupportedScreen(
            uiState = AccountTypeNotSupportedUiState(
                icon = Res.drawable.ic_wallet_connect_24,
                title = Res.string.WalletConnect_Title,
                accountTypeDescription = "EVM wallet",
                connectionLabel = "WalletConnect v2"
            ),
            onCloseClick = {},
            onSwitchClick = {}
        )
    }
}
