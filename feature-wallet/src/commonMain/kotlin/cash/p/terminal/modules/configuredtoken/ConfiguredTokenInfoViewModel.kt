package cash.p.terminal.modules.configuredtoken

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import cash.p.terminal.core.assetUrl
import cash.p.terminal.core.eip20TokenUrl
import cash.p.terminal.core.iconPlaceholder
import cash.p.terminal.core.jettonUrl
import cash.p.terminal.modules.configuredtoken.ConfiguredTokenInfoType.Contract
import cash.p.terminal.modules.configuredtoken.ConfiguredTokenInfoType.Guide
import cash.p.terminal.ui_compose.components.ImageSource
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.alternativeImageUrl
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.imageUrl
import io.horizontalsystems.core.imageUrl

class ConfiguredTokenInfoViewModel(
    private val token: Token,
    private val getTokenGuideDetails: GetTokenGuideDetailsUseCase,
) : ViewModel() {

    var uiState by mutableStateOf(
        ConfiguredTokenInfoUiState(
            iconSource = ImageSource.Remote(
                token.coin.imageUrl,
                token.iconPlaceholder,
                token.coin.alternativeImageUrl
            ),
            title = token.coin.code,
            subtitle = token.coin.name,
            tokenInfoType = token.guide?.let { Guide(it) } ?: contract()
        )
    )
        private set

    /** Called on every opening: the birthday height may have been saved since the last one. */
    suspend fun load() {
        val info = uiState.tokenInfoType as? Guide ?: return
        val details = getTokenGuideDetails(token, info.guide)
        uiState = uiState.copy(tokenInfoType = info.copy(details = details))
    }

    private fun contract(): Contract? = when (val type = token.type) {
        is TokenType.Eip20 -> contract(type.address, token.blockchain.eip20TokenUrl(type.address))
        is TokenType.Spl -> contract(type.address, token.blockchain.eip20TokenUrl(type.address))
        is TokenType.Jetton -> contract(type.address, token.blockchain.jettonUrl(type.address))
        is TokenType.TonW5Jetton -> contract(type.address, token.blockchain.jettonUrl(type.address))
        is TokenType.Asset -> contract(
            "${type.code}:${type.issuer}",
            token.blockchain.assetUrl(type.code, type.issuer)
        )

        TokenType.Native,
        TokenType.TonW5Native,
        TokenType.Mweb,
        is TokenType.Derived,
        is TokenType.AddressTyped,
        is TokenType.AddressSpecTyped,
        is TokenType.Trc10,
        is TokenType.ThorchainAsset,
        is TokenType.Unsupported -> null
    }

    private fun contract(reference: String, explorerUrl: String?) =
        Contract(reference, token.blockchain.type.imageUrl, explorerUrl)
}

data class ConfiguredTokenInfoUiState(
    val iconSource: ImageSource,
    val title: String,
    val subtitle: String,
    val tokenInfoType: ConfiguredTokenInfoType?
)

sealed class ConfiguredTokenInfoType {
    data class Contract(
        val reference: String,
        val platformImageUrl: String,
        val explorerUrl: String?
    ) : ConfiguredTokenInfoType()

    data class Guide(
        val guide: TokenGuide,
        val details: TokenGuideDetails = TokenGuideDetails()
    ) : ConfiguredTokenInfoType()
}
