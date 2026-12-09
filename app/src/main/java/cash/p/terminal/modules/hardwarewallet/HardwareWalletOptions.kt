package cash.p.terminal.modules.hardwarewallet

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.R
import cash.p.terminal.core.hasNFC
import cash.p.terminal.ledger.ui.LedgerSetupPage
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.rememberResultLauncher
import cash.p.terminal.navigation.slideFromRight
import cash.p.terminal.tangem.ui.HardwareWalletError
import cash.p.terminal.tangem.ui.HardwareWalletOnboardingPage
import cash.p.terminal.ui_compose.components.ButtonPrimaryDefault
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.HudHelper
import cash.p.terminal.ui_compose.components.InfoText
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.koin.compose.viewmodel.koinViewModel

@Composable
internal fun TangemCardOption(navigation: HSNavigation, accountName: () -> String, onCreate: () -> Unit) {
    val viewModel = koinViewModel<HardwareCardViewModel>()
    val view = LocalView.current
    val currentAccountName by rememberUpdatedState(accountName)
    val currentOnCreate by rememberUpdatedState(onCreate)
    val onboardingLauncher = navigation.rememberResultLauncher<HardwareWalletOnboardingPage.Result> {
        if (it.success) onCreate()
    }

    LaunchedEffect(Unit) {
        viewModel.errorEvents.collect { error ->
            when (error) {
                HardwareWalletError.CardNotActivated -> {
                    onboardingLauncher.slideFromRight(
                        HardwareWalletOnboardingPage(HardwareWalletOnboardingPage.Input(currentAccountName()))
                    )
                }

                HardwareWalletError.WalletsNotCreated -> {
                    HudHelper.showErrorMessage(
                        contenView = view,
                        resId = R.string.error_wallets_creating
                    )
                }

                HardwareWalletError.AttestationFailed,
                HardwareWalletError.UnknownError -> {
                    HudHelper.showErrorMessage(
                        contenView = view,
                        resId = R.string.unknown_error
                    )
                }

                is HardwareWalletError.NeedFactoryReset -> Unit
                HardwareWalletError.ErrorInBackupCard -> Unit
            }
        }
    }
    LaunchedEffect(viewModel.created) {
        if (viewModel.created) currentOnCreate()
    }

    TangemCardScan(hasNfc = view.context.hasNFC(), onScan = { viewModel.scanCard(accountName()) })
}

@Composable
private fun TangemCardScan(hasNfc: Boolean, onScan: () -> Unit) {
    Column {
        ButtonPrimaryYellow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            title = stringResource(R.string.scan_tangem_card),
            enabled = hasNfc,
            onClick = onScan
        )
        if (!hasNfc) {
            InfoText(
                text = stringResource(R.string.hardware_wallet_not_detected_error),
                paddingBottom = 0.dp
            )
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
internal fun LedgerOption(navigation: HSNavigation, accountName: () -> String, onSetupFinish: (Boolean) -> Unit) {
    val ledgerLauncher = navigation.rememberResultLauncher<LedgerSetupPage.Result> {
        onSetupFinish(it.success)
    }
    Column {
        LedgerConnectButton(onClick = { ledgerLauncher.slideFromRight(LedgerSetupPage(accountName())) })
        LedgerDeveloperSettings()
    }
}

@Composable
private fun LedgerConnectButton(onClick: () -> Unit) {
    ButtonPrimaryDefault(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, top = 16.dp, end = 16.dp),
        title = stringResource(R.string.connect_ledger),
        onClick = onClick
    )
}

@Preview
@Composable
private fun TangemCardScanPreview() {
    ComposeAppTheme {
        TangemCardScan(hasNfc = true, onScan = {})
    }
}

@Preview
@Composable
private fun TangemCardScanNoNfcPreview() {
    ComposeAppTheme {
        TangemCardScan(hasNfc = false, onScan = {})
    }
}

@Preview
@Composable
private fun LedgerConnectButtonPreview() {
    ComposeAppTheme {
        LedgerConnectButton(onClick = {})
    }
}
