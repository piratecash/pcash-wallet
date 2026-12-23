package cash.p.terminal.network.pirate.data.entity

import cash.p.terminal.network.data.serializers.BigDecimalSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.math.BigDecimal

@Serializable
internal class MarketTickerDto(
    @SerialName("from_symbol")
    val fromSymbol: String? = null,
    @SerialName("target_symbol")
    val targetSymbol: String? = null,
    @SerialName("target_id")
    val targetId: String? = null,
    val market: String? = null,
    @SerialName("market_url")
    val marketUrl: String? = null,
    @SerialName("trade_url")
    val tradeUrl: String? = null,
    @Serializable(with = BigDecimalSerializer::class)
    val price: BigDecimal? = null,
    @SerialName("price_usd")
    @Serializable(with = BigDecimalSerializer::class)
    val priceUsd: BigDecimal? = null,
    @Serializable(with = BigDecimalSerializer::class)
    val volume: BigDecimal? = null,
    @SerialName("volume_usd")
    @Serializable(with = BigDecimalSerializer::class)
    val volumeUsd: BigDecimal? = null,
    @SerialName("volume_percent")
    @Serializable(with = BigDecimalSerializer::class)
    val volumePercent: BigDecimal? = null,
    @SerialName("trust_score")
    val trustScore: String? = null
)
