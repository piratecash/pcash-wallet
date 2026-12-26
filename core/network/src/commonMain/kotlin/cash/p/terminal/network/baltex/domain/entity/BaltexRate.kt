package cash.p.terminal.network.baltex.domain.entity

import java.math.BigDecimal

/** [toAmount] is null when the amount is out of range; [min] then tells whether it is too small. */
data class BaltexRate(
    val min: BigDecimal?,
    val toAmount: BigDecimal?,
    val max: BigDecimal? = null,
    val rateId: String? = null,
)
