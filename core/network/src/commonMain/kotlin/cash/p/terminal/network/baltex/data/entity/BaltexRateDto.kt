package cash.p.terminal.network.baltex.data.entity

import cash.p.terminal.network.data.serializers.FlexibleNullableBigDecimalSerializer
import kotlinx.serialization.Serializable
import java.math.BigDecimal

@Serializable
internal data class BaltexRateDto(
    @Serializable(with = FlexibleNullableBigDecimalSerializer::class)
    val min: BigDecimal? = null,
    @Serializable(with = FlexibleNullableBigDecimalSerializer::class)
    val toAmount: BigDecimal? = null,
    @Serializable(with = FlexibleNullableBigDecimalSerializer::class)
    val max: BigDecimal? = null,
    val rateId: String? = null,
)
