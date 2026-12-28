package cash.p.terminal.network.feerate

import cash.p.terminal.network.feerate.api.BitcoinFeeRates
import io.ktor.client.plugins.ClientRequestException
import io.ktor.client.plugins.HttpTimeoutCapability
import io.ktor.client.plugins.HttpTimeoutConfig
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal
import kotlin.test.assertFailsWith

class FeeRateApiImplTest : FeeRateApiTest() {

    @Test
    fun bitcoinFeeRates_torDisabled_readsMempoolPrecise() = runTest {
        val api = api { respondJson(MEMPOOL_BODY) }

        assertEquals(
            feeRates(fast = "1.5", standard = "0.837", slow = "0.375", minimum = "0.1"),
            api.bitcoinFeeRates(torEnabled = false)
        )
        assertEquals(listOf(MEMPOOL_URL), requestedUrls())
    }

    @Test
    fun bitcoinFeeRates_torEnabled_readsBlockstreamEstimates() = runTest {
        val api = api { respondJson(BLOCKSTREAM_BODY) }

        assertEquals(
            feeRates(fast = "5.2", standard = "3.099", slow = "1.2", minimum = "0.111"),
            api.bitcoinFeeRates(torEnabled = true)
        )
        assertEquals(listOf(BLOCKSTREAM_URL), requestedUrls())
    }

    @Test
    fun bitcoinFeeRates_httpError_throws() = runTest {
        val api = api { respondJson(MEMPOOL_BODY, HttpStatusCode.TooManyRequests) }

        assertFailsWith<ClientRequestException> { api.bitcoinFeeRates(torEnabled = false) }
    }

    @Test
    fun bitcoinFeeRates_torEnabled_ignoresUnusedTargets() = runTest {
        val api = api { respondJson("""{"1":8.5,"2":null,"3":7.01,"5":"n/a","6":3.2,"1008":2.5}""") }

        assertEquals(
            feeRates(fast = "8.5", standard = "7.01", slow = "3.2", minimum = "2.5"),
            api.bitcoinFeeRates(torEnabled = true)
        )
    }

    @Test
    fun bitcoinFeeRates_slowerTargetIsDearer_raisesFasterOnes() = runTest {
        val api = api {
            respondJson("""{"fastestFee":2.0,"halfHourFee":3.0,"hourFee":1.0,"economyFee":1.0,"minimumFee":1.2}""")
        }

        assertEquals(
            feeRates(fast = "3.0", standard = "3.0", slow = "1.2", minimum = "1.2"),
            api.bitcoinFeeRates(torEnabled = false)
        )
    }

    @Test
    fun bitcoinFeeRates_zeroRates_stayRelayable() = runTest {
        val api = api {
            respondJson("""{"fastestFee":0,"halfHourFee":0,"hourFee":0,"economyFee":0,"minimumFee":0}""")
        }

        assertEquals(
            feeRates(fast = "0.1", standard = "0.1", slow = "0.1", minimum = "0.1"),
            api.bitcoinFeeRates(torEnabled = false)
        )
    }

    @Test
    fun dashFeeRate_blockCypherSuccess_convertsPerKbToPerByteCeil() = runTest {
        val api = api { respondJson(BLOCKCYPHER_BODY) }

        assertEquals(24, api.dashFeeRate(torEnabled = false))
        assertEquals(listOf(BLOCKCYPHER_URL), requestedUrls())
    }

    // The 10_000 per-kb default and the static fallback both yield 10, so this only pins that `{}` is accepted.
    @Test
    fun dashFeeRate_fieldMissing_usesDefaultPerKb() = runTest {
        val api = api { respondJson("{}") }

        assertEquals(10, api.dashFeeRate(torEnabled = false))
    }

    @Test
    fun dashFeeRate_httpError_returnsFallback() = runTest {
        val api = api { respondJson(BLOCKCYPHER_BODY, HttpStatusCode.TooManyRequests) }

        assertEquals(DASH_FALLBACK, api.dashFeeRate(torEnabled = false))
    }

    @Test
    fun dashFeeRate_noResponseWithin10s_returnsFallback() = runTest {
        val api = api { awaitCancellation() }

        assertEquals(DASH_FALLBACK, api.dashFeeRate(torEnabled = false))
        assertEquals(10_000L, testScheduler.currentTime)
    }

    @Test
    fun dashFeeRate_callerCancelled_doesNotReturnFallback() = runTest {
        val requestStarted = CompletableDeferred<Unit>()
        val api = api {
            requestStarted.complete(Unit)
            awaitCancellation()
        }
        var result: Int? = null

        val caller = launch { result = api.dashFeeRate(torEnabled = false) }
        requestStarted.await()
        caller.cancelAndJoin()

        assertNull(result)
    }

    @Test
    fun requests_torEnabled_useTorTimeouts() = runTest {
        val api = api { request -> respondJson(bodyFor(request)) }

        api.bitcoinFeeRates(torEnabled = true)
        api.dashFeeRate(torEnabled = true)

        assertEquals(listOf(BLOCKSTREAM_URL, BLOCKCYPHER_URL), requestedUrls())
        assertTimeouts(connect = 30_000, socket = 30_000, request = 60_000)
    }

    @Test
    fun requests_torDisabled_useDirectTimeouts() = runTest {
        val api = api { request -> respondJson(bodyFor(request)) }

        api.bitcoinFeeRates(torEnabled = false)
        api.dashFeeRate(torEnabled = false)

        assertEquals(listOf(MEMPOOL_URL, BLOCKCYPHER_URL), requestedUrls())
        assertTimeouts(connect = 5_000, socket = 5_000, request = HttpTimeoutConfig.INFINITE_TIMEOUT_MS)
    }

    private fun feeRates(fast: String, standard: String, slow: String, minimum: String) =
        BitcoinFeeRates(BigDecimal(fast), BigDecimal(standard), BigDecimal(slow), BigDecimal(minimum))

    private fun assertTimeouts(connect: Long, socket: Long, request: Long) {
        requests.forEach {
            val timeouts = it.getCapabilityOrNull(HttpTimeoutCapability)
            assertEquals(connect, timeouts?.connectTimeoutMillis)
            assertEquals(socket, timeouts?.socketTimeoutMillis)
            assertEquals(request, timeouts?.requestTimeoutMillis)
        }
    }

    private fun bodyFor(request: HttpRequestData) = when (request.url.toString()) {
        MEMPOOL_URL -> MEMPOOL_BODY
        BLOCKSTREAM_URL -> BLOCKSTREAM_BODY
        else -> BLOCKCYPHER_BODY
    }

    private companion object {
        const val MEMPOOL_URL = "https://mempool.space/api/v1/fees/precise"
        const val BLOCKSTREAM_URL = "https://blockstream.info/api/fee-estimates"
        const val BLOCKCYPHER_URL = "https://api.blockcypher.com/v1/dash/main"
        const val DASH_FALLBACK = 10

        const val MEMPOOL_BODY =
            """{"fastestFee":1.5,"halfHourFee":0.837,"hourFee":0.375,"economyFee":0.2,"minimumFee":0.1}"""
        const val BLOCKSTREAM_BODY =
            """{"1":5.2,"2":4.4,"3":3.099,"4":2.9,"5":1.8,"6":1.2,"7":0.9,"8":0.25,"144":0.15,"1008":0.111}"""
        const val BLOCKCYPHER_BODY =
            """{"name":"DASH.main","height":2300000,"high_fee_per_kb":23969,"medium_fee_per_kb":12000}"""
    }
}
