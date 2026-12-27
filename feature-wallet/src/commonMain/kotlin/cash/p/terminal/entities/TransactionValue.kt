package cash.p.terminal.entities

import cash.p.terminal.resources.Res
import cash.p.terminal.resources.icon_24_nft_placeholder
import cash.p.terminal.resources.the_open_network_jetton
import cash.p.terminal.wallet.alternativeImageUrl
import cash.p.terminal.core.iconPlaceholder
import cash.p.terminal.wallet.amount.AmountUnit
import cash.p.terminal.wallet.amount.CoinAmountFormatter
import cash.p.terminal.wallet.imageUrl
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.badge
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenQuery
import java.math.BigDecimal
import java.math.BigInteger
import org.jetbrains.compose.resources.DrawableResource

sealed interface TransactionValue {
    val fullName: String
    val coinUid: String
    val coinCode: String
    val coin: Coin?
    val badge: String?
    val coinIconUrl: String?
    val alternativeCoinIconUrl: String?
    val coinIconPlaceholder: DrawableResource?
    val decimalValue: BigDecimal?
    val decimals: Int?
    val zeroValue: Boolean
    val isMaxValue: Boolean
    val abs: TransactionValue
    val formattedString: String

    data class JettonValue(
        val name: String,
        val symbol: String,
        override val decimals: Int,
        val value: BigDecimal,
        val image: String?
    ) : TransactionValue {
        override val fullName = name
        override val coinUid = symbol
        override val coinCode = symbol
        override val coin = null
        override val badge = "JETTON"
        override val coinIconUrl = image
        override val alternativeCoinIconUrl = null
        override val coinIconPlaceholder = Res.drawable.the_open_network_jetton
        override val decimalValue = value
        override val zeroValue: Boolean
            get() = value.compareTo(BigDecimal.ZERO) == 0
        override val isMaxValue: Boolean
            get() = value.isMaxValue(decimals)
        override val abs: TransactionValue
            get() = copy(value = value.abs())
        override val formattedString: String
            get() = "n/a"

    }

    data class CoinValue(val token: Token, val value: BigDecimal) : TransactionValue {
        override val coin: Coin = token.coin
        override val badge: String? = token.badge
        override val coinIconUrl = token.coin.imageUrl
        override val alternativeCoinIconUrl = token.coin.alternativeImageUrl
        override val coinIconPlaceholder = token.fullCoin.iconPlaceholder
        override val coinUid: String = coin.uid
        override val fullName: String = coin.name
        override val coinCode: String = coin.code
        override val decimalValue: BigDecimal = value
        override val decimals: Int = token.decimals
        override val zeroValue: Boolean
            get() = value.compareTo(BigDecimal.ZERO) == 0
        override val isMaxValue: Boolean
            get() = value.isMaxValue(token.decimals)
        override val abs: TransactionValue
            get() = copy(value = value.abs())
        override val formattedString: String
            get() = "n/a"

    }

    data class RawValue(
        val value: BigInteger,
        val tokenQuery: TokenQuery? = null,
    ) : TransactionValue {
        override val coinUid: String = ""
        override val coin: Coin? = null
        override val badge: String? = null
        override val coinIconUrl = null
        override val alternativeCoinIconUrl = null
        override val coinIconPlaceholder = null
        override val fullName: String = ""
        override val coinCode: String = ""
        override val decimalValue: BigDecimal? = null
        override val decimals: Int? = null
        override val zeroValue: Boolean
            get() = value.compareTo(BigInteger.ZERO) == 0
        override val isMaxValue: Boolean = false
        override val abs: TransactionValue
            get() = copy(value = value.abs())
        override val formattedString: String
            get() = "n/a"

    }

    data class TokenValue(
        val tokenName: String,
        val tokenCode: String,
        val tokenDecimals: Int,
        val value: BigDecimal,
        override val coinIconPlaceholder: DrawableResource? = null,
        override val coinUid: String = "",
        override val badge: String? = null,
    ) : TransactionValue {
        override val coin: Coin? = null
        override val coinIconUrl = null
        override val alternativeCoinIconUrl = null
        override val fullName: String
            get() = tokenName
        override val coinCode: String
            get() = tokenCode
        override val decimalValue: BigDecimal = value
        override val decimals: Int = tokenDecimals
        override val zeroValue: Boolean
            get() = value.compareTo(BigDecimal.ZERO) == 0
        override val isMaxValue: Boolean
            get() = value.isMaxValue(tokenDecimals)
        override val abs: TransactionValue
            get() = copy(value = value.abs())
        override val formattedString: String
            get() = "n/a"

    }

    data class NftValue(
        val mintAddress: String,
        val value: BigDecimal,
        val tokenName: String?,
        val tokenSymbol: String?,
        val imageUrl: String? = null,
    ) : TransactionValue {
        override val coinUid: String = ""
        override val coin: Coin? = null
        override val badge: String? = null
        override val coinIconUrl = imageUrl
        override val alternativeCoinIconUrl = null
        override val coinIconPlaceholder: DrawableResource = Res.drawable.icon_24_nft_placeholder
        override val fullName: String
            get() = "${tokenName ?: ""} #$mintAddress"
        override val coinCode: String
            get() = tokenSymbol ?: "NFT"
        override val decimalValue: BigDecimal = value
        override val decimals: Int? = null
        override val zeroValue: Boolean
            get() = value.compareTo(BigDecimal.ZERO) == 0
        override val isMaxValue = false
        override val abs: TransactionValue
            get() = copy(value = value.abs())
        override val formattedString: String
            get() = "n/a"

    }
}

/** Only [TransactionValue.CoinValue] knows its blockchain, so nothing else can be shown in sats. */
fun CoinAmountFormatter.unit(value: TransactionValue, decimals: Int = value.decimals ?: 8): AmountUnit =
    unit((value as? TransactionValue.CoinValue)?.token?.blockchainType, value.coinCode, decimals)
