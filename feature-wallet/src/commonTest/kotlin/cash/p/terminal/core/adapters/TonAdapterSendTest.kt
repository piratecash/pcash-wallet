package cash.p.terminal.core.adapters

import cash.p.terminal.core.TransactionMaybeSentException
import cash.p.terminal.core.managers.TonKitWrapper
import cash.p.terminal.wallet.entities.TonWalletVersion
import io.horizontalsystems.tonkit.FriendlyAddress
import io.horizontalsystems.tonkit.core.TonKit
import io.horizontalsystems.tonkit.models.SignedTonMessage
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame

class TonAdapterSendTest {

    private val tonKit = mockk<TonKit>(relaxed = true) { every { account } returns null }
    private val adapter = TonAdapter(TonKitWrapper(tonKit, mockk(relaxed = true), TonWalletVersion.V4R2))
    private val message = mockk<SignedTonMessage> { every { boc } returns "boc" }
    private val unconfirmed =
        TonKit.WalletError.BroadcastUnconfirmed(HASH, IOException("https://tonapi.example/?key=1"))

    @Test
    fun send_signedMessageUnconfirmed_throwsMaybeSentWithHashAndCause() = runTest {
        coEvery { tonKit.send("boc") } throws unconfirmed

        assertMaybeSent { adapter.send(message) }
    }

    @Test
    fun sendNftTransfer_unconfirmed_throwsMaybeSentWithHashAndCause() = runTest {
        coEvery { tonKit.sendNftTransfer(any(), any(), any(), any()) } throws unconfirmed

        assertMaybeSent { adapter.sendNftTransfer(NFT, mockk<FriendlyAddress>(), null, null) }
    }

    @Test
    fun send_refused_keepsTheKitError() = runTest {
        val refusal = IllegalStateException("cannot apply external message")
        coEvery { tonKit.send("boc") } throws refusal

        assertSame(refusal, assertFailsWith<IllegalStateException> { adapter.send(message) })
    }

    private suspend fun assertMaybeSent(send: suspend () -> Unit) {
        val error = assertFailsWith<TransactionMaybeSentException> { send() }

        assertEquals(HASH, error.transactionHash)
        assertSame(unconfirmed, error.cause)
        assertNull(error.nodeAnswer)
    }

    private companion object {
        const val HASH = "message-hash"
        const val NFT = "0:0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
    }
}
