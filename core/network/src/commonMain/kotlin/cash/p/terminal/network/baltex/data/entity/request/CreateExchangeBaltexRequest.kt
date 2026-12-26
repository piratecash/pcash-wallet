package cash.p.terminal.network.baltex.data.entity.request

import kotlinx.serialization.Serializable

/** [flow] and [rateId] are left out of the body of a floating order. */
@Serializable
data class CreateExchangeBaltexRequest(
    val fromCurrency: String,
    val fromNetwork: String,
    val toCurrency: String,
    val toNetwork: String,
    val fromAmount: String,
    val address: String,
    val refundAddress: String,
    val flow: String? = null,
    val rateId: String? = null,
)
