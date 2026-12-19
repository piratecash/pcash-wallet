package cash.p.terminal.network.binance.api

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import java.math.BigInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BinanceBlockQueriesTest {

    private val rpc = mockk<EthereumRpcApi>()
    private val api = BinanceApiImpl(rpc)

    @Test
    fun headBlock_firstNodeAnswersInvalidHex_fallsOverToNextNode() = runTest {
        coEvery { rpc.blockNumber(any()) } returnsMany listOf("garbage", "0x10")

        assertEquals(16L, api.headBlock())
        coVerify(exactly = 2) { rpc.blockNumber(any()) }
    }

    @Test
    fun headBlock_nodeThrowsThenAnswers_fallsOver() = runTest {
        coEvery { rpc.blockNumber(any()) } throws IllegalStateException("down") andThen "0x1"

        assertEquals(1L, api.headBlock())
    }

    @Test
    fun headBlock_allNodesFail_returnsNull() = runTest {
        coEvery { rpc.blockNumber(any()) } returns "0x"

        assertNull(api.headBlock())
        coVerify(exactly = 13) { rpc.blockNumber(any()) }
    }

    @Test
    fun getTokenBalanceUnits_blockTag_isPassedToTheNode() = runTest {
        coEvery { rpc.getTokenBalanceAt(any(), "0xc", "0xw", "0x2a") } returns "0x" + "0".repeat(62) + "ff"

        assertEquals(BigInteger.valueOf(255), api.getTokenBalanceUnits("0xc", "0xw", "0x2a"))
    }

    @Test
    fun blockTimestamp_validAnswer_returnsSeconds() = runTest {
        coEvery { rpc.blockTimestamp(any(), 7L) } returns "0x5f5e100"

        assertEquals(100_000_000L, api.blockTimestamp(7L))
    }

    @Test
    fun transactionCount_tagPending_isPassedToTheNode() = runTest {
        coEvery { rpc.transactionCount(any(), "0xa", "pending") } returns "0x3"

        assertEquals(3L, api.transactionCount("0xa", "pending"))
    }

    @Test
    fun headBlock_largestLongQuantity_returnsIt() = runTest {
        coEvery { rpc.blockNumber(any()) } returns "0x7fffffffffffffff"

        assertEquals(Long.MAX_VALUE, api.headBlock())
    }

    @Test
    fun transactionCount_quantityAbove63Bits_isRejectedByEveryNode() = runTest {
        coEvery { rpc.transactionCount(any(), any(), any()) } returns "0x8000000000000000"

        assertNull(api.transactionCount("0xa", "pending"))
    }

    @Test
    fun isTransactionMined_notFoundOnFirstNode_returnsFalseWithoutFailover() = runTest {
        coEvery { rpc.transactionByHash(any(), "0xtx") } returns RpcTransaction(found = false)

        assertFalse(api.isTransactionMined("0xtx", "0xaa", 5L))
        coVerify(exactly = 1) { rpc.transactionByHash(any(), "0xtx") }
    }

    @Test
    fun isTransactionMined_pendingOnFirstNode_returnsFalseWithoutFailover() = runTest {
        coEvery { rpc.transactionByHash(any(), "0xtx") } returns
            RpcTransaction(found = true, from = "0xaa", nonceHex = "0x5", blockNumberHex = null)

        assertFalse(api.isTransactionMined("0xtx", "0xaa", 5L))
        coVerify(exactly = 1) { rpc.transactionByHash(any(), "0xtx") }
    }

    @Test
    fun isTransactionMined_firstNodeNullThenMinedIgnoreCase_fallsOverAndReturnsTrue() = runTest {
        coEvery { rpc.transactionByHash(any(), "0xtx") } returnsMany listOf(
            null,
            RpcTransaction(found = true, from = "0xAA", nonceHex = "0x5", blockNumberHex = "0x10"),
        )

        assertTrue(api.isTransactionMined("0xtx", "0xaa", 5L))
        coVerify(exactly = 2) { rpc.transactionByHash(any(), "0xtx") }
    }

    @Test
    fun isTransactionMined_malformedFieldsThenMined_fallsOverAndReturnsTrue() = runTest {
        coEvery { rpc.transactionByHash(any(), "0xtx") } returnsMany listOf(
            RpcTransaction(found = true, from = null, nonceHex = "0x5", blockNumberHex = "0x10"),
            RpcTransaction(found = true, from = "0xaa", nonceHex = "bad", blockNumberHex = "0x10"),
            RpcTransaction(found = true, from = "0xaa", nonceHex = "0x5", blockNumberHex = "0x"),
            RpcTransaction(found = true, from = "0xaa", nonceHex = "0x5", blockNumberHex = "0x10"),
        )

        assertTrue(api.isTransactionMined("0xtx", "0xaa", 5L))
        coVerify(exactly = 4) { rpc.transactionByHash(any(), "0xtx") }
    }

    @Test
    fun isTransactionMined_mismatchedFromOrNonce_returnsFalseWithoutFailover() = runTest {
        coEvery { rpc.transactionByHash(any(), "0xtx1") } returns
            RpcTransaction(found = true, from = "0xbb", nonceHex = "0x5", blockNumberHex = "0x10")
        coEvery { rpc.transactionByHash(any(), "0xtx2") } returns
            RpcTransaction(found = true, from = "0xaa", nonceHex = "0x4", blockNumberHex = "0x10")

        assertFalse(api.isTransactionMined("0xtx1", "0xaa", 5L))
        assertFalse(api.isTransactionMined("0xtx2", "0xaa", 5L))
        coVerify(exactly = 1) { rpc.transactionByHash(any(), "0xtx1") }
        coVerify(exactly = 1) { rpc.transactionByHash(any(), "0xtx2") }
    }

    @Test
    fun isTransactionMined_allNodesFail_returnsFalse() = runTest {
        coEvery { rpc.transactionByHash(any(), "0xtx") } throws IllegalStateException("down")

        assertFalse(api.isTransactionMined("0xtx", "0xaa", 5L))
        coVerify(exactly = 13) { rpc.transactionByHash(any(), "0xtx") }
    }
}
