package cash.p.terminal.featureStacking.ui.stackingCoinScreen

import cash.p.terminal.network.pirate.domain.enity.Masternode
import cash.p.terminal.network.pirate.domain.enity.MasternodeStatus
import cash.p.terminal.network.pirate.domain.enity.MasternodeType

internal enum class PoolNodeStatus { QUEUED, BANNED, NOT_FOUND, UNKNOWN }

internal fun MasternodeStatus.toPoolStatus() = when (this) {
    MasternodeStatus.ENABLED -> PoolNodeStatus.QUEUED
    MasternodeStatus.BANNED -> PoolNodeStatus.BANNED
    MasternodeStatus.NOT_FOUND -> PoolNodeStatus.NOT_FOUND
    MasternodeStatus.UNKNOWN -> PoolNodeStatus.UNKNOWN
}

internal data class PoolCounts(
    val total: Int,
    val evo: Int,
    val byStatus: Map<PoolNodeStatus, Int>,
) {
    val regular: Int get() = total - evo
    fun of(status: PoolNodeStatus): Int = byStatus[status] ?: 0

    /** The server has no fresh forecast for any node. */
    val noForecast: Boolean get() = total == 0 || of(PoolNodeStatus.UNKNOWN) == total
}

internal fun poolCounts(nodes: List<Masternode>) = PoolCounts(
    total = nodes.size,
    evo = nodes.count { it.type == MasternodeType.EVO },
    byStatus = nodes.groupingBy { it.status.toPoolStatus() }.eachCount(),
)

internal sealed interface PoolStatus {
    data object NoForecast : PoolStatus

    /** Some nodes have no forecast, so [queued] out of [total] is only what is known. */
    data class InQueue(val queued: Int, val total: Int) : PoolStatus
    data class Active(val queued: Int, val total: Int) : PoolStatus
}

internal fun poolStatus(counts: PoolCounts): PoolStatus {
    val queued = counts.of(PoolNodeStatus.QUEUED)
    return when {
        counts.noForecast -> PoolStatus.NoForecast
        counts.of(PoolNodeStatus.UNKNOWN) > 0 -> PoolStatus.InQueue(queued, counts.total)
        else -> PoolStatus.Active(queued, counts.total)
    }
}

/** The number after `#` in "EVO Masternode #3"; null when the name has none. */
internal fun Masternode.number(): Int? = Regex("#(\\d+)").find(name)?.groupValues?.get(1)?.toIntOrNull()
