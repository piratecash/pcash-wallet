package cash.p.terminal.network.changenow.data.entity.request

import kotlinx.serialization.Serializable

@Serializable
data class NewTransactionRequest(
    val from: String,
    val to: String,
    val address: String,
    val amount: String,
    val refundAddress: String,
    val payoutExtraId: String = "",
    val refundExtraId: String = ""
)

/** Exactly one of [amount] and [result] is set; the other one is left out of the body. */
@Serializable
internal class NewFixedRateTransactionRequest(
    val from: String,
    val to: String,
    val address: String,
    val refundAddress: String,
    val rateId: String,
    val amount: String? = null,
    val result: String? = null,
)
