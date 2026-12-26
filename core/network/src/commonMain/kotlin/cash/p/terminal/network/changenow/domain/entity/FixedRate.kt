package cash.p.terminal.network.changenow.domain.entity

import java.math.BigDecimal

/** [amount] is the output, or the deposit when the quote was asked for a requested output. */
data class FixedRateQuote(
    val amount: BigDecimal,
    val rateId: String,
    val transactionSpeedForecast: String? = null,
)

data class FixedRateRange(
    val minAmount: BigDecimal?,
    val maxAmount: BigDecimal?,
)

/** [amount] is the deposit, or the requested output when [reverse]. */
data class FixedRateOrderRequest(
    val from: String,
    val to: String,
    val amount: BigDecimal,
    val reverse: Boolean,
    val address: String,
    val refundAddress: String,
)

data class FixedRateOrder(
    val id: String,
    val payinAddress: String,
    val memo: String?,
    val amountIn: BigDecimal,
    val amountOut: BigDecimal,
    val validUntilMillis: Long?,
)
