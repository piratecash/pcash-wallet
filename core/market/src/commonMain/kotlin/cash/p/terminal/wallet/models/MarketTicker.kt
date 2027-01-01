package cash.p.terminal.wallet.models

import cash.p.terminal.network.data.serializers.FlexibleBigDecimalSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.math.BigDecimal

@Serializable
data class MarketTicker(
    val base: String,
    val target: String,
    @SerialName("market_name")
    val marketName: String,
    @SerialName("market_logo")
    val marketImageUrl: String?,
    @Serializable(with = FlexibleBigDecimalSerializer::class)
    val volume: BigDecimal,
    @SerialName("volume_in_currency")
    @Serializable(with = FlexibleBigDecimalSerializer::class)
    val fiatVolume: BigDecimal,
    @SerialName("trade_url")
    val tradeUrl: String?,
    @SerialName("whitelisted")
    val verified: Boolean
)
