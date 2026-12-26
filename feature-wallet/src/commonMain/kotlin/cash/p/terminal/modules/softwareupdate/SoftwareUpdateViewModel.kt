package cash.p.terminal.modules.softwareupdate

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.p.terminal.core.AppUpdateStorage
import cash.p.terminal.modules.softwareupdate.domain.InstallSource
import cash.p.terminal.modules.softwareupdate.domain.InstallSourceProvider
import cash.p.terminal.modules.softwareupdate.domain.UpdateCheckInterval
import cash.p.terminal.modules.softwareupdate.domain.UpdateStatus
import io.horizontalsystems.core.ISystemInfoManager
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

class SoftwareUpdateViewModel(
    private val appUpdateChecker: AppUpdateChecker,
    private val installSourceProvider: InstallSourceProvider,
    private val storage: AppUpdateStorage,
    systemInfoManager: ISystemInfoManager,
) : ViewModel() {

    var uiState by mutableStateOf(
        SoftwareUpdateUiState(
            currentVersion = systemInfoManager.appVersion,
            interval = storage.updateCheckInterval,
            lastCheckTimestamp = storedCheckTimestamp(),
            updateStatus = appUpdateChecker.updateState.value,
            installSource = installSourceProvider.installSource,
            updateSizeBytes = updateSize(appUpdateChecker.updateState.value),
        )
    )
        private set

    init {
        appUpdateChecker.updateState
            .onEach { status ->
                uiState = uiState.copy(updateStatus = status, updateSizeBytes = updateSize(status))
            }
            .launchIn(viewModelScope)

        appUpdateChecker.lastCheckTimestamp
            .onEach { uiState = uiState.copy(lastCheckTimestamp = storedCheckTimestamp()) }
            .launchIn(viewModelScope)

        viewModelScope.launch { appUpdateChecker.checkNow() }
    }

    fun onIntervalChange(interval: UpdateCheckInterval) {
        storage.updateCheckInterval = interval
        uiState = uiState.copy(interval = interval)
    }

    fun retry() {
        viewModelScope.launch { appUpdateChecker.checkNow() }
    }

    /** From storage, not from the checker: a wallet reset clears only the storage. */
    private fun storedCheckTimestamp(): Long? = storage.lastUpdateCheckTimestamp.takeIf { it > 0 }

    private fun updateSize(status: UpdateStatus): Long? =
        (status as? UpdateStatus.Available)?.release?.let(installSourceProvider::installFile)?.sizeBytes
}

data class SoftwareUpdateUiState(
    val currentVersion: String,
    val interval: UpdateCheckInterval,
    val lastCheckTimestamp: Long?,
    val updateStatus: UpdateStatus,
    val installSource: InstallSource,
    val updateSizeBytes: Long? = null,
)
