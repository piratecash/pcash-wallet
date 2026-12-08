package cash.p.terminal.shared.desktop.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.core.rememberPremiumAction
import cash.p.terminal.feature.wallet.rememberSecretAction
import cash.p.terminal.modules.settings.advancedsecurity.HiddenWalletTermsPage
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.resources.AdvancedSecurity_CreateHiddenWallet
import cash.p.terminal.resources.AdvancedSecurity_SecureReset
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.advanced_security
import cash.p.terminal.resources.delete_all_contacts
import cash.p.terminal.resources.ic_arrow_right
import cash.p.terminal.shared.desktop.journal.rememberDeleteContactsToggle
import cash.p.terminal.shared.desktop.lock.rememberEnsurePasswordSet
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.CellUniversalLawrenceSection
import cash.p.terminal.ui_compose.components.HsBackButton
import cash.p.terminal.ui_compose.components.HsSettingCell
import cash.p.terminal.ui_compose.components.SwitchWithText
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

class DesktopAdvancedSecurityPage : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel: DesktopAdvancedSecurityViewModel = koinViewModel()
        val openHiddenWalletTerms = navigation.rememberPremiumAction(
            navigation.rememberEnsurePasswordSet({ navigation.slideFromRight(HiddenWalletTermsPage()) })
        )
        val openSecureResetTerms = navigation.rememberPremiumAction {
            navigation.slideFromRight(DesktopSecureResetTermsPage())
        }
        val disableSecureReset = navigation.rememberSecretAction(viewModel::onSecureResetDisabled)
        val toggleDeleteContacts = navigation.rememberDeleteContactsToggle()

        DesktopAdvancedSecurityContent(
            uiState = viewModel.uiState,
            onCreateHiddenWalletClick = openHiddenWalletTerms,
            onSecureResetToggle = { enabled -> if (enabled) openSecureResetTerms() else disableSecureReset() },
            onDeleteContactsToggle = toggleDeleteContacts,
            onClose = navigation::navigateUpSafely,
        )
    }
}

@Composable
internal fun DesktopAdvancedSecurityContent(
    uiState: DesktopAdvancedSecurityUiState,
    onCreateHiddenWalletClick: () -> Unit,
    onSecureResetToggle: (Boolean) -> Unit,
    onDeleteContactsToggle: (Boolean) -> Unit,
    onClose: () -> Unit,
) {
    Scaffold(
        containerColor = ComposeAppTheme.colors.backgroundBase,
        topBar = {
            AppBar(
                title = stringResource(Res.string.advanced_security),
                navigationIcon = { HsBackButton(onClick = onClose) },
            )
        }
    ) { paddingValues ->
        Column(modifier = Modifier.padding(paddingValues).verticalScroll(rememberScrollState()).fillMaxSize()) {
            CellUniversalLawrenceSection(
                listOf({
                    HsSettingCell(
                        title = stringResource(Res.string.AdvancedSecurity_CreateHiddenWallet),
                        arrowPainter = painterResource(Res.drawable.ic_arrow_right),
                        onClick = onCreateHiddenWalletClick,
                    )
                }),
                Modifier.padding(top = 12.dp),
            )
            VSpacer(16.dp)
            CellUniversalLawrenceSection(
                listOf(
                    {
                        SwitchWithText(
                            stringResource(Res.string.AdvancedSecurity_SecureReset),
                            uiState.secureResetSet,
                            onCheckedChange = onSecureResetToggle,
                        )
                    },
                    {
                        SwitchWithText(
                            stringResource(Res.string.delete_all_contacts),
                            uiState.deleteContactsSet,
                            onCheckedChange = onDeleteContactsToggle,
                        )
                    },
                )
            )
            VSpacer(24.dp)
        }
    }
}

@Preview
@Composable
private fun DesktopAdvancedSecurityContentPreview() {
    ComposeAppTheme {
        DesktopAdvancedSecurityContent(
            uiState = DesktopAdvancedSecurityUiState(secureResetSet = true, deleteContactsSet = false),
            onCreateHiddenWalletClick = {},
            onSecureResetToggle = {},
            onDeleteContactsToggle = {},
            onClose = {},
        )
    }
}
