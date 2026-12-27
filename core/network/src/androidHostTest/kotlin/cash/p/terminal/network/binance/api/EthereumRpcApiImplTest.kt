package cash.p.terminal.network.binance.api

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EthereumRpcApiImplTest {

    private val bodies = mutableListOf<String>()
    private val authorizations = mutableListOf<String?>()
    private var answer = """{"jsonrpc":"2.0","id":1,"result":"0x1"}"""

    private val api = EthereumRpcApiImpl(
        HttpClient(
            MockEngine { request ->
                bodies += String(request.body.toByteArray())
                authorizations += request.headers[HttpHeaders.Authorization]
                respond(answer, headers = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString()))
            }
        ) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true; isLenient = true }) }
        }
    )

    @Test
    fun getTokenBalanceAt_blockTag_isSentAsLastParam() = runTest {
        api.getTokenBalanceAt("https://rpc", "0xc", "0xAb", "0x2a")

        assertTrue(bodies.single().contains(""""0x2a"]"""))
        assertTrue(bodies.single().contains("0x70a08231" + "ab".padStart(64, '0').replace("ab", "Ab")))
    }

    @Test
    fun blockTimestamp_headerObject_returnsTimestampField() = runTest {
        answer = """{"jsonrpc":"2.0","id":1,"result":{"number":"0x10","timestamp":"0x65f0a000"}}"""

        assertEquals("0x65f0a000", api.blockTimestamp("https://rpc", 16))
        assertTrue(bodies.single().contains(""""params":["0x10",false]"""))
    }

    @Test
    fun blockTimestamp_nullBlock_returnsNull() = runTest {
        answer = """{"jsonrpc":"2.0","id":1,"result":null}"""

        assertNull(api.blockTimestamp("https://rpc", 16))
    }

    @Test
    fun blockNumber_errorResponse_returnsNull() = runTest {
        answer = """{"jsonrpc":"2.0","id":1,"error":{"code":-32000,"message":"boom"}}"""

        assertNull(api.blockNumber("https://rpc"))
    }

    @Test
    fun transactionByHash_nullResult_returnsNotFound() = runTest {
        answer = """{"jsonrpc":"2.0","id":1,"result":null}"""

        assertEquals(RpcTransaction(found = false), api.transactionByHash("https://rpc", "0xhash"))
        assertTrue(bodies.single().contains(""""method":"eth_getTransactionByHash""""))
        assertTrue(bodies.single().contains(""""params":["0xhash"]"""))
    }

    @Test
    fun transactionByHash_nodeWithPassword_sendsIt() = runTest {
        api.transactionByHash("https://rpc", "0xhash", auth = "secret")
        api.transactionByHash("https://rpc", "0xhash")

        assertEquals(listOf("Basic " + Base64.encode(":secret".encodeToByteArray()), null), authorizations)
    }

    @Test
    fun transactionByHash_errorResponse_returnsNull() = runTest {
        answer = """{"jsonrpc":"2.0","id":1,"error":{"code":-32000,"message":"boom"}}"""

        assertNull(api.transactionByHash("https://rpc", "0xhash"))
    }

    @Test
    fun transactionByHash_missingResult_returnsNull() = runTest {
        listOf("""{"jsonrpc":"2.0","id":1}""", "{}").forEach {
            answer = it
            assertNull(api.transactionByHash("https://rpc", "0xhash"))
        }
    }

    @Test
    fun transactionByHash_emptyObjectResult_returnsNoHash() = runTest {
        answer = """{"jsonrpc":"2.0","id":1,"result":{}}"""

        assertEquals(RpcTransaction(found = true), api.transactionByHash("https://rpc", "0xhash"))
    }

    @Test
    fun transactionByHash_pendingTransaction_returnsFoundWithoutBlockNumber() = runTest {
        answer = """{"jsonrpc":"2.0","id":1,"result":{"from":"0xAb","nonce":"0x5","blockNumber":null}}"""

        assertEquals(
            RpcTransaction(found = true, from = "0xAb", nonceHex = "0x5", blockNumberHex = null),
            api.transactionByHash("https://rpc", "0xhash"),
        )
    }

    @Test
    fun transactionByHash_minedTransaction_returnsFields() = runTest {
        answer = """{"jsonrpc":"2.0","id":1,"result":
            {"hash":"0xhash","from":"0xAb","nonce":"0x5","blockNumber":"0x10"}}"""

        assertEquals(
            RpcTransaction(true, from = "0xAb", nonceHex = "0x5", blockNumberHex = "0x10", hash = "0xhash"),
            api.transactionByHash("https://rpc", "0xhash"),
        )
    }

    @Test
    fun transactionByHash_malformedNonObjectResult_returnsNull() = runTest {
        answer = """{"jsonrpc":"2.0","id":1,"result":"unexpected"}"""

        assertNull(api.transactionByHash("https://rpc", "0xhash"))
    }
}
