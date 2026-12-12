package cash.p.terminal.core.adapters

import cash.p.terminal.core.splitToAddresses
import cash.p.terminal.network.pirate.domain.repository.MasterNodesRepository
import io.horizontalsystems.bitcoincore.core.IPeerAddressSource
import io.horizontalsystems.bitcoincore.utils.NetworkUtils
import io.horizontalsystems.dashkit.MainNetDash
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** User peers first, then the Dash seeds, then masternodes from our API: the first tier that resolves wins. */
internal class DashPeerAddressSource(
    private val userPeers: String,
    private val masterNodesRepository: MasterNodesRepository,
) : IPeerAddressSource {

    override suspend fun peerAddresses(): List<String> =
        resolve(userPeers.splitToAddresses())
            .ifEmpty { resolve(MainNetDash.defaultSeeds) }
            .ifEmpty { resolve(masterNodesRepository.getMasterNodes().ips) }

    private suspend fun resolve(hosts: List<String>): List<String> = hosts.flatMap { host ->
        // Resolution blocks; a stopped peer group must not keep resolving the rest of the list.
        currentCoroutineContext().ensureActive()
        NetworkUtils.resolvePeerHost(host).orEmpty()
    }
}
