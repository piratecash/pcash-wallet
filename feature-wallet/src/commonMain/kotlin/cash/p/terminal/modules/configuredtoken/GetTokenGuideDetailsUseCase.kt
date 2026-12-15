package cash.p.terminal.modules.configuredtoken

import cash.p.terminal.core.eip20TokenUrl
import cash.p.terminal.core.jettonUrl
import cash.p.terminal.core.managers.RestoreSettingsManager
import cash.p.terminal.modules.configuredtoken.VariantDetails.Network
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.DispatcherProvider
import io.horizontalsystems.core.entities.BlockchainType
import kotlinx.coroutines.withContext

/** The stored part of a [TokenGuide]; [explorerUrls] are keyed by contract address. */
data class TokenGuideDetails(
    val birthdayHeight: Long? = null,
    val explorerUrls: Map<String, String> = emptyMap(),
)

class GetTokenGuideDetailsUseCase(
    private val accountManager: IAccountManager,
    private val restoreSettingsManager: RestoreSettingsManager,
    private val marketKit: MarketKitWrapper,
    private val dispatcherProvider: DispatcherProvider,
) {
    suspend operator fun invoke(token: Token, guide: TokenGuide) = withContext(dispatcherProvider.io) {
        TokenGuideDetails(birthdayHeight(token), explorerUrls(guide))
    }

    private fun birthdayHeight(token: Token): Long? {
        if (token.type != TokenType.Mweb && token.type !is TokenType.AddressSpecTyped) return null
        val account = accountManager.activeAccount ?: return null
        return restoreSettingsManager.settings(account, token.blockchainType).birthdayHeight
    }

    private fun explorerUrls(guide: TokenGuide): Map<String, String> = buildMap {
        guide.variants.forEach { variant ->
            val network = variant.details as? Network ?: return@forEach
            val address = network.contract?.address ?: return@forEach
            explorerUrl(network.blockchainType, address)?.let { put(address, it) }
        }
    }

    private fun explorerUrl(blockchainType: BlockchainType, address: String): String? {
        val blockchain = marketKit.blockchain(blockchainType.uid) ?: return null
        return if (blockchainType == BlockchainType.Ton) {
            blockchain.jettonUrl(address)
        } else {
            blockchain.eip20TokenUrl(address)
        }
    }
}
