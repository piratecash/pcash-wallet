package cash.p.terminal.network.pirate.data.entity

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.math.BigDecimal

@Serializable
internal data class PriceChangeDto(
    @SerialName("percentage_1h")
    @Serializable(with = PlaceValuesSerializer::class)
    val percentage1h: Map<String, BigDecimal>? = null,
    @SerialName("percentage_24h")
    @Serializable(with = PlaceValuesSerializer::class)
    val percentage24h: Map<String, BigDecimal>? = null,
    @SerialName("percentage_7d")
    @Serializable(with = PlaceValuesSerializer::class)
    val percentage7d: Map<String, BigDecimal>? = null,
    @SerialName("percentage_30d")
    @Serializable(with = PlaceValuesSerializer::class)
    val percentage30d: Map<String, BigDecimal>? = null,
    @SerialName("percentage_1y")
    @Serializable(with = PlaceValuesSerializer::class)
    val percentage1y: Map<String, BigDecimal>? = null,
    @SerialName("percentage_max")
    @Serializable(with = PlaceValuesSerializer::class)
    val percentageMax: Map<String, BigDecimal>? = null
)
