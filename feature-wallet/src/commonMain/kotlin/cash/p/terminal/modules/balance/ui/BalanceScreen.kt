package cash.p.terminal.modules.balance.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.compose.viewmodel.koinViewModel
import cash.p.terminal.modules.balance.BalanceAccountsViewModel
import cash.p.terminal.modules.balance.BalanceAccountsViewModel.CardVerificationEvent
import cash.p.terminal.modules.balance.BalanceScreenState
import cash.p.terminal.modules.balance.BalanceViewModel
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.icon_add_to_wallet_24
import cash.p.terminal.resources.tangem_card_not_scanned_snackbar
import cash.p.terminal.resources.tangem_card_verified_snackbar
import cash.p.terminal.ui_compose.components.rememberHudMessenger
import cash.p.terminal.wallet.hardware.HardwareCardLockState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import org.jetbrains.compose.resources.getString

@Composable
fun BalanceScreen(
    navigation: HSNavigation,
    paddingValues: PaddingValues,
    refreshRequests: Flow<Unit> = emptyFlow(),
    onReorderModeChange: (Boolean) -> Unit = {},
) {
    val viewModel = koinViewModel<BalanceAccountsViewModel>()
    val nfcEnabled by viewModel.nfcEnabledFlow.collectAsStateWithLifecycle()
    val isBalanceHidden by viewModel.balanceHiddenFlow.collectAsStateWithLifecycle()
    val cardLockState = viewModel.cardLockState
    CardVerificationEventsEffect(viewModel)

    when (val tmpAccount = viewModel.balanceScreenState) {
        BalanceScreenState.NoAccount -> BalanceNoAccount(navigation, paddingValues)
        is BalanceScreenState.HasAccount -> {
            if (cardLockState == HardwareCardLockState.UNLOCKED) {
                ReportReorderMode(onReorderModeChange)
            }
            BalanceForAccount(
                navigation = navigation,
                accountViewItem = tmpAccount.accountViewItem,
                paddingValuesParent = paddingValues,
                refreshRequests = refreshRequests,
                cardLockUiState = HardwareCardLockUiState(
                    lockState = cardLockState,
                    nfcEnabled = nfcEnabled,
                    isScanning = viewModel.isScanningCard,
                    isBalanceHidden = isBalanceHidden,
                ),
                onScanCardClick = viewModel::verifyActiveCard,
            )
        }

        else -> {}
    }
}

@Composable
internal fun CardVerificationEventsEffect(viewModel: BalanceAccountsViewModel) {
    val hud = rememberHudMessenger()
    LaunchedEffect(viewModel) {
        viewModel.cardVerificationEvents.collect { event ->
            val icon = Res.drawable.icon_add_to_wallet_24
            when (event) {
                CardVerificationEvent.Verified ->
                    hud.showSuccess(getString(Res.string.tangem_card_verified_snackbar), icon)
                CardVerificationEvent.NotScanned ->
                    hud.showError(getString(Res.string.tangem_card_not_scanned_snackbar), icon)
            }
        }
    }
}

@Composable
private fun ReportReorderMode(onReorderModeChange: (Boolean) -> Unit) {
    val reordering = koinViewModel<BalanceViewModel>().uiState.reordering
    val report by rememberUpdatedState(onReorderModeChange)
    LaunchedEffect(reordering) { report(reordering) }
    DisposableEffect(Unit) { onDispose { report(false) } }
}
