package cash.p.terminal.ledger.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.p.terminal.ledger.domain.ICreateLedgerWalletUseCase
import cash.p.terminal.ledger.domain.LedgerAppProgress
import cash.p.terminal.ledger.domain.LedgerConnector
import cash.p.terminal.ledger.domain.LedgerNoSupportedAppsException
import cash.p.terminal.wallet.hardware.DesktopUsbSetupException
import cash.p.terminal.wallet.hardware.findDesktopUsbSetupException
import co.touchlab.kermit.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

class LedgerWalletViewModel(
    private val accountName: String,
    private val createLedgerWallet: ICreateLedgerWalletUseCase,
    connector: LedgerConnector,
) : ViewModel() {

    var uiState by mutableStateOf(LedgerSetupUiState())
        private set

    private val _sideEffects = Channel<LedgerSideEffect>(capacity = Channel.BUFFERED)
    val sideEffects = _sideEffects.receiveAsFlow()

    private var connectJob: Job? = null
    private var accountCreated = false

    init {
        viewModelScope.launch {
            connector.awaitingPermission.collect { uiState = uiState.copy(awaitingPermission = it) }
        }
    }

    fun connect() {
        if (connectJob?.isActive == true) return

        connectJob = viewModelScope.launch {
            uiState = uiState.copy(loading = true, error = null, osSetupProblem = null)
            try {
                val creation = createLedgerWallet(
                    accountName = accountName,
                    onOpeningApp = { uiState = uiState.copy(progress = it) },
                    onExportingViewKey = { uiState = uiState.copy(progress = null, exportingViewKey = true) },
                )
                accountCreated = creation.created
                uiState = when {
                    creation.skippedApps.isNotEmpty() -> uiState.copy(skippedApps = creation.skippedApps)
                    creation.created -> uiState.copy(success = true)
                    else -> uiState.copy(error = LedgerNoSupportedAppsException())
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.w(e) { "Failed to connect Ledger" }
                val problem = e.findDesktopUsbSetupException()?.problem
                uiState = if (problem == DesktopUsbSetupException.Problem.OsAccessDenied) {
                    uiState.copy(osSetupProblem = problem)
                } else {
                    uiState.copy(error = e)
                }
            } finally {
                uiState = uiState.copy(loading = false, progress = null, exportingViewKey = false)
            }
        }
    }

    fun dismissSkippedApps() {
        uiState = uiState.copy(skippedApps = emptyList(), success = accountCreated)
    }

    fun openSetupGuide() {
        // The sheet hides itself on the action; left in the state it would stay composed and block input.
        dismissSetupPrompt()
        _sideEffects.trySend(LedgerSideEffect.OpenUrl(LINUX_UDEV_GUIDE_URL))
    }

    fun dismissSetupPrompt() {
        uiState = uiState.copy(osSetupProblem = null)
    }

    private companion object {
        const val LINUX_UDEV_GUIDE_URL = "https://support.ledger.com/article/115005165269-zd"
        val logger = Logger.withTag("LedgerWalletViewModel")
    }
}

sealed class LedgerSideEffect {
    data class OpenUrl(val url: String) : LedgerSideEffect()
}

data class LedgerSetupUiState(
    val loading: Boolean = false,
    val awaitingPermission: Boolean = false,
    val progress: LedgerAppProgress? = null,
    val exportingViewKey: Boolean = false,
    val skippedApps: List<String> = emptyList(),
    val error: Throwable? = null,
    val osSetupProblem: DesktopUsbSetupException.Problem? = null,
    val success: Boolean = false,
)
