package cash.p.terminal.modules.send

import cash.p.terminal.core.LocalizedException
import cash.p.terminal.resources.Hud_Text_NoInternet
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.unexpected_error
import com.piratecash.monero.signer.HardwareWalletErrorCode
import com.piratecash.monero.signer.HardwareWalletOperationException
import io.horizontalsystems.core.Translator
import io.horizontalsystems.ethereumkit.api.core.RpcResponse
import io.horizontalsystems.ethereumkit.api.jsonrpc.JsonRpc
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.jetbrains.compose.resources.StringResource
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.UnknownHostException
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SendCautionTest {

    @Before
    fun setUp() {
        mockkObject(Translator)
        every { Translator.getString(any(), *anyVararg()) } answers { firstArg<StringResource>().key }
    }

    @After
    fun tearDown() {
        unmockkObject(Translator)
    }

    @Test
    fun sendFailureText_errorWithMessage_showsMessage() {
        assertEquals("send failed", IllegalStateException("send failed").sendFailureText())
    }

    @Test
    fun sendFailureText_errorWithoutMessage_showsUnexpectedError() {
        assertEquals(Res.string.unexpected_error.key, IllegalStateException().sendFailureText())
    }

    @Test
    fun sendFailureText_localizedException_showsItsResource() {
        assertEquals(
            Res.string.Hud_Text_NoInternet.key,
            LocalizedException(Res.string.Hud_Text_NoInternet).sendFailureText(),
        )
    }

    @Test
    fun sendFailureText_wrappedUnknownHost_showsNoInternet() {
        assertEquals(
            Res.string.Hud_Text_NoInternet.key,
            RuntimeException(UnknownHostException("rpc.example")).sendFailureText(),
        )
    }

    @Test
    fun sendFailureText_wrappedIoException_showsIoMessage() {
        assertEquals("refused", RuntimeException(ConnectException("refused")).sendFailureText())
    }

    @Test
    fun sendFailureText_ownMessageWithIoCause_keepsOwnMessage() {
        assertEquals("own text", RuntimeException("own text", IOException("io")).sendFailureText())
    }

    @Test
    fun sendFailureText_rpcError_showsNodeReason() {
        val error = JsonRpc.ResponseError.RpcError(
            RpcResponse.Error(-32000, "replacement transaction underpriced")
        )

        assertEquals("replacement transaction underpriced", error.sendFailureText())
    }

    @Test
    fun sendFailureText_rpcErrorWithoutMessage_showsUnexpectedError() {
        val error = JsonRpc.ResponseError.RpcError(RpcResponse.Error(-32000, ""))

        assertEquals(Res.string.unexpected_error.key, error.sendFailureText())
    }

    @Test
    fun sendFailureText_hardwareCancellation_returnsNull() {
        assertNull(HardwareWalletOperationException(HardwareWalletErrorCode.Cancelled, null).sendFailureText())
    }
}
