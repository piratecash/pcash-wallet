package cash.p.terminal.core.managers

import cash.p.terminal.core.factories.EvmAccountManagerFactory
import io.horizontalsystems.core.IBackgroundManager
import io.horizontalsystems.erc20kit.core.Erc20Kit
import io.horizontalsystems.ethereumkit.core.EthereumKit
import io.horizontalsystems.merkleiokit.MerkleTransactionAdapter
import io.horizontalsystems.core.entities.BlockchainType
import cash.p.terminal.wallet.MarketKitWrapper

class EvmBlockchainManager(
    private val backgroundManager: IBackgroundManager,
    private val syncSourceManager: EvmSyncSourceManager,
    marketKit: MarketKitWrapper,
    private val accountManagerFactory: EvmAccountManagerFactory,
    private val backgroundKeepAliveManager: BackgroundKeepAliveManager,
    private val networkErrorTracker: NetworkErrorTracker,
    private val offlineModeManager: OfflineModeManager,
    private val databaseKeys: EvmKitDatabaseKeyProvider,
    private val platformContexts: KitPlatformContexts,
) : EvmBlockchains by EvmBlockchainCatalog(marketKit) {
    /** Adapters of one chain start in parallel: lazy makes them share a single manager, hence a single kit. */
    private val evmKitManagersMap = blockchainTypes.associateWith { lazy { createEvmKitManagers(it) } }

    private fun getEvmKitManagerOrNull(blockchainType: BlockchainType): EvmKitManager? =
        evmKitManagersMap[blockchainType]?.takeIf { it.isInitialized() }?.value?.first

    fun syncTransactionHistory(blockchainType: BlockchainType) {
        getEvmKitManagerOrNull(blockchainType)?.evmKitWrapper?.evmKit?.syncTransactions()
    }

    fun syncTransactionHistory() {
        blockchainTypes.forEach(::syncTransactionHistory)
    }

    private fun createEvmKitManagers(blockchainType: BlockchainType): Pair<EvmKitManager, EvmAccountManager> {
        val evmKitManager = EvmKitManager(
            getChain(blockchainType),
            backgroundManager,
            syncSourceManager,
            backgroundKeepAliveManager,
            networkErrorTracker,
            offlineModeManager,
            databaseKeys,
            platformContexts,
        )
        return evmKitManager to accountManagerFactory.evmAccountManager(blockchainType, evmKitManager)
    }

    private fun getEvmKitManagers(blockchainType: BlockchainType): Pair<EvmKitManager, EvmAccountManager> =
        evmKitManagersMap.getValue(blockchainType).value

    fun getEvmKitManager(blockchainType: BlockchainType): EvmKitManager =
        getEvmKitManagers(blockchainType).first

    fun getEvmAccountManager(blockchainType: BlockchainType): EvmAccountManager =
        getEvmKitManagers(blockchainType).second

    /** Works without the key, so an account whose key is unreadable can still be deleted. */
    suspend fun clear(accountId: String) {
        blockchainTypes.mapNotNull(::getEvmKitManagerOrNull).forEach { it.stopFor(accountId) }
        val context = platformContexts.ethereum(accountId)
        val nameResolver = platformContexts.resolverFor(accountId)
        blockchainTypes.map(::getChain).forEach { chain ->
            EthereumKit.clear(context, chain, accountId, nameResolver)
            // Under opaque names it deletes no token database: deleting the account's directory does.
            Erc20Kit.clear(context, chain, accountId, nameResolver)
            MerkleTransactionAdapter.clear(context, chain, accountId, nameResolver)
        }
        databaseKeys.remove(accountId)
    }

    companion object {
        val blockchainTypes = EvmBlockchains.blockchainTypes
    }
}
