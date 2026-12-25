package cash.p.terminal.core.managers

import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.thorchainkit.network.Network

// Single owner of the chain -> kit-network mapping. ThorchainKitManagers and the address layer
// (AddressHandlerThorchain) both derive their Network from here instead of repeating it.
val BlockchainType.thorchainNetwork: Network
    get() = when (this) {
        BlockchainType.Thorchain -> Network.Mainnet
        BlockchainType.Mayachain -> Network.MayaMainnet
        else -> throw IllegalArgumentException("No THORChain network for $uid")
    }

/** The denom [tokenType] is held in on this network; null for a type the network does not have. */
fun Network.bankDenom(tokenType: TokenType): String? = when (tokenType) {
    TokenType.Native -> nativeDenom
    is TokenType.ThorchainAsset -> tokenType.denom
    else -> null
}

val Token.thorchainDenom: String?
    get() = when (blockchainType) {
        BlockchainType.Thorchain, BlockchainType.Mayachain -> blockchainType.thorchainNetwork.bankDenom(type)
        else -> null
    }
