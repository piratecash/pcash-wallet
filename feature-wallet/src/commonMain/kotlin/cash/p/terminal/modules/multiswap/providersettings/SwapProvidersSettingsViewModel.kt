package cash.p.terminal.modules.multiswap.providersettings

import androidx.lifecycle.viewModelScope
import cash.p.terminal.modules.multiswap.providers.SwapProvidersRegistry
import cash.p.terminal.modules.multiswap.providers.SwapProvidersRepository
import io.horizontalsystems.core.ViewModelUiState
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.DrawableResource

class SwapProvidersSettingsViewModel(
    registry: SwapProvidersRegistry,
    private val repository: SwapProvidersRepository,
) : ViewModelUiState<SwapProvidersSettingsUiState>() {
    private val offer = registry.offer()

    init {
        viewModelScope.launch {
            repository.disabledIds.collect { emitState() }
        }
    }

    override fun createState(): SwapProvidersSettingsUiState =
        SwapProvidersSettingsUiState(
            items = offer.providers
                .sortedBy { it.title.lowercase() }
                .map { provider ->
                    SwapProviderItem(
                        id = provider.id,
                        title = provider.title,
                        icon = provider.icon,
                        enabled = !repository.isDisabled(provider.id),
                        mandatory = repository.isMandatory(provider.id),
                        iconUrl = provider.iconUrl,
                    )
                }
        )

    fun setProviderEnabled(providerId: String, enabled: Boolean) {
        repository.setDisabled(providerId, !enabled)
    }
}

data class SwapProvidersSettingsUiState(
    val items: List<SwapProviderItem>,
)

data class SwapProviderItem(
    val id: String,
    val title: String,
    val icon: DrawableResource,
    val enabled: Boolean,
    val mandatory: Boolean,
    val iconUrl: String? = null,
)
