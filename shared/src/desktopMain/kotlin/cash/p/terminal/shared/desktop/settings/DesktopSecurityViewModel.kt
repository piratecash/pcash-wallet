package cash.p.terminal.shared.desktop.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.p.terminal.core.TransactionSettingsStorage
import cash.p.terminal.core.managers.TransactionHiddenManager
import cash.p.terminal.modules.settings.security.autolock.AutoLockInterval
import cash.p.terminal.shared.desktop.DesktopAppExit
import cash.p.terminal.shared.desktop.DesktopAppRelauncher
import cash.p.terminal.shared.desktop.vault.DesktopVault
import cash.p.terminal.wallet.managers.IBalanceHiddenManager
import cash.p.terminal.wallet.managers.TransactionDisplayLevel
import cash.p.terminal.wallet.managers.TransactionHiddenState
import io.horizontalsystems.core.DesktopSettingsStore
import kotlinx.coroutines.launch

class DesktopSecurityViewModel(
    private val vault: DesktopVault,
    private val settingsStore: DesktopSettingsStore,
    private val balanceHiddenManager: IBalanceHiddenManager,
    private val transactionSettings: TransactionSettingsStorage,
    private val transactionHiddenManager: TransactionHiddenManager,
    private val relauncher: DesktopAppRelauncher,
    private val appExit: DesktopAppExit,
) : ViewModel() {

    var uiState by mutableStateOf(
        DesktopSecurityUiState(
            autoLockInterval = settingsStore.autoLockInterval,
            balanceAutoHideEnabled = balanceHiddenManager.balanceAutoHidden,
            transferPasswordEnabled = transactionSettings.transferPasscodeEnabled,
            transactionHidden = transactionHiddenManager.transactionHiddenFlow.value,
            passwordEmpty = vault.passwordEmpty.value,
        )
    )
        private set

    init {
        // The display level is changed on its own page, the separate password on another.
        viewModelScope.launch {
            transactionHiddenManager.transactionHiddenFlow.collect { uiState = uiState.copy(transactionHidden = it) }
        }
        // A password set from this page brings the lock rows back without leaving it.
        viewModelScope.launch {
            vault.passwordEmpty.collect { uiState = uiState.copy(passwordEmpty = it) }
        }
    }

    fun onResume() {
        uiState = uiState.copy(autoLockInterval = settingsStore.autoLockInterval)
    }

    fun onBalanceAutoHideChange(enabled: Boolean) {
        uiState = uiState.copy(balanceAutoHideEnabled = enabled)
        balanceHiddenManager.setBalanceAutoHidden(enabled)
    }

    fun onTransferPasswordChange(enabled: Boolean) {
        uiState = uiState.copy(transferPasswordEnabled = enabled)
        transactionSettings.transferPasscodeEnabled = enabled
    }

    fun onTransactionAutoHideChange(enabled: Boolean) = transactionHiddenManager.setAutoHideEnabled(enabled)

    fun onDeleteSeparatePassword() = transactionHiddenManager.clearSeparatePin()

    fun onLockClick() {
        viewModelScope.launch { vault.lock() }
    }

    // Tor routing is fixed at process start, so a failed relaunch must not leave this process running
    fun restartApp() {
        if (relauncher.relaunch(wipeFailed = false)) {
            appExit.request()
        } else {
            uiState = uiState.copy(restartManually = true)
        }
    }

    fun onRestartManuallyConfirmed() = appExit.request()
}

data class DesktopSecurityUiState(
    val autoLockInterval: AutoLockInterval,
    val balanceAutoHideEnabled: Boolean,
    val transferPasswordEnabled: Boolean,
    private val transactionHidden: TransactionHiddenState,
    val passwordEmpty: Boolean = false,
    val restartManually: Boolean = false,
) {
    val transactionAutoHideEnabled: Boolean get() = transactionHidden.transactionHideEnabled
    val displayLevel: TransactionDisplayLevel get() = transactionHidden.transactionDisplayLevel
    val separatePasswordExists: Boolean get() = transactionHidden.transactionAutoHidePinExists
}
