package cash.p.terminal.shared.desktop.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.p.terminal.shared.desktop.journal.DesktopLoginJournalSecrets
import kotlinx.coroutines.launch

data class DesktopAdvancedSecurityUiState(
    val secureResetSet: Boolean = false,
    val deleteContactsSet: Boolean = false,
)

class DesktopAdvancedSecurityViewModel(private val secrets: DesktopLoginJournalSecrets) : ViewModel() {

    var uiState by mutableStateOf(read())
        private set

    init {
        viewModelScope.launch { secrets.changes.collect { uiState = read() } }
    }

    fun onSecureResetDisabled() = secrets.disableSecureReset()

    private fun read() = DesktopAdvancedSecurityUiState(
        secureResetSet = secrets.isSecureResetSet(),
        deleteContactsSet = secrets.isDeleteContactsSecretSet(),
    )
}
