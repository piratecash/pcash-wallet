package cash.p.terminal.wallet.models

import com.google.gson.annotations.SerializedName
import java.math.BigDecimal

data class RankMultiValue(
    val uid: String,
    @SerializedName("value_1d")
    val value1d: BigDecimal?,
    @SerializedName("value_7d")
    val value7d: BigDecimal?,
    @SerializedName("value_30d")
    val value30d: BigDecimal?
)
