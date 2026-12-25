package cash.p.terminal.modules.transactions

import cash.p.terminal.core.storage.SwapProviderTransactionsStorage
import cash.p.terminal.entities.transactionrecords.PendingTransactionRecord
import cash.p.terminal.network.changenow.domain.entity.TransactionStatusEnum
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.transaction.TransactionSource
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.verify
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Test

class SwapProviderRecordResolverPendingTest {

    private val rune = nativeToken(BlockchainType.Thorchain)
    private val cacao = nativeToken(BlockchainType.Mayachain)
    private val tcy = Token(rune.coin, rune.blockchain, TokenType.ThorchainAsset("tcy"), 8)
    private val ton = nativeToken(BlockchainType.Ton)

    private val storage = mockk<SwapProviderTransactionsStorage> {
        every { getByOutgoingRecordUid(any()) } returns null
        every { getByTokenIn(any(), any(), any()) } returns null
        every { setOutgoingRecordUid(any(), any()) } just Runs
    }
    private val resolver = SwapProviderRecordResolver(storage, mockk { every { findMatch(any()) } returns null })

    @Test
    fun findAndLink_pendingThorchainRow_findsSwapStoredUnderHashAndDenom() {
        mapOf(rune to "$HASH-rune", cacao to "$HASH-cacao", tcy to "$HASH-tcy").forEach { (token, storedUid) ->
            val swap = testProviderSwap(TransactionStatusEnum.WAITING, outgoingRecordUid = storedUid)
            every { storage.getByOutgoingRecordUid(storedUid) } returns swap

            assertEquals(swap, resolver.findAndLink(pendingRecord(token), matchedSwap = null)?.swap)
        }
    }

    @Test
    fun findAndLink_pendingRowWithoutChainUid_keepsStoredRecordUid() {
        val swap = testProviderSwap(TransactionStatusEnum.WAITING, outgoingRecordUid = "$HASH:w5")
        every { storage.getByTokenIn(any(), any(), any()) } returns swap

        val resolved = resolver.findAndLink(pendingRecord(ton), matchedSwap = null)

        assertEquals(swap, resolved?.swap)
        verify(exactly = 0) { storage.setOutgoingRecordUid(any(), any()) }
    }

    @Test
    fun findAndLink_pendingRowOfUnlinkedSwap_linksRecordUid() {
        val swap = testProviderSwap(TransactionStatusEnum.WAITING, outgoingRecordUid = null)
        every { storage.getByTokenIn(any(), any(), any()) } returns swap

        resolver.findAndLink(pendingRecord(rune), matchedSwap = null)
        resolver.findAndLink(pendingRecord(ton), matchedSwap = null)

        verify { storage.setOutgoingRecordUid(swap.date, "$HASH-rune") }
        verify { storage.setOutgoingRecordUid(swap.date, HASH) }
    }

    private fun nativeToken(type: BlockchainType) =
        Token(Coin(type.uid, type.uid, type.uid), Blockchain(type, type.uid, null), TokenType.Native, 8)

    private fun pendingRecord(token: Token) = PendingTransactionRecord(
        uid = "draft-id",
        transactionHash = HASH,
        timestamp = 1_700_000_000L,
        source = TransactionSource(token.blockchain, mockk(relaxed = true), null),
        token = token,
        amount = BigDecimal.ONE,
        toAddress = "",
        fromAddress = "",
        expiresAt = Long.MAX_VALUE,
        memo = null,
    )

    private companion object {
        const val HASH = "E0C97FCAB81C8CF22B235F38A7CAA97134719BD36C26746DA900B1DC7424E460"
    }
}
