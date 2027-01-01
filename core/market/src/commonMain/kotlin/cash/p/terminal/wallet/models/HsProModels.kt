package cash.p.terminal.wallet.models

import cash.p.terminal.network.data.serializers.FlexibleNullableBigDecimalSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.math.BigDecimal

/** The service leaves out a period it has no value for. */
@Serializable
data class RankMultiValue(
    val uid: String,
    @SerialName("value_1d")
    @Serializable(with = FlexibleNullableBigDecimalSerializer::class)
    val value1d: BigDecimal? = null,
    @SerialName("value_7d")
    @Serializable(with = FlexibleNullableBigDecimalSerializer::class)
    val value7d: BigDecimal? = null,
    @SerialName("value_30d")
    @Serializable(with = FlexibleNullableBigDecimalSerializer::class)
    val value30d: BigDecimal? = null
)
