package cash.p.terminal.modules.zcashnetwork.privatelookup

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import cash.p.terminal.core.Caution
import cash.p.terminal.core.managers.ZcashPrivateLookupManager
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.zcash_private_lookup_invalid_url
import cash.p.zcash.DEFAULT_PRIVATE_LOOKUP_URL
import io.horizontalsystems.core.Translator

class PrivateLookupServerViewModel(
    private val privateLookupManager: ZcashPrivateLookupManager
) : ViewModel() {

    var uiState by mutableStateOf(UiState(url = privateLookupManager.config.url))
        private set

    fun onUrlChange(url: String) {
        uiState = uiState.copy(url = url, caution = null)
    }

    fun onReset() = onUrlChange(DEFAULT_PRIVATE_LOOKUP_URL)

    fun onSave() {
        uiState = if (privateLookupManager.setServer(uiState.url.trim())) {
            uiState.copy(caution = null, closeScreen = true)
        } else {
            val text = Translator.getString(Res.string.zcash_private_lookup_invalid_url)
            uiState.copy(caution = Caution(text, Caution.Type.Error))
        }
    }

    data class UiState(
        val url: String,
        val caution: Caution? = null,
        val closeScreen: Boolean = false,
    ) {
        val canReset: Boolean get() = url != DEFAULT_PRIVATE_LOOKUP_URL
    }
}
