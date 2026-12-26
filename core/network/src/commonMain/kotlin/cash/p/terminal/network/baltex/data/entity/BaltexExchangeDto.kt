package cash.p.terminal.network.baltex.data.entity

import cash.p.terminal.network.data.serializers.FlexibleBigDecimalSerializer
import cash.p.terminal.network.data.serializers.FlexibleNullableBigDecimalSerializer
import kotlinx.serialization.Serializable
import java.math.BigDecimal

@Serializable
internal data class BaltexExchangeDto(
    val id: String,
    val status: String,
    val request: BaltexExchangeRequestDto,
    val exchanges: List<BaltexExchangeStepDto> = emptyList(),
)

@Serializable
internal data class BaltexExchangeRequestDto(
    val depositAddress: String,
    @Serializable(with = FlexibleBigDecimalSerializer::class)
    val amountToRequested: BigDecimal,
    val depositMemo: String? = null,
    @Serializable(with = FlexibleNullableBigDecimalSerializer::class)
    val amountFromRequested: BigDecimal? = null,
    val flow: String? = null,
)

@Serializable
internal data class BaltexExchangeStepDto(
    @Serializable(with = FlexibleNullableBigDecimalSerializer::class)
    val amountToReceived: BigDecimal? = null,
    val updated: String? = null,
)
