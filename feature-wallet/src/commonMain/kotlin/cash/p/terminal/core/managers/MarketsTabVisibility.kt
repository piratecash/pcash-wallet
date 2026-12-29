package cash.p.terminal.core.managers

import cash.p.terminal.core.AppearanceSettingsStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/** The Markets tab is shown unless the user or the server has hidden it. */
class MarketsTabVisibility(
    private val appearanceStore: AppearanceSettingsStore,
    private val featureFlagsRepository: FeatureFlagsRepository,
) {
    val isVisible: Boolean
        get() = appearanceStore.marketsTabEnabledFlow.value && featureFlagsRepository.flags.value.markets.enabled

    val isVisibleFlow: Flow<Boolean> =
        combine(appearanceStore.marketsTabEnabledFlow, featureFlagsRepository.flags) { _, _ -> isVisible }
}
