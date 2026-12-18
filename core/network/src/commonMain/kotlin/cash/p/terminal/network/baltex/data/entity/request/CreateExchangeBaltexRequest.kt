package cash.p.terminal.network.baltex.data.entity.request

import kotlinx.serialization.Serializable

@Serializable
data class CreateExchangeBaltexRequest(
    val fromCurrency: String,
    val fromNetwork: String,
    val toCurrency: String,
    val toNetwork: String,
    val fromAmount: String,
    val address: String,
    val refundAddress: String,
)
