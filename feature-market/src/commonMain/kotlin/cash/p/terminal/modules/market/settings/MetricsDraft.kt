package cash.p.terminal.modules.market.settings

const val DEFAULT_PAGE_SIZE = 10
val PAGE_SIZES = listOf(10, 25, 50, 100)

/** Edits of "list metrics" that are applied or thrown away as a whole. Every operation returns a valid draft. */
data class MetricsDraft(
    val pageSize: Int = DEFAULT_PAGE_SIZE,
    val preset: MetricsPreset = MetricsPreset.Classic,
    val custom: List<MarketMetric> = emptyList(),
) {
    val metrics: List<MarketMetric> get() = if (preset == MetricsPreset.Custom) custom else preset.metrics

    /** Metrics that can still be added: the ones not in the list yet. */
    val available: List<MarketMetric> get() = MarketMetric.entries - metrics.toSet()

    val canRemove: Boolean get() = metrics.size > 1

    fun canMoveUp(metric: MarketMetric) = metrics.indexOf(metric) > 0

    fun canMoveDown(metric: MarketMetric) = metrics.indexOf(metric).let { it in 0 until metrics.lastIndex }

    fun selectPreset(selected: MetricsPreset) = when {
        selected != MetricsPreset.Custom -> copy(preset = selected)
        else -> copy(preset = selected, custom = custom.ifEmpty { metrics })
    }

    fun add(metric: MarketMetric) = if (metric in metrics) this else edit { it + metric }

    fun remove(metric: MarketMetric) = if (metric !in metrics || !canRemove) this else edit { it - metric }

    fun moveUp(metric: MarketMetric) = if (canMoveUp(metric)) edit { it.swap(metric, -1) } else this

    fun moveDown(metric: MarketMetric) = if (canMoveDown(metric)) edit { it.swap(metric, 1) } else this

    fun withPageSize(size: Int) = if (size in PAGE_SIZES) copy(pageSize = size) else this

    fun reset() = MetricsDraft()

    private fun edit(change: (List<MarketMetric>) -> List<MarketMetric>) =
        copy(preset = MetricsPreset.Custom, custom = change(metrics))

    private fun List<MarketMetric>.swap(metric: MarketMetric, step: Int): List<MarketMetric> {
        val from = indexOf(metric)
        return toMutableList().apply { add(from + step, removeAt(from)) }
    }
}
