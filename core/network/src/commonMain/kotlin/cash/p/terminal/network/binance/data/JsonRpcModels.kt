package cash.p.terminal.network.binance.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
internal data class JsonRpcResponse(
    val jsonrpc: String,
    val id: Int?,
    val result: JsonElement? = null,
    val error: JsonRpcError? = null
)

@Serializable
internal data class JsonRpcError(
    val code: Int,
    val message: String
)
