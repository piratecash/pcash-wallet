package cash.p.terminal.network.pirate.data.entity

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.math.BigDecimal

@Serializable
internal data class MarketCapDto(
    @SerialName("value_24h")
    @Serializable(with = PlaceValuesSerializer::class)
    val value24h: Map<String, BigDecimal>? = null,
)
