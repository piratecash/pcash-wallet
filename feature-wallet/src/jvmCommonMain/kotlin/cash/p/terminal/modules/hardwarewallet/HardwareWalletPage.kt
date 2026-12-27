package cash.p.terminal.modules.hardwarewallet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.feature.wallet.WalletPlatformPages
import cash.p.terminal.ledger.ui.LedgerSetupPage
import cash.p.terminal.modules.manageaccounts.ManageAccountsModule
import cash.p.terminal.modules.moneroconfigure.MoneroConfigurePage
import cash.p.terminal.modules.zcashconfigure.ZcashConfigurePage
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.navigation.rememberResultLauncher
import cash.p.terminal.navigation.slideFromBottom
import cash.p.terminal.navigation.slideFromRight
import cash.p.terminal.resources.Hud_Text_Created
import cash.p.terminal.resources.ManageAccount_Name
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.connect_ledger
import cash.p.terminal.resources.connect_trezor
import cash.p.terminal.resources.hardware_wallet
import cash.p.terminal.resources.icon_add_to_wallet_24
import cash.p.terminal.trezor.ui.onboarding.TrezorSetupPage
import cash.p.terminal.ui.compose.components.FormsInput
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.ButtonPrimaryDefault
import cash.p.terminal.ui_compose.components.HeaderText
import cash.p.terminal.ui_compose.components.HsBackButton
import cash.p.terminal.ui_compose.components.rememberHudMessenger
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

class HardwareWalletPage(val input: ManageAccountsModule.Input?) : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val popUpToInclusiveId = input?.popOffOnSuccess ?: HardwareWalletPage::class
        val inclusive = input?.popOffInclusive != false
        val viewModel = koinViewModel<HardwareWalletViewModel>()
        val platformPages = koinInject<WalletPlatformPages>()
        val hudMessenger = rememberHudMessenger()
        val trezorLauncher = navigation.rememberResultLauncher<TrezorSetupPage.Result> {
            viewModel.onHardwareSetupFinished(it.success)
        }
        val ledgerLauncher = navigation.rememberResultLauncher<LedgerSetupPage.Result> {
            viewModel.onHardwareSetupFinished(it.success)
        }

        RestoreHeightRequests(viewModel, navigation)
        LaunchedEffect(viewModel.success) {
            if (viewModel.success) {
                hudMessenger.showSuccess(getString(Res.string.Hud_Text_Created), Res.drawable.icon_add_to_wallet_24)
                delay(300)
                navigation.removeLastUntil(popUpToInclusiveId, inclusive)
            }
        }

        HardwareWalletScreen(
            initialAccountName = viewModel.accountName,
            defaultAccountName = viewModel.defaultAccountName,
            onChangeAccountName = viewModel::onChangeAccountName,
            onConnectTrezor = {
                trezorLauncher.slideFromRight(TrezorSetupPage(TrezorSetupPage.Input(viewModel.accountName)))
            },
            onConnectLedger = {
                ledgerLauncher.slideFromRight(LedgerSetupPage(viewModel.accountName))
            },
            onBack = navigation::navigateUpSafely,
            cardOption = {
                platformPages.HardwareCardConnect(navigation, { viewModel.accountName }, viewModel::onCardCreated)
            },
        )
    }
}

@Composable
private fun RestoreHeightRequests(viewModel: HardwareWalletViewModel, navigation: HSNavigation) {
    val zcashLauncher = navigation.rememberResultLauncher<ZcashConfigurePage.Result> { result ->
        viewModel.onRestoreHeightConfigured(RestoreHeightChain.Zcash, result.config)
    }
    val moneroLauncher = navigation.rememberResultLauncher<MoneroConfigurePage.Result> { result ->
        viewModel.onRestoreHeightConfigured(RestoreHeightChain.Monero, result.config)
    }
    LaunchedEffect(Unit) {
        viewModel.restoreHeightRequests.collect { chain ->
            when (chain) {
                RestoreHeightChain.Zcash -> zcashLauncher.slideFromBottom(
                    ZcashConfigurePage(ZcashConfigurePage.Input(initialConfig = null))
                )

                RestoreHeightChain.Monero -> moneroLauncher.slideFromBottom(
                    MoneroConfigurePage(MoneroConfigurePage.Input(initialConfig = null))
                )
            }
        }
    }
}

/** [cardOption] is the platform's hardware-card flow; a platform without cards draws nothing. */
@Composable
internal fun HardwareWalletScreen(
    initialAccountName: String,
    defaultAccountName: String,
    onChangeAccountName: (String) -> Unit,
    onConnectTrezor: () -> Unit,
    onConnectLedger: () -> Unit,
    onBack: () -> Unit,
    cardOption: @Composable () -> Unit,
) {
    Column(modifier = Modifier.background(color = ComposeAppTheme.colors.backgroundBase)) {
        AppBar(
            title = stringResource(Res.string.hardware_wallet),
            navigationIcon = {
                HsBackButton(onClick = onBack)
            }
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
        ) {
            Spacer(modifier = Modifier.height(12.dp))
            HeaderText(stringResource(Res.string.ManageAccount_Name))
            FormsInput(
                singleLine = true,
                modifier = Modifier.padding(horizontal = 16.dp),
                initial = initialAccountName,
                pasteEnabled = false,
                hint = defaultAccountName,
                onValueChange = onChangeAccountName
            )
            Spacer(Modifier.height(32.dp))
            cardOption()
            ButtonPrimaryDefault(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                title = stringResource(Res.string.connect_trezor),
                onClick = onConnectTrezor
            )
            ButtonPrimaryDefault(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, top = 16.dp, end = 16.dp),
                title = stringResource(Res.string.connect_ledger),
                onClick = onConnectLedger
            )
        }
    }
}

@Preview
@Composable
private fun HardwareWalletScreenPreview() {
    ComposeAppTheme {
        HardwareWalletScreen(
            initialAccountName = "Hardware Wallet 1",
            defaultAccountName = "Hardware Wallet 1",
            onChangeAccountName = {},
            onConnectTrezor = {},
            onConnectLedger = {},
            onBack = {},
            cardOption = {},
        )
    }
}
