package cash.p.terminal.network.pirate.data.entity

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.math.BigDecimal

@Serializable
internal data class PlaceCoinDto(
    val id: String,
    val name: String,
    val symbol: String,
    val rank: Int? = null,
    val image: String? = null,
    @Serializable(with = PlaceValuesSerializer::class)
    val price: Map<String, BigDecimal>? = null,
    @SerialName("market_cap")
    @Serializable(with = PlaceValuesSerializer::class)
    val marketCap: Map<String, BigDecimal>? = null,
    @SerialName("volume_24h")
    @Serializable(with = PlaceValuesSerializer::class)
    val volume24h: Map<String, BigDecimal>? = null,
    @SerialName("price_percentage_1h")
    @Serializable(with = PlaceValuesSerializer::class)
    val pricePercentage1h: Map<String, BigDecimal>? = null,
    @SerialName("price_percentage_24h")
    @Serializable(with = PlaceValuesSerializer::class)
    val pricePercentage24h: Map<String, BigDecimal>? = null,
    @SerialName("price_percentage_7d")
    @Serializable(with = PlaceValuesSerializer::class)
    val pricePercentage7d: Map<String, BigDecimal>? = null,
    @SerialName("price_percentage_30d")
    @Serializable(with = PlaceValuesSerializer::class)
    val pricePercentage30d: Map<String, BigDecimal>? = null,
    @SerialName("price_percentage_1y")
    @Serializable(with = PlaceValuesSerializer::class)
    val pricePercentage1y: Map<String, BigDecimal>? = null,
    @SerialName("price_percentage_max")
    @Serializable(with = PlaceValuesSerializer::class)
    val pricePercentageMax: Map<String, BigDecimal>? = null,
    @SerialName("is_active")
    val isActive: Boolean = true,
    @SerialName("is_currency")
    val isCurrency: Boolean = false,
    @SerialName("is_real_currency")
    val isRealCurrency: Boolean = false,
)

@Serializable
internal data class PlaceCoinsPageDto(
    val coins: List<PlaceCoinDto>,
    val meta: PlaceCoinsMetaDto,
)

@Serializable
internal data class PlaceCoinsMetaDto(
    @SerialName("total_count")
    val totalCount: Int,
)

@Serializable
internal data class PlaceCurrencyDto(
    val id: String,
    val name: String,
    val symbol: String,
    val designation: String? = null,
    @SerialName("is_real_currency")
    val isRealCurrency: Boolean = false,
    @SerialName("is_popular")
    val isPopular: Boolean = false,
    val image: String? = null,
    val country: String? = null,
)

@Serializable
internal data class PlaceConverterItemDto(
    val id: String,
    @Serializable(with = PlaceValuesSerializer::class)
    val price: Map<String, BigDecimal>? = null,
    @SerialName("updated_at")
    val updatedAt: String? = null,
    @SerialName("server_time")
    val serverTime: String? = null,
)
