package cash.p.terminal.modules.market.data

import cash.p.terminal.network.pirate.domain.market.RankPoint

object RankChangeCalculator {

    /**
     * Old rank minus [current]. The journal holds only changes, so the old rank is the last record not later than
     * [startMs]. An empty journal means the place did not change; records that all start later leave it unknown.
     */
    fun calculate(journal: List<RankPoint>, startMs: Long, current: Int?): Int? {
        if (journal.isEmpty()) return 0
        val old = journal.lastOrNull { it.timeMs <= startMs }?.rank
        return if (old != null && current != null) old - current else null
    }
}
