package cash.p.terminal.modules.transactions

import cash.p.terminal.core.storage.SwapProviderTransactionsStorage
import cash.p.terminal.entities.TransactionValue
import cash.p.terminal.entities.transactionrecords.ton.TonTransactionRecord
import cash.p.terminal.entities.transactionrecords.ton.TonTransactionRecord.Action.Type
import cash.p.terminal.network.changenow.domain.entity.TransactionStatusEnum
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.meta
import cash.p.terminal.wallet.transaction.TransactionSource
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.tonkit.models.Event
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SwapProviderRecordResolverTonTest {

    private val ton = Token(
        Coin("toncoin", "Toncoin", "TON"),
        Blockchain(BlockchainType.Ton, "The Open Network", null),
        TokenType.Native,
        9,
    )
    private val order = testProviderSwap(TransactionStatusEnum.WAITING, outgoingRecordUid = MESSAGE_HASH)
    private val storage = mockk<SwapProviderTransactionsStorage>(relaxed = true) {
        every { getByOutgoingRecordUid(any()) } returns null
        every { getByTokenIn(any(), any(), any()) } returns null
        every { getByOutgoingRecordUid(MESSAGE_HASH) } returns order
    }
    private val resolver = SwapProviderRecordResolver(storage, mockk { every { findMatch(any()) } returns null })

    @Test
    fun findAndLink_finishedDeposit_foundByMessageHashAndRelinkedToItsUid() {
        mapOf(V4R2 to EVENT_ID, W5 to "$EVENT_ID:w5").forEach { (sourceMeta, uid) ->
            val resolved = resolver.findAndLink(finishedDeposit(sourceMeta), matchedSwap = null)

            assertEquals(order, resolved?.swap)
            verify(exactly = 1) { storage.setOutgoingRecordUid(order.date, uid) }
        }
        verify(exactly = 0) { storage.getByTokenIn(any(), any(), any()) }
    }

    @Test
    fun findAndLink_depositInProgress_foundButNotRelinked() {
        listOf(V4R2, W5).forEach { sourceMeta ->
            val inProgress = record(event(MESSAGE_HASH, inProgress = true), sourceMeta)

            val resolved = resolver.findAndLink(inProgress, matchedSwap = null)

            assertEquals(order, resolved?.swap)
        }
        verify(exactly = 0) { storage.setOutgoingRecordUid(any(), any()) }
    }

    @Test
    fun findAndLink_orderLinkedToMempoolUidOfW5_relinkedToTheFinishedEvent() {
        val linkedToMempool = order.copy(outgoingRecordUid = "$MESSAGE_HASH:w5")
        every { storage.getByOutgoingRecordUid(MESSAGE_HASH) } returns null
        every { storage.getByTokenIn(ton, any(), any()) } returns linkedToMempool

        val resolved = resolver.findAndLink(finishedDeposit(W5), matchedSwap = null)

        assertEquals(linkedToMempool, resolved?.swap)
        verify(exactly = 1) { storage.setOutgoingRecordUid(order.date, "$EVENT_ID:w5") }
    }

    @Test
    fun find_payoutOfTheSameAmount_isNotTheDeposit() {
        every { storage.getByTokenIn(ton, any(), any()) } returns order
        val payout = Type.Receive(coins(30), from = "ton-provider", to = null, memo = null)

        assertNull(resolver.find(record(event(EVENT_ID, extMsgHash = "payout-message"), type = payout)))
    }

    @Test
    fun isExtraSwapRecord_depositWithStoredHash_onlyWhenCoinMoved() {
        val nft = sent(TransactionValue.NftValue("nft", BigDecimal("-1"), tokenName = null, tokenSymbol = "NFT"))
        val event = event(EVENT_ID, extMsgHash = MESSAGE_HASH)
        val visibility = testSearchVisibility(storage)

        assertTrue(visibility.isExtraSwapRecord(record(event)))
        assertFalse(visibility.isExtraSwapRecord(record(event, type = nft)))
    }

    private fun finishedDeposit(sourceMeta: String?) = record(event(EVENT_ID, extMsgHash = MESSAGE_HASH), sourceMeta)

    private fun event(id: String, inProgress: Boolean = false, extMsgHash: String? = null) =
        Event(id, lt = 1L, 1_700_000_000L, scam = false, inProgress, extra = 0L, emptyList(), extMsgHash)

    private fun record(
        event: Event,
        sourceMeta: String? = V4R2,
        type: Type = sent(coins(-30)),
    ) = TonTransactionRecord(
        source = TransactionSource(ton.blockchain, mockk(relaxed = true), sourceMeta),
        event = event,
        token = ton,
        actions = listOf(TonTransactionRecord.Action(type, TransactionStatus.Completed)),
    )

    private fun sent(value: TransactionValue) = Type.Send(value, "ton-deposit", sentToSelf = false, memo = null)

    private fun coins(amount: Int) = TransactionValue.CoinValue(ton, amount.toBigDecimal())

    private companion object {
        val V4R2 = TokenType.Native.meta
        val W5 = TokenType.TonW5Native.meta
        const val MESSAGE_HASH = "message-hash"
        const val EVENT_ID = "event-id"
    }
}
