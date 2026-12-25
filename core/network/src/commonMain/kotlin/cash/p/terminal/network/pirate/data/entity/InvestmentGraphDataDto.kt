package cash.p.terminal.network.pirate.data.entity

import cash.p.terminal.network.data.serializers.BigDecimalSerializer
import cash.p.terminal.network.data.serializers.ISO8601InstantSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.math.BigDecimal
import java.time.Instant

@Serializable
internal data class InvestmentGraphDataDto(
    @SerialName("points")
    val points: List<PricePointDto>
)

@Serializable
internal data class PricePointDto(
    @Serializable(with = BigDecimalSerializer::class)
    val value: BigDecimal,
    @Serializable(with = BigDecimalSerializer::class)
    val balance: BigDecimal,
    @Serializable(with = ISO8601InstantSerializer::class)
    val from: Instant,
    @Serializable(with = ISO8601InstantSerializer::class)
    val to: Instant,
    val price: Map<String, String>,
    @SerialName("balance_price")
    val balancePrice: Map<String, String>
)
