package cash.p.terminal.modules.walletconnect.request

import androidx.compose.runtime.Composable
import cash.p.terminal.modules.walletconnect.request.sendtransaction.WCSendEthereumTransactionRequestViewModel
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.viewModelStoreOwnerForPage
import org.koin.compose.viewmodel.koinViewModel

class WCEvmTransactionSettingsPage : HSPage() {
    @Composable
    override fun GetContent(navigation: HSNavigation) {
        // Without the request page there is no ViewModel to show, and it cannot be created here.
        if (navigation.backStack.none { it is WCRequestPage }) return

        val viewModel: WCSendEthereumTransactionRequestViewModel = koinViewModel(
            viewModelStoreOwner = navigation.viewModelStoreOwnerForPage(WCRequestPage::class)
        )

        viewModel.sendTransactionService.GetSettingsContent(navigation)
    }
}
