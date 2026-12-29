package cash.p.terminal.modules.zcashnetwork

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.p.terminal.core.managers.ZcashPrivateLookupManager
import cash.p.terminal.core.managers.ZcashServer
import cash.p.terminal.core.managers.ZcashServerManager
import cash.p.zcash.PrivateLookupMode
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach

class ZcashNetworkViewModel(
    private val serverManager: ZcashServerManager,
    private val privateLookupManager: ZcashPrivateLookupManager,
) : ViewModel() {

    var uiState by mutableStateOf(buildUiState())
        private set

    init {
        merge(serverManager.serversUpdatedFlow, serverManager.serverSelectedFlow, privateLookupManager.changedFlow)
            .onEach { uiState = buildUiState() }
            .launchIn(viewModelScope)
    }

    fun onSelectAuto() = serverManager.selectAuto()

    fun onSelect(url: String) = serverManager.select(url)

    fun onDelete(url: String) = serverManager.delete(url)

    fun onSelectLookupMode(mode: PrivateLookupMode) = privateLookupManager.select(mode)

    private fun buildUiState(): UiState {
        val isAuto = serverManager.isAuto
        val current = serverManager.current
        val privateLookup = privateLookupManager.config
        val selectedUrl = current.url.takeUnless { isAuto }
        return UiState(
            isAuto = isAuto,
            autoServerName = current.name.takeIf { isAuto },
            defaultItems = serverManager.defaultServers.map { it.toViewItem(selectedUrl) },
            customItems = serverManager.customServers.map { it.toViewItem(selectedUrl) },
            lookupMode = privateLookup.mode,
            lookupServer = privateLookup.url.removePrefix("https://"),
        )
    }

    private fun ZcashServer.toViewItem(selectedUrl: String?) = ViewItem(name, url, selected = url == selectedUrl)

    data class ViewItem(val name: String, val url: String, val selected: Boolean)

    data class UiState(
        val isAuto: Boolean = true,
        val autoServerName: String? = null,
        val defaultItems: List<ViewItem> = emptyList(),
        val customItems: List<ViewItem> = emptyList(),
        val lookupMode: PrivateLookupMode = PrivateLookupMode.OFF,
        val lookupServer: String = "",
    )
}
