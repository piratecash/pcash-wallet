package cash.p.terminal.network.feerate

import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigDecimal

class LitecoinFeeRateTest : FeeRateApiTest() {

    @Test
    fun litecoinFeeRate_success_readsHalfHourFee() = runTest {
        val api = api { respondJson(body("1.25")) }

        assertEquals(BigDecimal("1.25"), api.litecoinFeeRate(torEnabled = false))
        assertEquals(listOf(LITECOINSPACE_URL), requestedUrls())
    }

    @Test
    fun litecoinFeeRate_outOfRange_isKeptWithinLimits() = runTest {
        assertEquals(BigDecimal(100), litecoinFeeRate(halfHourFee = "5000.0"))
        assertEquals(BigDecimal.ONE, litecoinFeeRate(halfHourFee = "0.2"))
    }

    @Test
    fun litecoinFeeRate_httpErrorOrBrokenBody_returnsFallback() = runTest {
        val failing = api { respondJson(body("1.25"), HttpStatusCode.TooManyRequests) }

        assertEquals(FALLBACK, failing.litecoinFeeRate(torEnabled = false))
        assertEquals(FALLBACK, litecoinFeeRate(halfHourFee = "\"n/a\""))
    }

    @Test
    fun litecoinFeeRate_noResponse_returnsFallbackAfterTimeout() = runTest {
        val api = api { awaitCancellation() }

        assertEquals(FALLBACK, api.litecoinFeeRate(torEnabled = false))
        assertEquals(5_000L, testScheduler.currentTime)

        assertEquals(FALLBACK, api.litecoinFeeRate(torEnabled = true))
        assertEquals(20_000L, testScheduler.currentTime)
    }

    private suspend fun TestScope.litecoinFeeRate(halfHourFee: String): BigDecimal {
        val api = api {
            respondJson(body(halfHourFee))
        }
        return api.litecoinFeeRate(torEnabled = false)
    }

    private fun body(halfHourFee: String) =
        """{"fastestFee":1.5,"halfHourFee":$halfHourFee,"hourFee":1.0,"economyFee":1.0,"minimumFee":1.0}"""

    private companion object {
        const val LITECOINSPACE_URL = "https://litecoinspace.org/api/v1/fees/precise"
        val FALLBACK = BigDecimal(2)
    }
}
