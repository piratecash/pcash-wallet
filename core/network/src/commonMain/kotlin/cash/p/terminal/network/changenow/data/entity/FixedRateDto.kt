package cash.p.terminal.network.changenow.data.entity

import cash.p.terminal.network.data.serializers.FlexibleBigDecimalSerializer
import cash.p.terminal.network.data.serializers.FlexibleNullableBigDecimalSerializer
import kotlinx.serialization.Serializable
import java.math.BigDecimal

@Serializable
internal class FixedRateAmountDto(
    @Serializable(with = FlexibleBigDecimalSerializer::class)
    val estimatedAmount: BigDecimal,
    val rateId: String,
    val transactionSpeedForecast: String? = null,
)

@Serializable
internal class FixedRateDepositDto(
    @Serializable(with = FlexibleBigDecimalSerializer::class)
    val estimatedDeposit: BigDecimal,
    val rateId: String,
)

@Serializable
internal class FixedRateRangeDto(
    @Serializable(with = FlexibleNullableBigDecimalSerializer::class)
    val minAmount: BigDecimal? = null,
    @Serializable(with = FlexibleNullableBigDecimalSerializer::class)
    val maxAmount: BigDecimal? = null,
)

/** [directedAmount] is the amount of the request, [amount] is the opposite side of the exchange. */
@Serializable
internal class FixedRateTransactionDto(
    val id: String,
    val payinAddress: String,
    @Serializable(with = FlexibleBigDecimalSerializer::class)
    val amount: BigDecimal,
    @Serializable(with = FlexibleBigDecimalSerializer::class)
    val directedAmount: BigDecimal,
    val payinExtraId: String? = null,
    val payinExtraIdName: String? = null,
    val validUntil: String? = null,
)
