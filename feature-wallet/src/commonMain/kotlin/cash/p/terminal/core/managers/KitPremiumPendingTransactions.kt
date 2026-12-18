package cash.p.terminal.core.managers

import cash.p.terminal.premium.domain.reserve.PremiumPendingTransactions
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.erc20kit.decorations.ApproveEip20Decoration
import io.horizontalsystems.ethereumkit.core.EthereumKit
import io.horizontalsystems.ethereumkit.models.FullTransaction
import kotlinx.coroutines.rx2.await

/** Reads the BSC kit only when it runs for [accountId]: another account's kit knows nothing of this address. */
class KitPremiumPendingTransactions(
    private val evmBlockchainManager: EvmBlockchainManager,
) : PremiumPendingTransactions {
    override suspend fun hasUnminedSpend(accountId: String, address: String): Boolean {
        val kit = bscKit(accountId) ?: return false
        return kit.getPendingFullTransactions(emptyList())
            .any { it.isActiveFrom(address) && it.decoration !is ApproveEip20Decoration }
    }

    override suspend fun approveTxHashes(
        accountId: String,
        address: String,
        nonces: LongRange,
    ): Map<Long, Set<String>> {
        if (nonces.isEmpty()) return emptyMap()
        val kit = bscKit(accountId) ?: return emptyMap()
        val pending = kit.getPendingFullTransactions(emptyList())
        val recent = kit.getFullTransactionsAsync(emptyList(), limit = RECENT_TX_LIMIT).await()
        return (pending + recent)
            .asSequence()
            .filter { it.isActiveFrom(address) && it.decoration is ApproveEip20Decoration }
            .mapNotNull { tx ->
                val nonce = tx.transaction.nonce?.takeIf { it in nonces } ?: return@mapNotNull null
                val hash = tx.transaction.hashString.takeIf(String::isNotBlank) ?: return@mapNotNull null
                nonce to hash
            }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, hashes) -> hashes.toSet() }
    }

    private fun bscKit(accountId: String): EthereumKit? {
        val kitManager = evmBlockchainManager.getEvmKitManager(BlockchainType.BinanceSmartChain)
        if (kitManager.currentAccount?.id != accountId) return null
        return kitManager.evmKitWrapper?.evmKit
    }

    private fun FullTransaction.isActiveFrom(address: String): Boolean =
        transaction.from?.hex.equals(address, ignoreCase = true) &&
            !transaction.isFailed &&
            transaction.replacedWith == null

    private companion object {
        const val RECENT_TX_LIMIT = 20
    }
}
