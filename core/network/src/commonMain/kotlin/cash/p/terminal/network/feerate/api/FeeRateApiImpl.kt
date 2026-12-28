package cash.p.terminal.network.feerate.api

import cash.p.terminal.network.feerate.data.BlockCypherChain
import cash.p.terminal.network.feerate.data.BlockstreamEstimates
import cash.p.terminal.network.feerate.data.MempoolPreciseFees
import co.touchlab.kermit.Logger
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.HttpTimeoutConfig
import io.ktor.client.plugins.expectSuccess
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import java.math.BigDecimal
import kotlin.math.ceil

private const val MEMPOOL_URL = "https://mempool.space/api/v1/fees/precise"
private const val BLOCKSTREAM_URL = "https://blockstream.info/api/fee-estimates"
private const val LITECOINSPACE_URL = "https://litecoinspace.org/api/v1/fees/precise"
private const val BLOCKCYPHER_DASH_URL = "https://api.blockcypher.com/v1/dash/main"

private const val DASH_TIMEOUT_MS = 10_000L
private const val DASH_FALLBACK_FEE_RATE = 10

private const val LITECOIN_TIMEOUT_MS = 5_000L
private const val LITECOIN_TOR_TIMEOUT_MS = 15_000L
private val LITECOIN_FALLBACK_FEE_RATE = BigDecimal(2)
private val LITECOIN_FEE_RATE_RANGE = BigDecimal.ONE..BigDecimal(100)

/** Below this rate Bitcoin nodes do not relay a transaction. */
private val BITCOIN_MIN_RELAY_FEE_RATE = BigDecimal("0.1")

private const val DIRECT_IO_TIMEOUT_MS = 5_000L
private const val TOR_IO_TIMEOUT_MS = 30_000L
private const val TOR_REQUEST_TIMEOUT_MS = 60_000L

private val bitcoinLogger = Logger.withTag("FeeRate:Bitcoin")
private val litecoinLogger = Logger.withTag("FeeRate:Litecoin")
private val dashLogger = Logger.withTag("FeeRate:Dash")

internal class FeeRateApiImpl(private val httpClient: HttpClient) : FeeRateApi {

    override suspend fun bitcoinFeeRates(torEnabled: Boolean): BitcoinFeeRates = try {
        fetchBitcoinFeeRates(torEnabled)
    } catch (e: Exception) {
        currentCoroutineContext().ensureActive()
        bitcoinLogger.w(e) { "Fee rates request failed" }
        throw e
    }

    override suspend fun litecoinFeeRate(torEnabled: Boolean): BigDecimal = withFallback(
        timeoutMs = if (torEnabled) LITECOIN_TOR_TIMEOUT_MS else LITECOIN_TIMEOUT_MS,
        fallback = LITECOIN_FALLBACK_FEE_RATE,
        logger = litecoinLogger,
    ) {
        fetch<MempoolPreciseFees>(LITECOINSPACE_URL, torEnabled)
            .halfHourFee.toBigDecimal().coerceIn(LITECOIN_FEE_RATE_RANGE)
    }

    override suspend fun dashFeeRate(torEnabled: Boolean): Int = withFallback(
        timeoutMs = DASH_TIMEOUT_MS,
        fallback = DASH_FALLBACK_FEE_RATE,
        logger = dashLogger,
    ) {
        feePerByte(fetch<BlockCypherChain>(BLOCKCYPHER_DASH_URL, torEnabled).highFeePerKb)
    }

    private suspend fun <T> withFallback(
        timeoutMs: Long,
        fallback: T,
        logger: Logger,
        request: suspend () -> T,
    ): T = try {
        withTimeout(timeoutMs) { request() }
    } catch (e: Exception) {
        // Checked outside withTimeout: our own timeout falls back, the caller's cancellation propagates.
        currentCoroutineContext().ensureActive()
        logger.w(e) { "Fee rate request failed, using fallback" }
        fallback
    }

    private suspend fun fetchBitcoinFeeRates(torEnabled: Boolean): BitcoinFeeRates = if (torEnabled) {
        val estimates = fetch<BlockstreamEstimates>(BLOCKSTREAM_URL, torEnabled)
        orderedFeeRates(
            fast = estimates.nextBlock,
            standard = estimates.threeBlocks,
            slow = estimates.sixBlocks,
            minimum = estimates.week,
        )
    } else {
        val fees = fetch<MempoolPreciseFees>(MEMPOOL_URL, torEnabled)
        orderedFeeRates(
            fast = fees.fastestFee,
            standard = fees.halfHourFee,
            slow = fees.hourFee,
            minimum = fees.minimumFee,
        )
    }

    // The sources estimate each target on its own, so a slower one can come out dearer.
    private fun orderedFeeRates(fast: Double, standard: Double, slow: Double, minimum: Double): BitcoinFeeRates {
        val minimumRate = maxOf(minimum.toBigDecimal(), BITCOIN_MIN_RELAY_FEE_RATE)
        val slowRate = maxOf(slow.toBigDecimal(), minimumRate)
        val standardRate = maxOf(standard.toBigDecimal(), slowRate)

        return BitcoinFeeRates(
            fast = maxOf(fast.toBigDecimal(), standardRate),
            standard = standardRate,
            slow = slowRate,
            minimum = minimumRate,
        )
    }

    // Tor works only because the shared client runs on OkHttp, which honours the system ProxySelector.
    private suspend inline fun <reified T> fetch(url: String, torEnabled: Boolean): T =
        httpClient.get(url) {
            expectSuccess = true
            timeout { applyTimeouts(torEnabled) }
        }.body()
}

private fun HttpTimeoutConfig.applyTimeouts(torEnabled: Boolean) {
    if (torEnabled) {
        connectTimeoutMillis = TOR_IO_TIMEOUT_MS
        socketTimeoutMillis = TOR_IO_TIMEOUT_MS
        requestTimeoutMillis = TOR_REQUEST_TIMEOUT_MS
    } else {
        connectTimeoutMillis = DIRECT_IO_TIMEOUT_MS
        socketTimeoutMillis = DIRECT_IO_TIMEOUT_MS
        requestTimeoutMillis = HttpTimeoutConfig.INFINITE_TIMEOUT_MS
    }
}

private fun feePerByte(feePerKb: Long): Int = ceil(feePerKb / 1000.0).toInt().coerceAtLeast(1)
