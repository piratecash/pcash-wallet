package cash.p.terminal.modules.walletconnect

import androidx.lifecycle.ViewModel
import cash.p.terminal.wallet.IAccountManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource

class AccountTypeNotSupportedViewModel(
    input: AccountTypeNotSupportedSheet.Input,
    accountManager: IAccountManager
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        AccountTypeNotSupportedUiState(
            icon = input.icon,
            title = input.title,
            accountTypeDescription = accountManager.activeAccount?.type?.description ?: "n/a",
            connectionLabel = input.connectionLabel
        )
    )
    val uiState: StateFlow<AccountTypeNotSupportedUiState> = _uiState.asStateFlow()
}

data class AccountTypeNotSupportedUiState(
    val icon: DrawableResource,
    val title: StringResource,
    val accountTypeDescription: String,
    val connectionLabel: String
)
