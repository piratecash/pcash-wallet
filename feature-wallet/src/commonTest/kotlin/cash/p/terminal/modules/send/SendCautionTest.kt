package cash.p.terminal.modules.send

import cash.p.terminal.core.LocalizedException
import cash.p.terminal.core.TransactionMaybeSentException
import cash.p.terminal.resources.Hud_Text_NoInternet
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.send_maybe_sent_title
import cash.p.terminal.resources.send_rejected_by_network
import cash.p.terminal.resources.unexpected_error
import com.piratecash.monero.signer.HardwareWalletErrorCode
import com.piratecash.monero.signer.HardwareWalletOperationException
import io.horizontalsystems.core.Translator
import io.horizontalsystems.ethereumkit.api.core.RpcResponse
import io.horizontalsystems.ethereumkit.api.jsonrpc.JsonRpc
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import kotlin.test.assertTrue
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
    fun toSendCaution_unknownOutcome_warnsInsteadOfReportingFailure() {
        val error = TransactionMaybeSentException("hash", nodeAnswer = null, cause = IOException("io"))

        val caution = error.toSendCaution()

        assertTrue(caution.isWarning())
        assertEquals(Res.string.send_maybe_sent_title.key, caution.s.toString())
    }

    @Test
    fun sendFailureText_unknownOutcome_doesNotLookLikeFailure() {
        val error = TransactionMaybeSentException("hash", nodeAnswer = null, cause = IOException("io"))

        assertEquals(Res.string.send_maybe_sent_title.key, error.sendFailureText())
    }

    @Test
    fun toSendCaution_localizedExceptionWithArgs_passesThemToTheText() {
        LocalizedException(Res.string.send_rejected_by_network, "no energy").sendFailureText()

        verify { Translator.getString(Res.string.send_rejected_by_network, "no energy") }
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
