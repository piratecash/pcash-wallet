package cash.p.terminal.modules.market.home

import cash.p.terminal.wallet.IWalletManager
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.imageUrl
import io.horizontalsystems.core.DispatcherProvider
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** Names of coins that p.cash does not know: from the local catalogue, then from the wallet. */
class FavoritesCatalogue(
    private val marketKit: MarketKitWrapper,
    private val walletManager: IWalletManager,
    private val dispatcherProvider: DispatcherProvider,
) {
    /** Wallet names of [entries] go stale when these change (account switch, wallets loaded after start). */
    val walletCoinUids: Flow<Set<String>> = walletManager.activeWalletsFlow
        .map { wallets -> wallets.mapTo(mutableSetOf()) { it.coin.uid } }
        .distinctUntilChanged()

    internal suspend fun entries(ids: Set<String>): List<MarketEntry> {
        if (ids.isEmpty()) return emptyList()
        val known = withContext(dispatcherProvider.io) { marketKit.fullCoins(ids.toList()) }.map {
            MarketEntry(it.coin.uid, it.coin.code, it.coin.name, it.coin.imageUrl, it.coin.marketCapRank, null, true)
        }
        val missing = ids - known.map { it.id }.toSet()
        val walletOnly = walletManager.activeWallets.map { it.coin }.distinctBy { it.uid }
            .filter { it.uid in missing }
            .map { MarketEntry(it.uid, it.code, it.name, it.image ?: it.imageUrl, null, null, false) }
        return known + walletOnly
    }
}
