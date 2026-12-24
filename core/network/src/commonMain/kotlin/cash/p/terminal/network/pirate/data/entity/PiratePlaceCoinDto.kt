package cash.p.terminal.network.pirate.data.entity

import cash.p.terminal.network.data.serializers.BigDecimalSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.math.BigDecimal

@Serializable
internal data class PiratePlaceCoinDto(
    val id: String,
    val name: String,
    val symbol: String,
    @SerialName("is_active")
    val isActive: Boolean,
    @SerialName("is_currency")
    val isCurrency: Boolean,
    @SerialName("is_real_currency")
    val isRealCurrency: Boolean,
    @SerialName("updated_at")
    val updatedAt: String,
    val rank: Int? = null,
    @Serializable(with = BigDecimalSerializer::class)
    @SerialName("circulating_supply")
    val circulatingSupply: BigDecimal? = null,
    @Serializable(with = BigDecimalSerializer::class)
    @SerialName("total_supply")
    val totalSupply: BigDecimal? = null,
    @SerialName("max_supply")
    val maxSupply: Double? = null,
    val changes: ChangesDto? = null,
    @SerialName("market_cap")
    @Serializable(with = PlaceValuesSerializer::class)
    val marketCap: Map<String, BigDecimal>? = null,
    val image: String? = null,
    @Serializable(with = PlaceValuesSerializer::class)
    val price: Map<String, BigDecimal>? = null,
    val categories: List<CategoryDto>? = null,
    val description: Map<String, String>? = null,
    val links: LinksDto? = null,
    @Serializable(with = PlaceValuesSerializer::class)
    val ath: Map<String, BigDecimal>? = null,
    @SerialName("ath_percentage")
    @Serializable(with = PlaceValuesSerializer::class)
    val athPercentage: Map<String, BigDecimal>? = null,
    @SerialName("ath_date")
    val athDate: Map<String, String>? = null,
    @Serializable(with = PlaceValuesSerializer::class)
    val atl: Map<String, BigDecimal>? = null,
    @SerialName("atl_percentage")
    @Serializable(with = PlaceValuesSerializer::class)
    val atlPercentage: Map<String, BigDecimal>? = null,
    @SerialName("atl_date")
    val atlDate: Map<String, String>? = null,
    @SerialName("high_24h")
    @Serializable(with = PlaceValuesSerializer::class)
    val high24h: Map<String, BigDecimal>? = null,
    @SerialName("low_24h")
    @Serializable(with = PlaceValuesSerializer::class)
    val low24h: Map<String, BigDecimal>? = null,
    @SerialName("fully_diluted_valuation")
    @Serializable(with = PlaceValuesSerializer::class)
    val fullyDilutedValuation: Map<String, BigDecimal>? = null,
    val platforms: Map<String, PlatformDto>? = null,
    val neighbors: NeighborsDto? = null,
)

@Serializable
internal data class CategoryDto(val name: String)

@Serializable
internal data class PlatformDto(
    val decimals: Int? = null,
    val contract: String? = null,
    @SerialName("image_url")
    val imageUrl: String? = null,
    val name: String? = null,
    val symbol: String? = null,
)

@Serializable
internal data class NeighborsDto(
    @SerialName("prev_id")
    val prevId: String? = null,
    @SerialName("next_id")
    val nextId: String? = null,
)
