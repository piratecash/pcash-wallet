package cash.p.terminal.network.blocksdecoded

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.math.BigDecimal

/** [price] is null when the service sent none or an unreadable one. */
data class CoinPricePoint(val timestamp: Long, val price: BigDecimal?)

/** blocksdecoded `price_history`: the USD point the service has nearest to a moment. */
class CoinPriceHistoryApi(private val httpClient: HttpClient) {

    /** Null on any failure; a 5xx or transport failure is retried once. */
    suspend fun usdPrice(baseUrl: String, apiKey: String, coinUid: String, timestamp: Long): CoinPricePoint? {
        val reply = request(baseUrl, apiKey, coinUid, timestamp).takeUnless { it == Reply.Retryable }
            ?: request(baseUrl, apiKey, coinUid, timestamp)
        return (reply as? Reply.Body)?.let { parse(it.text) }
    }

    private suspend fun request(baseUrl: String, apiKey: String, coinUid: String, timestamp: Long): Reply = try {
        val response = httpClient.get("$baseUrl/v1/coins/$coinUid/price_history") {
            header("apikey", apiKey)
            parameter("currency", "usd")
            parameter("timestamp", timestamp)
        }
        when {
            response.status.isSuccess() -> Reply.Body(response.bodyAsText())
            response.status.value >= SERVER_ERROR -> Reply.Retryable
            else -> Reply.Failed
        }
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (_: Exception) {
        Reply.Retryable
    }

    private fun parse(body: String): CoinPricePoint? {
        val fields = try {
            Json.parseToJsonElement(body) as? JsonObject
        } catch (_: Exception) {
            null
        } ?: return null
        val timestamp = (fields["timestamp"] as? JsonPrimitive)?.content?.toLongOrNull() ?: return null
        return CoinPricePoint(timestamp, (fields["price"] as? JsonPrimitive)?.content?.toBigDecimalOrNull())
    }

    private sealed interface Reply {
        data class Body(val text: String) : Reply
        data object Retryable : Reply
        data object Failed : Reply
    }

    private companion object {
        const val SERVER_ERROR = 500
    }
}
