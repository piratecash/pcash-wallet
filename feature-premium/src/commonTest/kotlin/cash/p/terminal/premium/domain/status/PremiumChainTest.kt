package cash.p.terminal.premium.domain.status

import cash.p.terminal.network.binance.api.BinanceApi
import cash.p.terminal.premium.data.config.PremiumConfig.FINALITY_BLOCKS
import cash.p.terminal.premium.data.config.PremiumConfig.SNAPSHOT_BLOCK
import cash.p.terminal.premium.data.dao.PremiumChainMetaDao
import cash.p.terminal.premium.data.database.PremiumDatabase
import cash.p.terminal.premium.data.database.PremiumDatabaseRouter
import cash.p.terminal.premium.data.model.PremiumChainMeta
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class PremiumChainTest {
    private val binanceApi = mockk<BinanceApi>()
    private val metaDao = object : PremiumChainMetaDao {
        var meta: PremiumChainMeta? = null
        override suspend fun get() = meta
        override suspend fun upsert(meta: PremiumChainMeta) {
            this.meta = meta
        }
    }
    private val database = mockk<PremiumDatabase> { every { premiumChainMetaDao() } returns metaDao }
    private val chain = PremiumChain(
        binanceApi,
        object : PremiumDatabaseRouter {
            override val rootLevel = 0
            override fun forLevel(level: Int) = database
        },
    )

    @Test
    fun phase_headPastSnapshotTimestampUnreadable_promoNotKept() = runTest {
        coEvery { binanceApi.headBlock() } returns SNAPSHOT_BLOCK
        assertIs<ChainPhase.Promo>(chain.phase())
        coEvery { binanceApi.headBlock() } returns SNAPSHOT_BLOCK + FINALITY_BLOCKS
        coEvery { binanceApi.blockTimestamp(any()) } returns null

        assertNull(chain.phase())
        assertNotEquals(SnapshotPhase.PROMO, chain.snapshotPhase)
    }

    @Test
    fun phase_laggingHeadAfterSettlement_unknownNotPromo() = runTest {
        coEvery { binanceApi.headBlock() } returns SNAPSHOT_BLOCK + FINALITY_BLOCKS
        coEvery { binanceApi.blockTimestamp(any()) } returns SNAPSHOT_TIME
        assertIs<ChainPhase.Settled>(chain.phase())
        coEvery { binanceApi.headBlock() } returns SNAPSHOT_BLOCK

        assertNull(chain.phase())
    }

    @Test
    fun countdown_fetchesBlockTimestampsConcurrently_completesInSingleDelay() = runTest {
        coEvery { binanceApi.blockTimestamp(any()) } coAnswers {
            delay(1_000L)
            if (firstArg<Long>() == 20_000L) 1_700_010_000L else 1_700_000_000L
        }

        val result = chain.countdown(ChainPhase.Promo(head = 20_000L, finalizedBlock = 19_980L))

        assertNotNull(result)
        assertEquals(1_000L, testScheduler.currentTime)
        assertEquals(1_700_010_000L, result.headTimestamp)
        assertEquals(1_000L, result.averageBlockMillis)
    }

    private companion object {
        const val SNAPSHOT_TIME = 1_765_238_400L
    }
}
