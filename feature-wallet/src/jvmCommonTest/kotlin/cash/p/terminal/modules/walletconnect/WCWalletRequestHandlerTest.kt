package cash.p.terminal.modules.walletconnect

import cash.p.terminal.core.managers.EvmBlockchainManager
import cash.p.terminal.modules.walletconnect.request.WCRequestDecoder
import com.reown.walletkit.client.Wallet
import com.reown.walletkit.client.Wallet.Model.JsonRpcResponse
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.runs
import io.mockk.unmockkObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class WCWalletRequestHandlerTest {

    private val evmBlockchainManager = mockk<EvmBlockchainManager>(relaxed = true) {
        every { getBlockchain(any<Int>()) } returns null
    }
    private val wcManager = mockk<WCManager> { every { isUnsupportedMethod(any()) } returns false }
    private val handler = WCWalletRequestHandler(evmBlockchainManager, wcManager, WCRequestDecoder())
    private val responses = mutableListOf<JsonRpcResponse>()

    @Before
    fun setUp() {
        mockkObject(WCDelegate)
        every { WCDelegate.respondAutomatically(any(), capture(responses)) } just runs
    }

    @After
    fun tearDown() {
        unmockkObject(WCDelegate)
    }

    private fun screen(request: Wallet.Model.SessionRequest) = handler.screen(request, wcSession(), "owner")

    private fun assertRejected(code: Int, request: Wallet.Model.SessionRequest) {
        responses.clear()

        assertNull(screen(request))

        assertEquals(code, (responses.single() as JsonRpcResponse.JsonRpcError).code)
    }

    @Test
    fun screen_validRequest_returnsItWithOwnerAndAnswersNothing() {
        val request = screen(wcSessionRequest(id = 7))

        assertNotNull(request)
        assertEquals("owner", request?.ownerAccountId)
        assertTrue(responses.isEmpty())
    }

    @Test
    fun screen_outsideSessionNamespaces_answersUnauthorized() {
        assertRejected(4100, wcSessionRequest(method = "eth_signTransaction"))
        assertRejected(4100, wcSessionRequest(chainId = "eip155:56"))
        assertRejected(4100, wcSessionRequest(chainId = null))
        assertRejected(4100, wcSessionRequest(chainId = "stellar:pubnet"))
    }

    @Test
    fun screen_nonNumericEvmChain_answersUnauthorizedEvenIfApproved() {
        assertRejected(4100, wcSessionRequest(chainId = "eip155:abc"))
    }

    @Test
    fun screen_malformedParams_answersInvalidParams() {
        assertRejected(-32602, wcSessionRequest(params = "[]"))
        assertRejected(-32602, wcSessionRequest(method = "eth_sendTransaction", params = "[{}]"))
        assertRejected(-32602, wcSessionRequest(method = "wallet_switchEthereumChain", params = "[]"))
    }

    @Test
    fun screen_unsupportedMethod_answersMethodNotSupported() {
        every { wcManager.isUnsupportedMethod(any()) } returns true

        assertRejected(4200, wcSessionRequest(method = "eth_sign"))
    }

    @Test
    fun screen_switchToUnknownChain_answersUnrecognizedChain() {
        assertRejected(4902, switchChain())
    }

    @Test
    fun screen_switchToKnownChain_answersNullResult() {
        every { evmBlockchainManager.getBlockchain(56) } returns mockk()

        assertNull(screen(switchChain()))

        assertEquals(JsonRpcResponse.JsonRpcResult(1L, "null"), responses.single())
    }

    private fun switchChain() =
        wcSessionRequest(method = "wallet_switchEthereumChain", params = """[{"chainId":"0x38"}]""")
}
