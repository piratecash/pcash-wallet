package cash.p.terminal.core.managers

import cash.p.terminal.core.TransactionMaybeSentException
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.ethereumkit.api.jsonrpc.JsonRpc
import io.horizontalsystems.ethereumkit.api.core.RpcResponse
import io.horizontalsystems.ethereumkit.core.EthereumKit
import io.horizontalsystems.merkleiokit.MerkleTransactionAdapter
import io.mockk.every
import io.mockk.mockk
import io.reactivex.Single
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame

class EvmKitWrapperBroadcastTest {

    private val evmKit = mockk<EthereumKit>()
    private val merkleAdapter = mockk<MerkleTransactionAdapter>()
    private val wrapper = EvmKitWrapper(evmKit, BlockchainType.Ethereum, null, merkleAdapter, byteArrayOf(), mockk())
    private val unconfirmed =
        EthereumKit.BroadcastUnconfirmed(byteArrayOf(0x0a, 0x1b), IOException("https://rpc.example/secret-key"))

    @Test
    fun broadcast_unconfirmed_throwsMaybeSentWithTheHashOfHistory() = runTest {
        every { evmKit.send(any(), any()) } returns Single.error(unconfirmed)

        assertMaybeSent(mevProtected = false)
    }

    @Test
    fun broadcast_mevProtectedUnconfirmed_throwsMaybeSentWithTheHashOfHistory() = runTest {
        every { merkleAdapter.send(any(), any()) } returns Single.error(unconfirmed)

        assertMaybeSent(mevProtected = true)
    }

    @Test
    fun broadcast_unconfirmedAfterNodeAnswer_keepsTheAnswerAsOneCleanLine() = runTest {
        val answer = JsonRpc.ResponseError.RpcError(RpcResponse.Error(-32000, "nonce too low:\u202E\n next 5"))
        every { evmKit.send(any(), any()) } returns
            Single.error(EthereumKit.BroadcastUnconfirmed(byteArrayOf(0x0a, 0x1b), answer))

        val error = assertFailsWith<TransactionMaybeSentException> { wrapper.broadcast(prepared(mevProtected = false)) }

        assertEquals("nonce too low: next 5", error.nodeAnswer)
    }

    @Test
    fun broadcast_refused_keepsTheKitError() = runTest {
        val refusal = JsonRpc.ResponseError.RpcError(RpcResponse.Error(-32000, "insufficient funds for gas"))
        every { evmKit.send(any(), any()) } returns Single.error(refusal)

        val error = assertFailsWith<JsonRpc.ResponseError.RpcError> {
            wrapper.broadcast(prepared(mevProtected = false))
        }

        assertSame(refusal, error)
    }

    private suspend fun assertMaybeSent(mevProtected: Boolean) {
        val error = assertFailsWith<TransactionMaybeSentException> { wrapper.broadcast(prepared(mevProtected)) }

        assertEquals("0x0a1b", error.transactionHash)
        assertSame(unconfirmed, error.cause)
        assertNull(error.nodeAnswer)
    }

    private fun prepared(mevProtected: Boolean) = PreparedEvmTransaction(mockk(), mockk(), mockk(), mevProtected)
}
