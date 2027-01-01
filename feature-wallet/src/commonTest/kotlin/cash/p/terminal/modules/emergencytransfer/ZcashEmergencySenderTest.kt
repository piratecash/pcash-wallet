package cash.p.terminal.modules.emergencytransfer

import cash.p.terminal.core.ZcashFeeEstimate
import cash.p.terminal.core.ZcashMaxSendable
import cash.p.terminal.core.adapters.zcash.ZcashAdapter
import cash.p.terminal.core.managers.NotBroadcastException
import cash.p.terminal.core.managers.PendingTransactionRegistrar
import cash.p.terminal.wallet.AdapterState
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.entities.BalanceData
import cash.p.zcash.BroadcastResult
import cash.p.zcash.BroadcastStatus
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigDecimal

class ZcashEmergencySenderTest {

    private val account = testAccount("source")
    private val zec = testToken(BlockchainType.Zcash, code = "ZEC", decimals = 8)
    private val wallet = testWallet(zec, account)
    private val adapter = mockk<ZcashAdapter>(relaxed = true) {
        every { balanceState } returns AdapterState.Synced
        every { balanceData } returns BalanceData(BigDecimal("2"), pending = BigDecimal("0.5"))
        coEvery { maxSendable(DESTINATION, "") } returns ZcashMaxSendable(BigDecimal("1.9999"), limitedBySize = false)
        coEvery { estimateFee(BigDecimal("1.9999"), DESTINATION, "") } returns
            ZcashFeeEstimate.Planned(BigDecimal("0.0001"))
    }
    private val adapterManager = mockk<IAdapterManager>(relaxed = true) {
        every { getAdapterForWallet<ZcashAdapter>(wallet) } returns adapter
        every { getBalanceAdapterForWallet(any()) } returns null
    }
    private val pendingRegistrar = mockk<PendingTransactionRegistrar>(relaxed = true) {
        coEvery { register(any()) } returns "draft"
    }
    private val sender = ZcashEmergencySender(adapterManager, pendingRegistrar)

    @Test
    fun quote_maxSendable_withPlannedFeeAndPendingLocked() = runTest {
        val quote = sender.quote(wallet, DESTINATION, FeeLevel.High) as Quote.Ready

        assertEquals(BigDecimal("1.9999"), quote.amount)
        assertEquals(BigDecimal("0.0001"), quote.fee)
        assertEquals(BigDecimal("0.5"), quote.lockedAmount)
        assertEquals(null, quote.heldReason)
    }

    @Test
    fun quote_limitedBySize_remainderHeldAsTooManyCoins() = runTest {
        coEvery { adapter.maxSendable(DESTINATION, "") } returns
            ZcashMaxSendable(BigDecimal("1.5"), limitedBySize = true)
        coEvery { adapter.estimateFee(BigDecimal("1.5"), DESTINATION, "") } returns
            ZcashFeeEstimate.Planned(BigDecimal("0.0001"))

        val quote = sender.quote(wallet, DESTINATION, FeeLevel.High) as Quote.Ready

        assertEquals(BigDecimal("1.5"), quote.amount)
        assertEquals(BigDecimal("0.9999"), quote.lockedAmount)
        assertEquals(SkipReason.TooManyCoins, quote.heldReason)
    }

    @Test
    fun quote_limitedBySizeWithStaleBalance_heldWithoutNegativeRemainder() = runTest {
        coEvery { adapter.maxSendable(DESTINATION, "") } returns ZcashMaxSendable(BigDecimal("2"), limitedBySize = true)
        coEvery { adapter.estimateFee(BigDecimal("2"), DESTINATION, "") } returns
            ZcashFeeEstimate.Planned(BigDecimal("0.0001"))

        val quote = sender.quote(wallet, DESTINATION, FeeLevel.High) as Quote.Ready

        assertEquals(BigDecimal("0.5"), quote.lockedAmount)
        assertEquals(SkipReason.TooManyCoins, quote.heldReason)
    }

    @Test
    fun quote_notesDoNotCoverFee_belowFee() = runTest {
        coEvery { adapter.estimateFee(any(), any(), any()) } returns ZcashFeeEstimate.InsufficientBalance

        assertEquals(AssetState.Skipped(SkipReason.BelowFee), sender.quote(wallet, DESTINATION, FeeLevel.High))
    }

    @Test
    fun quoteAndSend_neverAllowAPublicOutput() = runTest {
        coEvery { adapter.send(any(), any(), any()) } returns
            BroadcastResult(errorCode = 0, message = TXID, status = BroadcastStatus.ACCEPTED)

        sender.send(sender.quote(wallet, DESTINATION, FeeLevel.High) as Quote.Ready, mockk(relaxed = true))

        coVerify(exactly = 1) { adapter.maxSendable(DESTINATION, "", allowPublicOutput = false) }
        coVerify(exactly = 1) { adapter.estimateFee(any(), DESTINATION, "", allowPublicOutput = false) }
        coVerify(exactly = 1) { adapter.send(any(), DESTINATION, "", allowPublicOutput = false) }
    }

    @Test
    fun send_accepted_sentWithTxId() = runTest {
        val quote = sender.quote(wallet, DESTINATION, FeeLevel.High) as Quote.Ready
        coEvery { adapter.send(any(), any(), any()) } returns
            BroadcastResult(errorCode = 0, message = TXID, status = BroadcastStatus.ACCEPTED)

        assertEquals(AssetState.Sent(listOf(TXID)), sender.send(quote, mockk(relaxed = true)))
    }

    @Test
    fun send_queued_unacknowledgedWithTxIdAndPendingRow() = runTest {
        val quote = sender.quote(wallet, DESTINATION, FeeLevel.High) as Quote.Ready
        coEvery { adapter.send(any(), any(), any()) } returns
            BroadcastResult(errorCode = 0, message = TXID, status = BroadcastStatus.QUEUED)

        assertEquals(AssetState.Unacknowledged(listOf(TXID)), sender.send(quote, mockk(relaxed = true)))
        coVerify { pendingRegistrar.updateTxId("draft", TXID) }
    }

    @Test
    fun send_failsBeforeBroadcast_notSentAndPendingRowDropped() = runTest {
        val quote = sender.quote(wallet, DESTINATION, FeeLevel.High) as Quote.Ready
        coEvery { adapter.send(any(), any(), any()) } throws
            NotBroadcastException(IllegalStateException("no session"))

        assertEquals(AssetState.NotSent(SkipReason.Error), sender.send(quote, mockk(relaxed = true)))
        coVerify { pendingRegistrar.deleteFailed("draft") }
    }

    @Test
    fun send_failsDuringBroadcast_unacknowledged() = runTest {
        val quote = sender.quote(wallet, DESTINATION, FeeLevel.High) as Quote.Ready
        coEvery { adapter.send(any(), any(), any()) } throws IllegalStateException("lost")

        assertEquals(AssetState.Unacknowledged(emptyList()), sender.send(quote, mockk(relaxed = true)))
    }

    private companion object {
        const val DESTINATION = "u1destination"
        const val TXID = "zcash-txid"
    }
}
