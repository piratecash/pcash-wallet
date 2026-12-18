package cash.p.terminal.network.binance.api

import cash.p.terminal.network.binance.data.JsonRpcResponse
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.put

internal class EthereumRpcApiImpl(
    private val httpClient: HttpClient
): EthereumRpcApi {
    companion object Companion {
        // ERC-20 function selectors
        private const val BALANCE_OF_SELECTOR = "0x70a08231" // balanceOf(address)
        private const val LATEST = "latest"
    }

    override suspend fun getTokenBalance(
        rpcUrl: String,
        contractAddress: String,
        walletAddress: String
    ): String? = getTokenBalanceAt(rpcUrl, contractAddress, walletAddress, LATEST)

    override suspend fun getTokenBalanceAt(
        rpcUrl: String,
        contractAddress: String,
        walletAddress: String,
        blockTag: String
    ): String? {
        val paddedAddress = walletAddress.removePrefix("0x").padStart(64, '0')
        val call = buildJsonObject {
            put("to", contractAddress)
            put("data", BALANCE_OF_SELECTOR + paddedAddress)
        }
        return rpc(rpcUrl, "eth_call", buildJsonArray { add(call); add(blockTag) }).asText()
    }

    override suspend fun getCode(
        rpcUrl: String,
        address: String
    ): String? = rpc(rpcUrl, "eth_getCode", buildJsonArray { add(address); add(LATEST) }).asText()

    override suspend fun blockNumber(rpcUrl: String): String? =
        rpc(rpcUrl, "eth_blockNumber", JsonArray(emptyList())).asText()

    override suspend fun blockTimestamp(rpcUrl: String, block: Long): String? {
        val params = buildJsonArray { add("0x" + block.toString(16)); add(false) }
        val header = rpc(rpcUrl, "eth_getBlockByNumber", params) as? JsonObject
        return header?.get("timestamp").asText()
    }

    override suspend fun transactionCount(rpcUrl: String, address: String, blockTag: String): String? =
        rpc(rpcUrl, "eth_getTransactionCount", buildJsonArray { add(address); add(blockTag) }).asText()

    override suspend fun transactionByHash(rpcUrl: String, txHash: String): RpcTransaction? {
        val response = rpcResponse(rpcUrl, "eth_getTransactionByHash", buildJsonArray { add(txHash) })
        if (response.error != null) return null
        val result = response.result
        if (result == null || result is JsonNull) return RpcTransaction(found = false)
        val tx = result as? JsonObject ?: return null
        return RpcTransaction(
            found = true,
            from = tx["from"].asText(),
            nonceHex = tx["nonce"].asText(),
            blockNumberHex = tx["blockNumber"].asText(),
        )
    }

    private suspend fun rpc(rpcUrl: String, method: String, params: JsonArray): JsonElement? =
        rpcResponse(rpcUrl, method, params).let { response ->
            response.result.takeIf { response.error == null }
        }

    private suspend fun rpcResponse(rpcUrl: String, method: String, params: JsonArray): JsonRpcResponse {
        val request = buildJsonObject {
            put("jsonrpc", "2.0")
            put("method", method)
            put("params", params)
            put("id", 1)
        }
        return httpClient.post(rpcUrl) {
            contentType(ContentType.Application.Json)
            setBody(request.toString())
        }.body()
    }

    private fun JsonElement?.asText(): String? =
        (this as? JsonPrimitive)?.takeIf { it.isString }?.content
}
