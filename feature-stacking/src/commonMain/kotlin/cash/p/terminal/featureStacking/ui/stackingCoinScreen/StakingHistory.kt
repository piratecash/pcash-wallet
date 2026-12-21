package cash.p.terminal.featureStacking.ui.stackingCoinScreen

import cash.p.terminal.network.pirate.domain.enity.Stake
import cash.p.terminal.network.pirate.domain.enity.StakePage

internal const val HISTORY_PAGE_SIZE = 50

/** History rows kept by id, newest first. Each row is replaced as a whole, never merged field by field. */
internal data class StakingHistory(
    val rows: List<Stake> = emptyList(),
    val reachedEnd: Boolean = false,
    /** Counted, not derived from [rows]: rows shifted by new accruals overlap and are stored once. */
    val nextPage: Int = 1,
) {
    /** Appends the unseen rows of a later [page] and replaces the known ones in place. */
    fun withPage(page: StakePage): StakingHistory {
        val replacements = page.items.associateBy { it.id }
        val knownIds = rows.mapTo(HashSet()) { it.id }
        val merged = rows.map { replacements[it.id] ?: it } + page.items.filter { it.id !in knownIds }
        return StakingHistory(merged, page.items.isEmpty() || page.endReached(merged.size), nextPage + 1)
    }

    /** Merges a freshly loaded first page; a page sharing no id with the stored rows replaces them. */
    fun refreshedWith(page: StakePage): StakingHistory {
        val knownIds = rows.mapTo(HashSet()) { it.id }
        if (page.items.none { it.id in knownIds }) {
            return StakingHistory(page.items, page.endReached(page.items.size), nextPage = 2)
        }
        val replacements = page.items.associateBy { it.id }
        val merged = page.items.filter { it.id !in knownIds } + rows.map { replacements[it.id] ?: it }
        return copy(rows = merged, reachedEnd = page.totalCount?.let { merged.size >= it } ?: reachedEnd)
    }

    private fun StakePage.endReached(rowCount: Int): Boolean =
        totalCount?.let { rowCount >= it } ?: (items.size < HISTORY_PAGE_SIZE)
}
