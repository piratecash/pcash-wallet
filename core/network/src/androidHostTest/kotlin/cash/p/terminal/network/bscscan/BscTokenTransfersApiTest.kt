package cash.p.terminal.network.bscscan

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import java.math.BigInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs

class BscTokenTransfersApiTest {

    private val requests = mutableListOf<HttpRequestData>()
    private var respondWith: (HttpRequestData) -> String = { EMPTY_PAGE }
    private var statusOf: (HttpRequestData) -> HttpStatusCode = { HttpStatusCode.OK }

    private val api = BscTokenTransfersApi(
        HttpClient(
            MockEngine { request ->
                requests += request
                respond(
                    respondWith(request),
                    statusOf(request),
                    headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()),
                )
            }
        ),
        listOf(KEY_A, KEY_B),
    )

    @Test
    fun transfers_realFormatRow_parsesAndLowercases() = runTest {
        respondWith = {
            """{"status":"1","message":"OK","result":[{"blockNumber":"4730207","timeStamp":"1513240363",
                |"hash":"0xabc","nonce":"1","blockHash":"0xdef","from":"0xAAAAaaaa00000000000000000000000000000001",
                |"contractAddress":"0xc","to":"0xBBBBbbbb00000000000000000000000000000002","value":"214601836",
                |"tokenName":"Pirate","tokenSymbol":"PIRATE","tokenDecimal":"8","confirmations":"123"}]}""".trimMargin()
        }

        val result = api.transfers(CONTRACT, ADDRESS, 0, 5_000_000) { true }

        val transfer = assertIs<BscTransfersResult.Success>(result).transfers.single()
        assertEquals(4730207L, transfer.blockNumber)
        assertEquals(1513240363L, transfer.timestampSeconds)
        assertEquals("0xaaaaaaaa00000000000000000000000000000001", transfer.from)
        assertEquals("0xbbbbbbbb00000000000000000000000000000002", transfer.to)
        assertEquals(BigInteger.valueOf(214601836), transfer.value)
    }

    @Test
    fun transfers_requestQuery_carriesAllParameters() = runTest {
        api.transfers(CONTRACT, ADDRESS, 10, 99) { true }

        val query = requests.single().url.parameters
        assertEquals("56", query["chainid"])
        assertEquals("tokentx", query["action"])
        assertEquals(CONTRACT, query["contractaddress"])
        assertEquals(ADDRESS, query["address"])
        assertEquals("10", query["startblock"])
        assertEquals("99", query["endblock"])
        assertEquals("1000", query["offset"])
        assertEquals("asc", query["sort"])
        assertEquals("1", query["page"])
    }

    @Test
    fun transfers_noTransactionsFound_returnsEmptySuccess() = runTest {
        respondWith = { """{"status":"0","message":"No transactions found","result":[]}""" }

        assertEquals(BscTransfersResult.Success(emptyList()), api.transfers(CONTRACT, ADDRESS, 0, 100) { true })
    }

    @Test
    fun transfers_malformedRow_isUnavailable() = runTest {
        val from = "\"from\":\"$FROM\","
        val badValues = listOf("\"-5\"", "\"1_000\"", "\"1.5\"", "null", "\"\"").map {
            row(1, 1).replace("\"value\":\"1\"", "\"value\":$it")
        }
        val badSenders = listOf("null", "12", "\"0xA1\"", "\"0x${"g".repeat(40)}\"").map {
            row(1, 1).replace(from, "\"from\":$it,")
        }
        for (malformed in badValues + badSenders + row(1, 1).replace(from, "")) {
            respondWith = { page(listOf(malformed)) }

            assertEquals(unavailable(BscTransfersFailure.MALFORMED), api.transfers(CONTRACT, ADDRESS, 0, 100) { true })
        }
    }

    @Test
    fun transfers_pausedAfterFirstPage_sendsNoFurtherRequest() = runTest {
        serve((0 until 1_500).map { Row(100L + it, it.toLong()) })

        val result = api.transfers(CONTRACT, ADDRESS, 0, 30_000) { requests.isEmpty() }

        assertEquals(unavailable(BscTransfersFailure.PAUSED), result)
        assertEquals(1, requests.size)
    }

    @Test
    fun transfers_nonJsonBody_isUnavailable() = runTest {
        respondWith = { "<html>Bad gateway</html>" }

        assertEquals(unavailable(BscTransfersFailure.MALFORMED), api.transfers(CONTRACT, ADDRESS, 0, 100) { true })
    }

    @Test
    fun transfers_resultIsNotAList_isUnavailable() = runTest {
        respondWith = { """{"status":"1","message":"OK","result":"oops"}""" }

        assertEquals(unavailable(BscTransfersFailure.REJECTED), api.transfers(CONTRACT, ADDRESS, 0, 100) { true })
    }

    @Test
    fun transfers_status0WithServerText_isUnavailableWithoutText() = runTest {
        respondWith = { """{"status":"0","message":"NOTOK","result":"Error! Invalid address format $ADDRESS"}""" }

        val result = api.transfers(CONTRACT, ADDRESS, 0, 100) { true }

        assertEquals(unavailable(BscTransfersFailure.REJECTED), result)
        assertFalse(result.toString().contains(ADDRESS))
        assertEquals(1, requests.size)

        requests.clear()
        respondWith = { request ->
            """{"status":"0","message":"NOTOK","result":"Invalid API Key ${request.url.parameters["apikey"]}"}"""
        }
        val everyKeyRefused = api.transfers(CONTRACT, ADDRESS, 0, 100) { true }

        assertEquals(unavailable(BscTransfersFailure.REJECTED), everyKeyRefused)
        assertFalse(everyKeyRefused.toString().contains(KEY_A) || everyKeyRefused.toString().contains(KEY_B))
        assertEquals(2, requests.size)
    }

    @Test
    fun transfers_rateLimitedThreeTimes_retriesWithBackoffThenUnavailable() = runTest {
        respondWith = { """{"status":"0","message":"NOTOK","result":"Max calls per sec rate limit reached (3/sec)"}""" }

        val result = api.transfers(CONTRACT, ADDRESS, 0, 100) { true }

        assertEquals(unavailable(BscTransfersFailure.RATE_LIMITED), result)
        assertEquals(3, requests.size)
        assertEquals(3_000L, currentTime)
    }

    @Test
    fun transfers_throttledOnceByEnvelopeHttp429OrIp_succeedsOnRetryAndKeepsTheKey() = runTest {
        val ipThrottle = "Too many invalid api key attempts, please try again later"
        val throttles = listOf(
            HttpStatusCode.OK to """{"status":"0","message":"NOTOK","result":"Max rate limit reached"}""",
            HttpStatusCode.TooManyRequests to "",
            HttpStatusCode.OK to """{"status":"0","message":"NOTOK","result":"$ipThrottle"}""",
        )
        for ((status, body) in throttles) {
            requests.clear()
            val start = currentTime
            statusOf = { if (requests.size == 1) status else HttpStatusCode.OK }
            respondWith = { if (requests.size == 1) body else page(listOf(row(5, 1))) }

            val result = api.transfers(CONTRACT, ADDRESS, 0, 100) { true }

            assertEquals(1, assertIs<BscTransfersResult.Success>(result).transfers.size, "$status")
            assertEquals(1_000L, currentTime - start, body)
        }

        requests.clear()
        statusOf = { HttpStatusCode.OK }
        respondWith = { page(listOf(row(5, 1))) }
        repeat(2) { api.transfers(CONTRACT, ADDRESS, 0, 100) { true } }
        assertEquals(setOf(KEY_A, KEY_B), requests.map { it.url.parameters["apikey"] }.toSet())
    }

    @Test
    fun transfers_severalRequests_roundRobinsKeysAndDropsAKeyWithoutBscPlanForGood() = runTest {
        respondWith = { """{"status":"0","message":"NOTOK","result":"rate limit"}""" }

        api.transfers(CONTRACT, ADDRESS, 0, 100) { true }

        assertEquals(listOf(KEY_A, KEY_B, KEY_A), requests.map { it.url.parameters["apikey"] })

        requests.clear()
        val start = currentTime
        respondWith = { request ->
            if (request.url.parameters["apikey"] == KEY_B) {
                """{"status":"0","message":"NOTOK","result":"Free API access is not supported for this chain."}"""
            } else {
                page(listOf(row(5, 1)))
            }
        }

        val result = api.transfers(CONTRACT, ADDRESS, 0, 100) { true }

        assertEquals(1, assertIs<BscTransfersResult.Success>(result).transfers.size)
        assertEquals(listOf(KEY_B, KEY_A), requests.map { it.url.parameters["apikey"] })
        assertEquals(start, currentTime)

        // Refused once, the key is left out of the rotation for good.
        requests.clear()
        repeat(2) { api.transfers(CONTRACT, ADDRESS, 0, 100) { true } }
        assertEquals(listOf(KEY_A, KEY_A), requests.map { it.url.parameters["apikey"] })
    }

    @Test
    fun transfers_rowsAboveEndBlock_areDropped() = runTest {
        respondWith = { page(listOf(row(10, 1), row(20, 2), row(21, 3))) }

        val result = api.transfers(CONTRACT, ADDRESS, 0, 20) { true }

        assertEquals(listOf(10L, 20L), assertIs<BscTransfersResult.Success>(result).transfers.map { it.blockNumber })
    }

    @Test
    fun transfers_fullWindowSplitsABlock_continuesWithoutGapsOrDuplicates() = runTest {
        // 9 995 rows in blocks 100..9_994, then 20 rows of block 20_000: the window cuts block 20_000 in half.
        val rows = (0 until 9_995).map { Row(100L + it, it.toLong()) } +
            (9_995 until 10_015).map { Row(20_000L, it.toLong()) }
        serve(rows)

        val result = api.transfers(CONTRACT, ADDRESS, 0, 30_000) { true }

        val transfers = assertIs<BscTransfersResult.Success>(result).transfers
        assertEquals(rows.map { it.id }, transfers.map { it.value.toLong() })
    }

    @Test
    fun transfers_fullWindowInsideStartBlock_isUnavailableNoProgress() = runTest {
        serve((0 until 10_000).map { Row(100L, it.toLong()) })

        val result = api.transfers(CONTRACT, ADDRESS, 100, 30_000) { true }

        assertEquals(unavailable(BscTransfersFailure.NO_PROGRESS), result)
    }

    private class Row(val block: Long, val id: Long)

    private fun serve(rows: List<Row>) {
        respondWith = { request ->
            val query = request.url.parameters
            val start = requireNotNull(query["startblock"]).toLong()
            val offset = requireNotNull(query["offset"]).toInt()
            val pageIndex = requireNotNull(query["page"]).toInt() - 1
            val slice = rows.filter { it.block >= start }.drop(pageIndex * offset).take(offset)
            if (slice.isEmpty()) EMPTY_PAGE else page(slice.map { row(it.block, it.id) })
        }
    }

    private fun unavailable(reason: BscTransfersFailure) = BscTransfersResult.Unavailable(reason)

    private fun page(rows: List<String>) = """{"status":"1","message":"OK","result":[${rows.joinToString(",")}]}"""

    private fun row(block: Long, value: Long) =
        """{"blockNumber":"$block","timeStamp":"1600000000","from":"$FROM","to":"$TO","value":"$value"}"""

    private companion object {
        const val EMPTY_PAGE = """{"status":"0","message":"No transactions found","result":[]}"""
        const val KEY_A = "key-a-secret"
        const val KEY_B = "key-b-secret"
        const val CONTRACT = "0xcontract"
        const val ADDRESS = "0xaddress"
        const val FROM = "0x00000000000000000000000000000000000000A1"
        const val TO = "0x00000000000000000000000000000000000000b2"
    }
}
