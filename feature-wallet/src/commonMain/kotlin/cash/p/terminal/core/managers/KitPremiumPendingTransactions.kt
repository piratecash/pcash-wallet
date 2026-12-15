package cash.p.terminal.core.managers

import cash.p.terminal.premium.domain.reserve.PremiumPendingTransactions
import io.horizontalsystems.core.entities.BlockchainType

/** Reads the BSC kit only when it runs for [accountId]: another account's kit knows nothing of this address. */
class KitPremiumPendingTransactions(
    private val evmBlockchainManager: EvmBlockchainManager,
) : PremiumPendingTransactions {
    override suspend fun hasUnmined(accountId: String, address: String): Boolean {
        val kitManager = evmBlockchainManager.getEvmKitManager(BlockchainType.BinanceSmartChain)
        if (kitManager.currentAccount?.id != accountId) return false
        val kit = kitManager.evmKitWrapper?.evmKit ?: return false
        return kit.getPendingFullTransactions(emptyList())
            .any { it.transaction.from?.hex.equals(address, ignoreCase = true) }
    }
}
