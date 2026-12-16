package cash.p.terminal.modules.transactionInfo

import cash.p.terminal.entities.TransactionValue
import cash.p.terminal.entities.transactionrecords.PendingTransactionRecord
import cash.p.terminal.entities.transactionrecords.TransactionRecord
import cash.p.terminal.entities.transactionrecords.TransactionRecordType
import cash.p.terminal.entities.transactionrecords.monero.MoneroTransactionRecord
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.transaction.TransactionSource
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class MoneroConfirmationStateTest {

    private val moneroToken = token(BlockchainType.Monero)
    private val moneroSource = TransactionSource(moneroToken.blockchain, mockk(relaxed = true), null)

    @Test
    fun state_incomingRecord_usesLiveConfirmationsAndIncomingFlag() {
        val state = moneroState(monero(TransactionRecordType.MONERO_INCOMING, storedConfirmations = 3), 1_005)

        assertEquals(5L, state?.confirmations)
        assertTrue(state?.incoming == true)
    }

    @Test
    fun state_outgoingRecord_isNotIncoming() {
        val state = moneroState(monero(TransactionRecordType.MONERO_OUTGOING, storedConfirmations = 3), null)

        assertEquals(3L, state?.confirmations)
        assertFalse(state?.incoming == true)
    }

    @Test
    fun state_failedRecord_isNull() {
        assertNull(moneroState(monero(TransactionRecordType.MONERO_OUTGOING, failed = true), 1_005))
    }

    @Test
    fun state_broadcastPending_hasZeroConfirmationsAndIsOutgoing() {
        val state = moneroState(pending(BlockchainType.Monero, hash = "hash"), 1_005)

        assertEquals(0L, state?.confirmations)
        assertFalse(state?.incoming == true)
    }

    @Test
    fun state_offlineSignedPending_isNull() {
        assertNull(moneroState(pending(BlockchainType.Monero, hash = "hash"), 1_005, offlineSigned = true))
    }

    @Test
    fun state_draftPendingWithoutHash_isNull() {
        assertNull(moneroState(pending(BlockchainType.Monero, hash = " "), 1_005))
    }

    @Test
    fun state_nonMoneroPending_isNull() {
        assertNull(moneroState(pending(BlockchainType.Bitcoin, hash = "hash"), 1_005))
    }

    @Test
    fun minutesLeft_threeConfirmations_isTwoMinutesPerRemainingBlock() {
        assertEquals(14, MoneroConfirmationState(confirmations = 3, incoming = true).minutesLeft)
    }

    @Test
    fun awaiting_tenConfirmations_isFalse() {
        assertFalse(MoneroConfirmationState(confirmations = 10, incoming = true).awaiting)
        assertTrue(MoneroConfirmationState(confirmations = 9, incoming = true).awaiting)
    }

    private fun moneroState(record: TransactionRecord, height: Int?, offlineSigned: Boolean = false) =
        moneroConfirmationState(record, height, offlineSigned)

    private fun token(type: BlockchainType) =
        Token(Coin(type.uid, type.uid, type.uid), Blockchain(type, type.uid, null), TokenType.Native, 8)

    private fun monero(type: TransactionRecordType, storedConfirmations: Long = 0, failed: Boolean = false) =
        MoneroTransactionRecord(
            uid = "uid",
            transactionHash = "hash",
            blockHeight = 1_000,
            confirmationsThreshold = 10,
            timestamp = 0,
            failed = failed,
            source = moneroSource,
            transactionRecordType = type,
            token = moneroToken,
            amount = BigDecimal.ONE,
            fee = TransactionValue.CoinValue(moneroToken, BigDecimal.ZERO),
            subaddressLabel = null,
            isPending = false,
            confirmations = storedConfirmations,
        )

    private fun pending(type: BlockchainType, hash: String): PendingTransactionRecord {
        val token = token(type)
        return PendingTransactionRecord(
            uid = "pending",
            transactionHash = hash,
            timestamp = 0,
            source = TransactionSource(token.blockchain, mockk(relaxed = true), null),
            token = token,
            amount = BigDecimal.ONE,
            toAddress = "to",
            fromAddress = "from",
            expiresAt = Long.MAX_VALUE,
            memo = null,
        )
    }
}
