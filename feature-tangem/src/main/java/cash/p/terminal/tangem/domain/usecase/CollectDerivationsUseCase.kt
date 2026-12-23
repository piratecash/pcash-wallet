package cash.p.terminal.tangem.domain.usecase

import cash.p.terminal.core.tryOrNull
import cash.p.terminal.tangem.domain.card.CardConfig
import cash.p.terminal.tangem.domain.derivation.DerivationConfig
import cash.p.terminal.tangem.domain.getDerivationStyle
import cash.p.terminal.tangem.domain.getPurpose
import cash.p.terminal.tangem.domain.model.BlockchainToDerive
import cash.p.terminal.wallet.entities.TokenQuery
import com.tangem.common.card.Card
import com.tangem.common.extensions.ByteArrayKey
import com.tangem.common.extensions.toMapKey
import com.tangem.crypto.hdWallet.DerivationPath

class CollectDerivationsUseCase {

    operator fun invoke(
        card: Card,
        config: CardConfig,
        blockchainsToDerive: List<TokenQuery>
    ): Map<ByteArrayKey, List<DerivationPath>> {
        if (!card.settings.isHDWalletAllowed || card.wallets.isEmpty()) return emptyMap()

        val derivationStyle = card.getDerivationStyle() ?: return emptyMap()
        val blockchains = mapToBlockchainsToDerive(derivationStyle.getConfig(), blockchainsToDerive)
        val derivations = mutableMapOf<ByteArrayKey, LinkedHashSet<DerivationPath>>()

        blockchains.forEach { blockchain ->
            val curve = config.primaryCurve(blockchain.blockchainType)
            val wallet = card.wallets.firstOrNull { it.curve == curve } ?: return@forEach
            if (wallet.chainCode == null) return@forEach

            val path = blockchain.derivationPath ?: return@forEach
            derivations.getOrPut(wallet.publicKey.toMapKey()) { LinkedHashSet() }.add(path)
        }

        return derivations.mapValues { it.value.toList() }
    }

    private fun mapToBlockchainsToDerive(
        derivationConfig: DerivationConfig,
        blockchainsToDerive: List<TokenQuery>
    ) = blockchainsToDerive.mapNotNull { (blockchainType, tokenType) ->
        val derivationPath = tryOrNull {
            derivationConfig.derivations(
                blockchainType,
                tokenType.getPurpose()
            ).values.firstOrNull()
        } ?: return@mapNotNull null
        BlockchainToDerive(blockchainType, derivationPath)
    }
}
