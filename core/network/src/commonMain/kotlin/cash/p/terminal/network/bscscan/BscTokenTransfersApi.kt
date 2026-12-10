package cash.p.terminal.network.bscscan

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.math.BigInteger
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.concurrent.atomics.fetchAndIncrement
import kotlin.concurrent.atomics.update

data class BscTokenTransfer(
    val blockNumber: Long,
    val timestampSeconds: Long,
    val from: String,
    val to: String,
    val value: BigInteger,
)

enum class BscTransfersFailure { RATE_LIMITED, REJECTED, MALFORMED, NO_PROGRESS, TRANSPORT, PAUSED }

sealed interface BscTransfersResult {
    data class Success(val transfers: List<BscTokenTransfer>) : BscTransfersResult
    data class Unavailable(val reason: BscTransfersFailure) : BscTransfersResult
}

/** Etherscan v2 `tokentx` for BSC. Never exposes the URL, the key or server text. */
@OptIn(ExperimentalAtomicApi::class)
class BscTokenTransfersApi(
    private val httpClient: HttpClient,
    private val apiKeys: List<String>,
) {
    private val nextKey = AtomicInt(0)

    // A key refused for the plan stays refused: trying it again only spends another request.
    private val refusedKeys = AtomicReference(emptySet<String>())

    /** [mayRequest] is asked before every request; false ends the read as [BscTransfersFailure.PAUSED]. */
    suspend fun transfers(
        contract: String,
        address: String,
        startBlock: Long,
        endBlock: Long,
        mayRequest: () -> Boolean,
    ): BscTransfersResult = try {
        val collected = collectAll(contract, address, startBlock, endBlock, mayRequest)
        BscTransfersResult.Success(collected.filter { it.blockNumber <= endBlock })
    } catch (failure: TransfersFailure) {
        BscTransfersResult.Unavailable(failure.reason)
    }

    private suspend fun collectAll(
        contract: String,
        address: String,
        startBlock: Long,
        endBlock: Long,
        mayRequest: () -> Boolean,
    ): List<BscTokenTransfer> {
        var windowStart = startBlock
        var collected = emptyList<BscTokenTransfer>()
        while (true) {
            val window = readWindow(contract, address, windowStart, endBlock, mayRequest)
            collected = collected + window
            if (window.size < PAGE_SIZE * MAX_PAGES) return collected
            val lastBlock = window.last().blockNumber
            if (lastBlock == windowStart) throw TransfersFailure(BscTransfersFailure.NO_PROGRESS)
            // The window may cut the last block in half: drop it and read it again in full.
            windowStart = lastBlock
            collected = collected.filter { it.blockNumber != lastBlock }
        }
    }

    private suspend fun readWindow(
        contract: String,
        address: String,
        startBlock: Long,
        endBlock: Long,
        mayRequest: () -> Boolean,
    ): List<BscTokenTransfer> {
        val rows = mutableListOf<BscTokenTransfer>()
        for (page in 1..MAX_PAGES) {
            val pageRows = readPage(contract, address, startBlock, endBlock, page, mayRequest)
            rows += pageRows.map(::toTransfer)
            if (pageRows.size < PAGE_SIZE) break
        }
        return rows
    }

    private suspend fun readPage(
        contract: String,
        address: String,
        startBlock: Long,
        endBlock: Long,
        page: Int,
        mayRequest: () -> Boolean,
    ): JsonArray {
        var rateLimited = 0
        while (true) {
            requireAllowed(mayRequest)
            val key = nextUsableKey()
            val response = fetch(contract, address, startBlock, endBlock, page, key)
            val result = response?.get("result") as? JsonPrimitive
            when {
                response == null || result.isRateLimit() -> {
                    if (++rateLimited == RATE_LIMIT_ATTEMPTS) throw TransfersFailure(BscTransfersFailure.RATE_LIMITED)
                    delay(BACKOFF_MS * rateLimited)
                }
                response.text("status") == "1" && response["result"] is JsonArray ->
                    return response["result"] as JsonArray
                response.text("message").orEmpty().contains(NO_TRANSACTIONS, ignoreCase = true) ->
                    return JsonArray(emptyList())
                // A key without a BSC plan is refused outright; the next key in the pool may have one.
                result.hasMarker(KEY_REFUSED_MARKERS) -> refusedKeys.update { it + key }
                else -> throw TransfersFailure(BscTransfersFailure.REJECTED)
            }
        }
    }

    /** Round-robin over the keys not refused yet; rejected once every key is. */
    private fun nextUsableKey(): String {
        val usable = apiKeys - refusedKeys.load()
        if (usable.isEmpty()) throw TransfersFailure(BscTransfersFailure.REJECTED)
        return usable[nextKey.fetchAndIncrement().mod(usable.size)]
    }

    private fun requireAllowed(mayRequest: () -> Boolean) {
        if (!mayRequest()) throw TransfersFailure(BscTransfersFailure.PAUSED)
    }

    /** Null when the server throttles with HTTP 429. */
    private suspend fun fetch(
        contract: String,
        address: String,
        startBlock: Long,
        endBlock: Long,
        page: Int,
        key: String,
    ): JsonObject? {
        val (status, body) = request(contract, address, startBlock, endBlock, page, key)
            ?: throw TransfersFailure(BscTransfersFailure.TRANSPORT)
        if (status == HttpStatusCode.TooManyRequests) return null
        return parseObject(body) ?: throw TransfersFailure(BscTransfersFailure.MALFORMED)
    }

    private suspend fun request(
        contract: String,
        address: String,
        startBlock: Long,
        endBlock: Long,
        page: Int,
        key: String,
    ): Pair<HttpStatusCode, String>? = try {
        val response = httpClient.get(API_URL) {
            parameter("chainid", BSC_CHAIN_ID)
            parameter("module", "account")
            parameter("action", "tokentx")
            parameter("contractaddress", contract)
            parameter("address", address)
            parameter("startblock", startBlock)
            parameter("endblock", endBlock)
            parameter("sort", "asc")
            parameter("offset", PAGE_SIZE)
            parameter("page", page)
            parameter("apikey", key)
        }
        // HTTP 429 goes back to the rate-limit retry; any other failure is transport.
        response.status.takeIf { it.isSuccess() || it == HttpStatusCode.TooManyRequests }
            ?.let { it to response.bodyAsText() }
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (_: Exception) {
        null
    }

    private fun parseObject(body: String): JsonObject? = try {
        Json.parseToJsonElement(body) as? JsonObject
    } catch (_: Exception) {
        null
    }

    private fun toTransfer(row: JsonElement): BscTokenTransfer {
        val fields = row as? JsonObject ?: throw TransfersFailure(BscTransfersFailure.MALFORMED)
        return BscTokenTransfer(
            blockNumber = fields.unsignedLong("blockNumber"),
            timestampSeconds = fields.unsignedLong("timeStamp"),
            from = fields.address("from"),
            to = fields.address("to"),
            value = BigInteger(fields.unsigned("value")),
        )
    }

    private fun JsonObject.address(name: String): String =
        (this[name] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { ADDRESS.matches(it) }?.lowercase()
            ?: throw TransfersFailure(BscTransfersFailure.MALFORMED)

    private fun JsonObject.unsignedLong(name: String): Long =
        unsigned(name).toLongOrNull() ?: throw TransfersFailure(BscTransfersFailure.MALFORMED)

    private fun JsonObject.text(name: String): String? = (this[name] as? JsonPrimitive)?.content

    private fun JsonObject.unsigned(name: String): String =
        text(name)?.takeIf { it.isNotEmpty() && it.all { char -> char in '0'..'9' } }
            ?: throw TransfersFailure(BscTransfersFailure.MALFORMED)

    private fun JsonPrimitive?.isRateLimit(): Boolean = hasMarker(RATE_LIMIT_MARKERS)

    private fun JsonPrimitive?.hasMarker(markers: List<String>): Boolean {
        val text = this?.content.orEmpty()
        return markers.any { text.contains(it, ignoreCase = true) }
    }

    private class TransfersFailure(val reason: BscTransfersFailure) : Exception(reason.name)

    private companion object {
        const val API_URL = "https://api.etherscan.io/v2/api"
        const val BSC_CHAIN_ID = 56
        const val PAGE_SIZE = 1000
        const val MAX_PAGES = 10
        const val RATE_LIMIT_ATTEMPTS = 3
        const val BACKOFF_MS = 1_000L
        const val NO_TRANSACTIONS = "No transactions found"
        // "Too many invalid api key attempts, please try again later" throttles the IP, not the key.
        val RATE_LIMIT_MARKERS = listOf("rate limit", "per sec", "try again later")
        val KEY_REFUSED_MARKERS = listOf("Free API access", "API Key")
        val ADDRESS = Regex("0x[0-9a-fA-F]{40}")
    }
}
