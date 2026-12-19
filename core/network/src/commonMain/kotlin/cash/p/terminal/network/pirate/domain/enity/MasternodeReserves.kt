package cash.p.terminal.network.pirate.domain.enity

import java.math.BigDecimal
import kotlin.time.Instant

enum class MasternodeType { EVO, REGULAR }

enum class MasternodeStatus { ENABLED, BANNED, NOT_FOUND, UNKNOWN }

data class Masternode(
    val id: String,
    val name: String,
    val type: MasternodeType,
    val status: MasternodeStatus,
    val collateral: BigDecimal?,
    val nextPayment: Instant?,
)

data class MasternodeReserves(val nodes: List<Masternode>) {
    /** Null when any node has no collateral: a partial sum would understate the pool. */
    val lockedTotal: BigDecimal? =
        if (nodes.any { it.collateral == null }) null else nodes.sumOf { it.collateral ?: BigDecimal.ZERO }
}
