package cash.p.terminal.core.adapters

import cash.p.terminal.network.pirate.domain.enity.MasterNodes
import cash.p.terminal.network.pirate.domain.repository.MasterNodesRepository
import io.horizontalsystems.bitcoincore.utils.NetworkUtils
import io.horizontalsystems.dashkit.MainNetDash
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class DashPeerAddressSourceTest {

    private val masterNodesRepository = mockk<MasterNodesRepository> {
        coEvery { getMasterNodes() } returns MasterNodes(listOf("9.9.9.9"))
    }

    @Before
    fun setUp() {
        mockkObject(NetworkUtils)
        every { NetworkUtils.resolvePeerHost(any()) } returns null
    }

    @After
    fun tearDown() {
        unmockkObject(NetworkUtils)
    }

    @Test
    fun peerAddresses_userPeersResolve_returnsThemWithoutMasternodes() = runTest {
        every { NetworkUtils.resolvePeerHost("node.example") } returns listOf("1.1.1.1")
        every { NetworkUtils.resolvePeerHost(MainNetDash.defaultSeeds.first()) } returns listOf("2.2.2.2")

        val addresses = source("node.example").peerAddresses()

        assertEquals(listOf("1.1.1.1"), addresses)
        coVerify(exactly = 0) { masterNodesRepository.getMasterNodes() }
    }

    @Test
    fun peerAddresses_userPeersEmpty_usesDefaultSeeds() = runTest {
        every { NetworkUtils.resolvePeerHost(MainNetDash.defaultSeeds.first()) } returns listOf("2.2.2.2")

        assertEquals(listOf("2.2.2.2"), source("").peerAddresses())
    }

    @Test
    fun peerAddresses_userPeerUnresolvable_fallsBackToSeeds() = runTest {
        every { NetworkUtils.resolvePeerHost(MainNetDash.defaultSeeds.last()) } returns listOf("3.3.3.3")

        assertEquals(listOf("3.3.3.3"), source("typo.example").peerAddresses())
    }

    @Test
    fun peerAddresses_userPeersAndSeedsUnresolved_usesMasternodeIps() = runTest {
        every { NetworkUtils.resolvePeerHost("9.9.9.9") } returns listOf("9.9.9.9")

        assertEquals(listOf("9.9.9.9"), source("typo.example").peerAddresses())
    }

    private fun source(userPeers: String) = DashPeerAddressSource(userPeers, masterNodesRepository)
}
