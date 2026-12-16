package cash.p.terminal.entities.transactionrecords.monero

import cash.p.terminal.entities.TransactionValue
import cash.p.terminal.entities.transactionrecords.TransactionRecordType
import cash.p.terminal.modules.transactions.TransactionStatus
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.transaction.TransactionSource
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import java.math.BigDecimal

class MoneroTransactionRecordTest {

    @Test
    fun status_chainGrewSinceHistoryRead_countsFromChainHeight() {
        val status = record(blockHeight = 1_000, storedConfirmations = 3).status(1_005)

        assertEquals(0.5f, (status as TransactionStatus.Processing).progress, 0f)
    }

    @Test
    fun status_noConfirmationsYet_keepsVisibleProgressArc() {
        val status = record(blockHeight = null, storedConfirmations = 0).status(1_005)

        assertEquals(0.15f, (status as TransactionStatus.Processing).progress, 0f)
    }

    @Test
    fun confirmations_noChainHeight_keepsStoredCount() {
        assertEquals(3L, record(blockHeight = 1_000, storedConfirmations = 3).confirmations(null))
    }

    @Test
    fun confirmations_notMined_isZero() {
        assertEquals(0L, record(blockHeight = null, storedConfirmations = 0).confirmations(1_005))
    }

    @Test
    fun status_chainReachedThreshold_isCompleted() {
        assertSame(TransactionStatus.Completed, record(blockHeight = 1_000, storedConfirmations = 3).status(1_010))
    }

    private fun record(blockHeight: Int?, storedConfirmations: Long): MoneroTransactionRecord {
        val token = mockk<Token>(relaxed = true)
        return MoneroTransactionRecord(
            uid = "uid",
            transactionHash = "hash",
            blockHeight = blockHeight,
            confirmationsThreshold = 10,
            timestamp = 0,
            source = mockk<TransactionSource>(relaxed = true),
            transactionRecordType = TransactionRecordType.MONERO_INCOMING,
            token = token,
            amount = BigDecimal.ONE,
            fee = TransactionValue.CoinValue(token, BigDecimal.ZERO),
            subaddressLabel = null,
            isPending = false,
            confirmations = storedConfirmations,
        )
    }
}
