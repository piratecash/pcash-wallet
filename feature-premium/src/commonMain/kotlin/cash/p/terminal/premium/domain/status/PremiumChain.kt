package cash.p.terminal.premium.domain.status

import cash.p.terminal.network.binance.api.BinanceApi
import cash.p.terminal.premium.data.config.PremiumConfig.FINALITY_BLOCKS
import cash.p.terminal.premium.data.config.PremiumConfig.SNAPSHOT_BLOCK
import cash.p.terminal.premium.data.database.PremiumDatabaseRouter
import cash.p.terminal.premium.data.database.sessionDatabase
import cash.p.terminal.premium.data.model.PremiumChainMeta
import cash.p.terminal.premium.domain.rule.ChainMoment
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlin.concurrent.Volatile

/** Where the chain stands against the snapshot. */
internal sealed interface ChainPhase {
    /** The snapshot block is not finalized yet: the old thresholds apply to the current balances. */
    data class Promo(val head: Long, val finalizedBlock: Long) : ChainPhase

    data class Settled(val finalized: ChainMoment, val snapshot: ChainMoment) : ChainPhase
}

internal enum class SnapshotPhase { UNKNOWN, PROMO, SETTLED }

internal class PremiumChain(
    private val binanceApi: BinanceApi,
    private val premiumDatabaseRouter: PremiumDatabaseRouter,
) {
    private val metaDao get() = premiumDatabaseRouter.sessionDatabase.premiumChainMetaDao()

    /** What this device last saw of the snapshot; read without suspending. Settled never goes back. */
    @Volatile
    var snapshotPhase: SnapshotPhase = SnapshotPhase.UNKNOWN
        private set

    suspend fun hydrate() {
        if (metaDao.get() != null) snapshotPhase = SnapshotPhase.SETTLED
    }

    /** Null when the chain cannot be read. */
    suspend fun phase(): ChainPhase? {
        val head = binanceApi.headBlock() ?: return null
        val finalizedBlock = head - FINALITY_BLOCKS
        if (finalizedBlock < SNAPSHOT_BLOCK) {
            // A lagging node after the snapshot was seen finalized: unknown, not the promo again.
            if (snapshotPhase == SnapshotPhase.SETTLED) return null
            if (snapshotPhase == SnapshotPhase.UNKNOWN) snapshotPhase = SnapshotPhase.PROMO
            return ChainPhase.Promo(head, finalizedBlock)
        }
        // The promo is over whether or not the timestamps below can be read.
        snapshotPhase = SnapshotPhase.SETTLED
        val finalizedTimestamp = binanceApi.blockTimestamp(finalizedBlock) ?: return null
        val snapshot = snapshot() ?: return null
        return ChainPhase.Settled(ChainMoment(finalizedBlock, finalizedTimestamp), snapshot)
    }

    /** The countdown is (snapshot − head) blocks of the average time of the last [AVERAGE_WINDOW] blocks. */
    suspend fun countdown(promo: ChainPhase.Promo): PromoCountdownInputs? = coroutineScope {
        val headDeferred = async { binanceApi.blockTimestamp(promo.head) }
        val oldestDeferred = async { binanceApi.blockTimestamp(promo.head - AVERAGE_WINDOW) }
        val headTimestamp = headDeferred.await() ?: run {
            oldestDeferred.cancel()
            return@coroutineScope null
        }
        val oldest = oldestDeferred.await() ?: return@coroutineScope null
        PromoCountdownInputs(
            snapshotBlock = SNAPSHOT_BLOCK,
            headBlock = promo.head,
            finalizedBlock = promo.finalizedBlock,
            headTimestamp = headTimestamp,
            averageBlockMillis = (headTimestamp - oldest) * MILLIS_PER_SECOND / AVERAGE_WINDOW,
        )
    }

    // Read once and kept: a finalized block never changes its timestamp.
    private suspend fun snapshot(): ChainMoment? {
        val timestamp = metaDao.get()?.snapshotTimestamp
            ?: binanceApi.blockTimestamp(SNAPSHOT_BLOCK)?.also { metaDao.upsert(PremiumChainMeta(it)) }
            ?: return null
        return ChainMoment(SNAPSHOT_BLOCK, timestamp)
    }

    private companion object {
        const val AVERAGE_WINDOW = 10_000L
        const val MILLIS_PER_SECOND = 1000L
    }
}
