package cash.p.terminal.network.baltex.domain.entity

import java.math.BigDecimal

data class BaltexExchange(
    val id: String,
    val depositAddress: String,
    val depositMemo: String?,
    val amountTo: BigDecimal,
    val amountFrom: BigDecimal? = null,
    val flow: String? = null,
)
