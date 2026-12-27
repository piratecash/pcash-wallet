package cash.p.terminal.modules.walletconnect.request

import cash.p.terminal.modules.walletconnect.WCManager
import cash.p.terminal.ui_compose.entities.DataState
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.ViewModelUiState
import kotlinx.coroutines.launch

class WCRequestPreViewModel(
    request: WCRequest,
    wcManager: WCManager,
    private val dispatcherProvider: DispatcherProvider,
) : ViewModelUiState<DataState<AbstractWCAction>>() {
    private val wcAction = wcManager.getActionForRequest(request)

    override fun createState() =
        if (wcAction == null) DataState.Error(Exception("No action for request")) else DataState.Success(wcAction)

    override fun onCleared() {
        // viewModelScope is already cancelled here.
        dispatcherProvider.applicationScope.launch { wcAction?.release() }
    }
}
