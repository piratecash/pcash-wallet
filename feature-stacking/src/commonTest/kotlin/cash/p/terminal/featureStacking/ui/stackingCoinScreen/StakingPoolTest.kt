package cash.p.terminal.featureStacking.ui.stackingCoinScreen

import cash.p.terminal.network.pirate.domain.enity.Masternode
import cash.p.terminal.network.pirate.domain.enity.MasternodeStatus
import cash.p.terminal.network.pirate.domain.enity.MasternodeType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StakingPoolTest {

    @Test
    fun poolStatus_emptyPool_noForecast() {
        assertEquals(PoolStatus.NoForecast, poolStatus(poolCounts(emptyList())))
    }

    @Test
    fun poolStatus_allUnknown_noForecast() {
        val nodes = listOf(node(MasternodeStatus.UNKNOWN), node(MasternodeStatus.UNKNOWN))

        assertEquals(PoolStatus.NoForecast, poolStatus(poolCounts(nodes)))
    }

    @Test
    fun poolStatus_someUnknown_inQueueWithKnownCount() {
        val nodes = listOf(
            node(MasternodeStatus.ENABLED), node(MasternodeStatus.UNKNOWN), node(MasternodeStatus.BANNED),
        )

        assertEquals(PoolStatus.InQueue(queued = 1, total = 3), poolStatus(poolCounts(nodes)))
    }

    @Test
    fun poolStatus_noUnknown_active() {
        val nodes = listOf(node(MasternodeStatus.ENABLED), node(MasternodeStatus.NOT_FOUND))

        assertEquals(PoolStatus.Active(queued = 1, total = 2), poolStatus(poolCounts(nodes)))
    }

    @Test
    fun poolStatus_allQueued_active() {
        val nodes = listOf(node(MasternodeStatus.ENABLED), node(MasternodeStatus.ENABLED))

        assertEquals(PoolStatus.Active(2, 2), poolStatus(poolCounts(nodes)))
    }

    @Test
    fun poolStatus_onlyBanned_active() {
        assertEquals(PoolStatus.Active(0, 1), poolStatus(poolCounts(listOf(node(MasternodeStatus.BANNED)))))
    }

    @Test
    fun poolCounts_mixedTypes_splitsEvoAndRegular() {
        val nodes = listOf(MasternodeType.EVO, MasternodeType.REGULAR, MasternodeType.REGULAR).map { node(type = it) }
        val counts = poolCounts(nodes)

        assertEquals(1, counts.evo)
        assertEquals(2, counts.regular)
    }

    @Test
    fun toPoolStatus_everyServerStatus_isMapped() {
        assertEquals(
            listOf(PoolNodeStatus.QUEUED, PoolNodeStatus.BANNED, PoolNodeStatus.NOT_FOUND, PoolNodeStatus.UNKNOWN),
            MasternodeStatus.entries.map { it.toPoolStatus() },
        )
    }

    @Test
    fun number_nameWithHash_returnsNumber() {
        assertEquals(12, node(name = "EVO Masternode #12").number())
    }

    @Test
    fun number_nameWithoutHash_isNull() {
        assertNull(node(name = "EVO Masternode").number())
    }

    private fun node(
        status: MasternodeStatus = MasternodeStatus.ENABLED,
        type: MasternodeType = MasternodeType.REGULAR,
        name: String = "Node #1",
    ) = Masternode("id", name, type, status, collateral = null, nextPayment = null)
}
