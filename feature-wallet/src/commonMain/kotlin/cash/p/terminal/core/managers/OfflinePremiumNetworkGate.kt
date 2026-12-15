package cash.p.terminal.core.managers

import cash.p.terminal.premium.domain.PremiumNetworkGate
import io.horizontalsystems.core.entities.BlockchainType

class OfflinePremiumNetworkGate(private val offlineModeManager: OfflineModeManager) : PremiumNetworkGate {
    override fun isBscPaused(accountId: String): Boolean =
        offlineModeManager.isNetworkPaused(OfflineKey(accountId, BlockchainType.BinanceSmartChain))
}
