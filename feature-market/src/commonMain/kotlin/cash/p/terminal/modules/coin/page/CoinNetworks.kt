package cash.p.terminal.modules.coin.page

import cash.p.terminal.core.assetUrl
import cash.p.terminal.core.eip20TokenUrl
import cash.p.terminal.core.jettonUrl
import cash.p.terminal.core.order
import cash.p.terminal.modules.market.data.HoldingWallet
import cash.p.terminal.network.pirate.domain.market.CoinCard
import cash.p.terminal.network.pirate.domain.market.CoinNetwork
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.imageUrl

/** What the wallet can do with one network of the coin. */
enum class NetworkWalletState {
    /** No wallet, or the wallet cannot hold it: no action. */
    Unavailable,

    /** The balances are still loading: no action. */
    Loading,
    NotAdded,

    /** Added with a zero balance. */
    CanHide,

    /** Added, the balance has not been received: only opening the wallet. */
    BalanceUnknown,

    /** Added with a balance, or with a hidden one: telling them apart would disclose it. */
    InWallet,
}

/** [contract] is null for the main network of the coin; [wallet] opens its page. */
data class NetworkRow(
    val id: String,
    val name: String,
    val imageUrl: String?,
    val contract: String?,
    val explorerUrl: String?,
    val walletState: NetworkWalletState,
    val wallet: Wallet?,
)

/** A network of the coin with its tokens from the local catalogue, empty when the catalogue lacks it. */
internal data class CoinNetworkItem(
    val id: String,
    val name: String,
    val imageUrl: String?,
    val contract: String?,
    val explorerUrl: String?,
    val tokens: List<Token>,
)

internal fun networkWalletState(
    wallets: List<HoldingWallet>,
    isAddable: Boolean,
    isLoading: Boolean,
    isHidden: Boolean,
    canChangeWallets: Boolean,
): NetworkWalletState = when {
    wallets.isEmpty() && !(isAddable && canChangeWallets) -> NetworkWalletState.Unavailable
    isLoading -> NetworkWalletState.Loading
    wallets.isEmpty() -> NetworkWalletState.NotAdded
    isHidden || !canChangeWallets -> NetworkWalletState.InWallet
    wallets.any { it.isSynced && !it.isEmpty } -> NetworkWalletState.InWallet
    wallets.any { !it.isSynced } -> NetworkWalletState.BalanceUnknown
    else -> NetworkWalletState.CanHide
}

/** Networks known to the local catalogue, then those only the card has; the main network is first. */
internal fun coinNetworks(card: CoinCard?, tokens: List<Token>): List<CoinNetworkItem> {
    val sites = card?.links?.blockchainSite.orEmpty().toLinks().map { it.url }
    val known = tokens.sortedBy { it.blockchainType.order }
        .groupBy { networkId(it.blockchain.uid, it.type.contract) }
        .map { (id, group) -> group.toNetwork(id, sites) }
    val knownIds = known.map { it.id }.toSet()
    val fromCard = card?.networks.orEmpty().map { it.toNetwork(sites) }.filter { it.id !in knownIds }
    return (known + fromCard).sortedBy { it.contract != null }
}

private fun networkId(blockchain: String, contract: String?) =
    listOfNotNull(blockchain, contract?.lowercase()).joinToString(":")

private fun List<Token>.toNetwork(id: String, sites: List<String>): CoinNetworkItem {
    val token = first()
    val contract = token.type.contract
    return CoinNetworkItem(
        id = id,
        name = token.blockchain.name,
        imageUrl = token.blockchainType.imageUrl,
        contract = contract,
        explorerUrl = token.explorerUrl ?: sites.explorerOf(contract),
        tokens = sortedBy { it.type.order },
    )
}

private fun CoinNetwork.toNetwork(sites: List<String>): CoinNetworkItem {
    val address = contract?.takeIf { it.isNotBlank() }
    return CoinNetworkItem(
        id = networkId(id, address),
        name = name?.takeIf { it.isNotBlank() } ?: id,
        imageUrl = imageUrl?.takeIf { it.isNotBlank() }?.let { if (it.startsWith("/")) "https://p.cash$it" else it },
        contract = address,
        explorerUrl = sites.explorerOf(address),
        tokens = emptyList(),
    )
}

private fun List<String>.explorerOf(contract: String?) =
    if (contract == null) firstOrNull() else firstOrNull { it.contains(contract, ignoreCase = true) }

private val Token.explorerUrl: String?
    get() = when (val type = type) {
        is TokenType.Eip20 -> blockchain.eip20TokenUrl(type.address)
        is TokenType.Spl -> blockchain.eip20TokenUrl(type.address)
        is TokenType.Jetton -> blockchain.jettonUrl(type.address)
        is TokenType.TonW5Jetton -> blockchain.jettonUrl(type.address)
        is TokenType.Asset -> blockchain.assetUrl(type.code, type.issuer)
        else -> null
    }

private val TokenType.contract: String?
    get() = when (this) {
        is TokenType.Derived, is TokenType.AddressTyped, is TokenType.AddressSpecTyped -> null
        else -> values.reference.takeIf { it.isNotBlank() }
    }
