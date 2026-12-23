package cash.p.terminal.modules.eip20approve

import cash.p.terminal.core.TransactionMaybeSentException
import cash.p.terminal.modules.send.tron.stubTranslatorWithKeys
import io.horizontalsystems.tronkit.TronKit.TransactionError
import io.mockk.unmockkAll
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

class ApproveErrorMessageTest {

    @BeforeTest
    fun setUp() = stubTranslatorWithKeys()

    @AfterTest
    fun tearDown() = unmockkAll()

    @Test
    fun approveErrorMessage_tronRefusal_showsReason() = assertEquals(
        "send_rejected_by_network no energy",
        TransactionError.BroadcastFailed("CONTRACT_EXE_ERROR", "no energy", null).approveErrorMessage(),
    )

    @Test
    fun approveErrorMessage_maybeSent_doesNotLookLikeFailure() =
        assertEquals("send_maybe_sent_title", TransactionMaybeSentException("hash", null, null).approveErrorMessage())

    @Test
    fun approveErrorMessage_otherErrors_keepPreviousText() {
        assertEquals("own text", IllegalStateException("own text").approveErrorMessage())
        assertEquals("unexpected_error", RuntimeException("internals").approveErrorMessage())
    }
}
