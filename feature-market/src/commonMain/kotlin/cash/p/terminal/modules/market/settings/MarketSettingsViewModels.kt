package cash.p.terminal.modules.market.settings

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Toggles of the markets settings sheet: they apply at once. */
class MarketSettingsViewModel(private val settings: MarketHomeSettings) : ViewModel() {
    val uiState: StateFlow<MarketListSettings> = settings.values

    fun onCollectionsChange(enabled: Boolean) = settings.setCollectionsEnabled(enabled)

    fun onSparklinesChange(enabled: Boolean) = settings.setSparklinesEnabled(enabled)
}

/**
 * Draft of "list metrics": closing the sheet drops it, only [apply] saves it.
 * Scope it to the sheet that edits the list.
 */
class MarketMetricsViewModel(private val settings: MarketHomeSettings) : ViewModel() {
    private val draft = MutableStateFlow(settings.values.value.draft)
    val uiState: StateFlow<MetricsDraft> = draft.asStateFlow()

    fun onPresetSelect(preset: MetricsPreset) = draft.update { it.selectPreset(preset) }

    fun onAdd(metric: MarketMetric) = draft.update { it.add(metric) }

    fun onRemove(metric: MarketMetric) = draft.update { it.remove(metric) }

    fun onMoveUp(metric: MarketMetric) = draft.update { it.moveUp(metric) }

    fun onMoveDown(metric: MarketMetric) = draft.update { it.moveDown(metric) }

    fun onPageSizeSelect(size: Int) = draft.update { it.withPageSize(size) }

    fun onReset() = draft.update { it.reset() }

    fun apply() = settings.apply(draft.value)
}
