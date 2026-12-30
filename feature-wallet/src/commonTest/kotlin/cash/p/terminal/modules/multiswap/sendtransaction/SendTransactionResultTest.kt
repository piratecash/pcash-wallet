package cash.p.terminal.modules.multiswap.sendtransaction

import cash.p.terminal.modules.send.SendResult
import io.horizontalsystems.ethereumkit.models.FullTransaction
import io.horizontalsystems.ethereumkit.models.Transaction
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SendTransactionResultTest {

    @Test
    fun getRecordUid_btcResult_returnsUidNotCanonicalHash() {
        val result = SendTransactionResult.Btc(uid = "u", canonicalHashReversedHex = "h")

        assertEquals("u", result.getRecordUid())
    }

    @Test
    fun getCanonicalTxHash_btcResult_returnsCanonicalHashNotUid() {
        val result = SendTransactionResult.Btc(uid = "u", canonicalHashReversedHex = "h")

        assertEquals("h", result.getCanonicalTxHash())
        assertNotEquals(result.getRecordUid(), result.getCanonicalTxHash())
    }

    @Test
    fun getCanonicalTxHash_evmResult_stripsZeroXPrefix() {
        val mockedTransaction = mockk<Transaction>(relaxed = true) {
            every { hashString } returns "0xabc"
        }
        val fullTransaction = mockk<FullTransaction>(relaxed = true) {
            every { transaction } returns mockedTransaction
        }
        val result = SendTransactionResult.Evm(fullTransaction)

        // record uid keeps the 0x-prefixed hash (history matching); canonical hash is bare (Thornode status)
        assertEquals("0xabc", result.getRecordUid())
        assertEquals("abc", result.getCanonicalTxHash())
        assertNotEquals(result.getRecordUid(), result.getCanonicalTxHash())
    }

    @Test
    fun tonResult_messageHashIsOnlyTheDepositLink() {
        val result = SendTransactionResult.Ton(SendResult.Sent(), messageHash = "message-hash")

        assertEquals("message-hash", result.getDepositLinkUid())
        assertNull(result.getRecordUid())
        assertNull(result.getCanonicalTxHash())
    }

    @Test
    fun unconfirmedResult_evmHash_canonicalHashIsBare() {
        val result = SendTransactionResult.Unconfirmed(uid = "0xabc", depositLinkUid = "0xabc")

        assertEquals("0xabc", result.getRecordUid())
        assertEquals("abc", result.getCanonicalTxHash())
        assertEquals("0xabc", result.getDepositLinkUid())
    }

    @Test
    fun unconfirmedResult_withoutRecordUid_isOnlyLinkedByTheDeposit() {
        val result = SendTransactionResult.Unconfirmed(uid = null, depositLinkUid = "message-hash")

        assertEquals("message-hash", result.getDepositLinkUid())
        assertNull(result.getRecordUid())
        assertNull(result.getCanonicalTxHash())
    }

    @Test
    fun getDepositLinkUid_otherChain_isTheRecordUid() {
        val result = SendTransactionResult.Btc(uid = "u", canonicalHashReversedHex = "h")

        assertEquals("u", result.getDepositLinkUid())
    }

    @Test
    fun beamResult_recordUidIsTheHistoryUidAndCanonicalHashTheTxId() {
        val result = SendTransactionResult.Beam(SendResult.SentButQueued("beam:7:account:tx"), "tx")

        assertEquals("beam:7:account:tx", result.getRecordUid())
        assertEquals("tx", result.getCanonicalTxHash())
    }
}
