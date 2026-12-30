package cash.p.terminal.core.adapters

import cash.p.terminal.core.TransactionMaybeSentException
import cash.p.terminal.core.managers.SolanaKitWrapper
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import io.horizontalsystems.solanakit.Signer
import io.horizontalsystems.solanakit.SolanaKit
import io.horizontalsystems.solanakit.models.Address
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.io.IOException
import java.math.BigDecimal
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame

class SolanaAdapterSendTest {

    private val solanaKit = mockk<SolanaKit>(relaxed = true)
    private val kitWrapper = SolanaKitWrapper(solanaKit, mockk<Signer>())
    private val recipient = Address(RECIPIENT)
    private val unconfirmed = SolanaKit.BroadcastUnconfirmed(SIGNATURE, IOException("https://rpc.example/?api-key=1"))

    @Test
    fun send_nativeUnconfirmed_throwsMaybeSentWithSignatureAndCause() = runTest {
        coEvery { solanaKit.sendSol(any(), any(), any()) } throws unconfirmed

        assertMaybeSent { SolanaAdapter(kitWrapper).send(BigDecimal.ONE, recipient) }
    }

    @Test
    fun send_splUnconfirmed_throwsMaybeSentWithSignatureAndCause() = runTest {
        coEvery { solanaKit.sendSpl(any(), any(), any(), any()) } throws unconfirmed

        assertMaybeSent { splAdapter().send(BigDecimal.ONE, recipient) }
    }

    @Test
    fun send_rawTransactionUnconfirmed_throwsMaybeSentWithSignatureAndCause() = runTest {
        coEvery { solanaKit.sendRawTransaction(any(), any()) } throws unconfirmed

        assertMaybeSent { SolanaAdapter(kitWrapper).send(byteArrayOf(1)) }
    }

    @Test
    fun send_refused_keepsTheKitError() = runTest {
        coEvery { solanaKit.sendSol(any(), any(), any()) } throws IllegalStateException("Transaction simulation failed")

        val error = assertFailsWith<IllegalStateException> { SolanaAdapter(kitWrapper).send(BigDecimal.ONE, recipient) }

        assertEquals("Transaction simulation failed", error.message)
    }

    private suspend fun assertMaybeSent(send: suspend () -> Unit) {
        val error = assertFailsWith<TransactionMaybeSentException> { send() }

        assertEquals(SIGNATURE, error.transactionHash)
        assertSame(unconfirmed, error.cause)
        assertNull(error.nodeAnswer)
    }

    private fun splAdapter(): SplAdapter {
        val token = mockk<Token>(relaxed = true) { every { decimals } returns 6 }
        return SplAdapter(kitWrapper, mockk<Wallet>(relaxed = true) { every { this@mockk.token } returns token }, MINT)
    }

    private companion object {
        const val SIGNATURE = "solana-signature"
        const val RECIPIENT = "9WzDXwBbmkg8ZTbNMqUxvQRAyrZzDsGYdLVL9zYtAWWM"
        const val MINT = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"
    }
}
