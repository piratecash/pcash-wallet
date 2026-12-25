package cash.p.terminal.wallet.models

import com.google.gson.annotations.SerializedName
import java.math.BigDecimal

data class MarketInfoRaw(
    val uid: String,
    val price: BigDecimal?,
    @SerializedName("price_change_1d")
    val priceChange1d: BigDecimal?,
    @SerializedName("price_change_24h")
    val priceChange24h: BigDecimal?,
    @SerializedName("price_change_7d")
    val priceChange7d: BigDecimal?,
    @SerializedName("price_change_30d")
    val priceChange30d: BigDecimal?,
    @SerializedName("market_cap")
    val marketCap: BigDecimal?,
    @SerializedName("total_volume")
    val totalVolume: BigDecimal?,
)
