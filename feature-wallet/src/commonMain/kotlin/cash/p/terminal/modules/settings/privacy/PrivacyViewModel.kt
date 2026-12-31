package cash.p.terminal.modules.settings.privacy

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import cash.p.terminal.core.crash.CrashSharing
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.crash_sharing_not_saved
import cash.p.terminal.ui.compose.components.ErrorHudEvent
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.Translator

class PrivacyViewModel(private val crashSharing: CrashSharing) : ViewModel() {

    var uiState by mutableStateOf(PrivacyUiState(shareCrashData = crashSharing.shared))
        private set

    /** False when the choice could not be stored. */
    fun toggleCrashData(enabled: Boolean): Boolean {
        uiState = try {
            crashSharing.set(enabled)
            uiState.copy(shareCrashData = enabled)
        } catch (e: Exception) {
            Logger.withTag("PrivacyViewModel").w(e) { "Crash sharing choice was not stored" }
            uiState.copy(
                shareCrashData = false,
                error = ErrorHudEvent(Translator.getString(Res.string.crash_sharing_not_saved)),
            )
        }
        return uiState.error == null
    }

    fun onErrorShown() {
        uiState = uiState.copy(error = null)
    }
}

/** [shareCrashData] is `null` when this build collects no crash data. */
data class PrivacyUiState(
    val shareCrashData: Boolean?,
    val error: ErrorHudEvent? = null,
)
