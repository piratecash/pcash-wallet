package cash.p.terminal.modules.market.chart

/**
 * Rank line for [range] from a journal that stores only changes (ascending, may reach back past the
 * range start). The journal is empty: the rank did not change and stays at [currentRank]. No entry
 * at or before the start: the line begins at the first entry. The last rank holds until the range end.
 */
fun rankSteps(journal: List<SeriesPoint>, currentRank: Double?, range: TimeRange): List<SeriesPoint> {
    if (journal.isEmpty()) {
        return currentRank?.let { listOf(SeriesPoint(range.start, it), SeriesPoint(range.end, it)) }.orEmpty()
    }
    val points = journal.recordsIn(range)
    val last = points.lastOrNull() ?: return emptyList()
    return if (last.time < range.end) points + SeriesPoint(range.end, last.value) else points
}

/** The record in force at the range start, moved to it, and the records inside the range. */
fun List<SeriesPoint>.recordsIn(range: TimeRange): List<SeriesPoint> {
    val atStart = lastOrNull { it.time <= range.start }
    return listOfNotNull(atStart?.copy(time = range.start)) + filter { it.time > range.start && it.time <= range.end }
}
