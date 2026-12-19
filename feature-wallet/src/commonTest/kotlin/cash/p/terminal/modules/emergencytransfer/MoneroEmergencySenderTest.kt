package cash.p.terminal.modules.emergencytransfer

import cash.p.terminal.core.adapters.MoneroAdapter
import cash.p.terminal.core.managers.LocallyCreatedTransactionRepository
import cash.p.terminal.core.managers.MoneroSweep
import cash.p.terminal.core.managers.MoneroSweepUncertainException
import cash.p.terminal.core.managers.NotBroadcastException
import cash.p.terminal.core.managers.PendingTransactionRegistrar
import cash.p.terminal.core.utils.MoneroAddressDeriver
import cash.p.terminal.wallet.AdapterState
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.entities.BalanceData
import com.m2049r.xmrwallet.model.PendingTransaction
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException
import java.math.BigDecimal

class MoneroEmergencySenderTest {

    private val account = testAccount("source")
    private val xmr = testToken(BlockchainType.Monero, code = "XMR", decimals = 12)
    private val wallet = testWallet(xmr, account)
    private val ownAddress = requireNotNull(MoneroAddressDeriver.address(account.type))
    private val adapter = mockk<MoneroAdapter>(relaxed = true) {
        every { balanceState } returns AdapterState.Synced
        every { sendAllowed() } returns true
        every { receiveAddress } returns ownAddress
        every { isAddressValid(DESTINATION) } returns true
        every { unlockedBalance } returns BigDecimal("3")
        every { balanceData } returns BalanceData(BigDecimal("5"))
        coEvery { estimateSweepFee(any(), any()) } returns BigDecimal("0.0001")
    }
    private val adapterManager = mockk<IAdapterManager>(relaxed = true) {
        every { getAdapterForWallet<MoneroAdapter>(wallet) } returns adapter
    }
    private val locallyCreated = mockk<LocallyCreatedTransactionRepository>(relaxed = true)
    private val pendingRegistrar = mockk<PendingTransactionRegistrar>(relaxed = true) {
        coEvery { register(any()) } returns "draft"
    }
    private val sender = MoneroEmergencySender(adapterManager, pendingRegistrar, locallyCreated)
    private val sweep = MoneroSweep(listOf("tx1", "tx2"), BigDecimal("2.9998"), BigDecimal("0.0002"))
    private val sweepTotals = SendTotals(BigDecimal("2.9998"), BigDecimal("0.0002"))

    @Test
    fun quote_unlocked_sweepAmountWithRestLocked() = runTest {
        val quote = sender.quote(wallet, DESTINATION, FeeLevel.Normal) as Quote.Ready

        assertEquals(BigDecimal("2.9999"), quote.amount)
        assertEquals(BigDecimal("0.0001"), quote.fee)
        assertEquals(BigDecimal("2"), quote.lockedAmount)
    }

    @Test
    fun quote_highFeeLevel_estimatesWithHigherPriority() = runTest {
        sender.quote(wallet, DESTINATION, FeeLevel.High)

        coVerify { adapter.estimateSweepFee(DESTINATION, PendingTransaction.Priority.Priority_Medium) }
    }

    @Test
    fun quote_confirmedPriority_keptOverFeeLevel() = runTest {
        val confirmed = MoneroEmergencySender.Params(PendingTransaction.Priority.Priority_Medium)

        val quote = sender.quote(wallet, DESTINATION, FeeLevel.Normal, confirmed) as Quote.Ready

        coVerify { adapter.estimateSweepFee(DESTINATION, PendingTransaction.Priority.Priority_Medium) }
        assertEquals(confirmed.priority, (quote.params as MoneroEmergencySender.Params).priority)
    }

    @Test
    fun quote_derivedAddressDiffersFromWallet_addressCheckFailed() = runTest {
        every { adapter.receiveAddress } returns "4-another-wallet"

        assertEquals(
            AssetState.Skipped(SkipReason.AddressCheckFailed),
            sender.quote(wallet, DESTINATION, FeeLevel.Normal),
        )
    }

    @Test
    fun quote_destinationRejectedByKit_addressCheckFailed() = runTest {
        every { adapter.isAddressValid(DESTINATION) } returns false

        assertEquals(
            AssetState.Skipped(SkipReason.AddressCheckFailed),
            sender.quote(wallet, DESTINATION, FeeLevel.Normal),
        )
    }

    @Test
    fun quote_nothingUnlocked_locked() = runTest {
        every { adapter.unlockedBalance } returns BigDecimal.ZERO

        assertEquals(AssetState.Skipped(SkipReason.Locked), sender.quote(wallet, DESTINATION, FeeLevel.Normal))
    }

    @Test
    fun send_sweepSplitInTwo_sentWithEveryTxIdAndBuiltTotals() = runTest {
        val quote = sender.quote(wallet, DESTINATION, FeeLevel.Normal) as Quote.Ready
        coEvery { adapter.sweepAll(DESTINATION, any()) } returns sweep

        assertEquals(AssetState.Sent(listOf("tx1", "tx2"), sweepTotals), sender.send(quote, mockk(relaxed = true)))
        coVerify { locallyCreated.markCreated(wallet, "tx1") }
        coVerify { locallyCreated.markCreated(wallet, "tx2") }
    }

    @Test
    fun send_sweep_pendingRowRegisteredUnderFirstTxId() = runTest {
        val quote = sender.quote(wallet, DESTINATION, FeeLevel.Normal) as Quote.Ready
        coEvery { adapter.sweepAll(DESTINATION, any()) } returns sweep

        sender.send(quote, mockk(relaxed = true))

        coVerify { pendingRegistrar.register(match { it.wallet == wallet && it.toAddress == DESTINATION }) }
        coVerify { pendingRegistrar.updateTxId("draft", "tx1") }
    }

    @Test
    fun send_commitFailsMidway_unacknowledgedWithEveryTxIdAndTotals() = runTest {
        val quote = sender.quote(wallet, DESTINATION, FeeLevel.Normal) as Quote.Ready
        coEvery { adapter.sweepAll(any(), any()) } throws MoneroSweepUncertainException(sweep, IOException("daemon"))

        assertEquals(
            AssetState.Unacknowledged(listOf("tx1", "tx2"), sweepTotals),
            sender.send(quote, mockk(relaxed = true)),
        )
        coVerify(exactly = 0) { pendingRegistrar.deleteFailed(any()) }
    }

    @Test
    fun send_commitFailsMidway_pendingRowTakesFirstTxIdAndEveryIdMarked() = runTest {
        val quote = sender.quote(wallet, DESTINATION, FeeLevel.Normal) as Quote.Ready
        coEvery { adapter.sweepAll(any(), any()) } throws MoneroSweepUncertainException(sweep, IOException("daemon"))

        sender.send(quote, mockk(relaxed = true))

        coVerify { pendingRegistrar.updateTxId("draft", "tx1") }
        coVerify { locallyCreated.markCreated(wallet, "tx1") }
        coVerify { locallyCreated.markCreated(wallet, "tx2") }
    }

    @Test
    fun send_failsBeforeCommit_notSentAndPendingRowDropped() = runTest {
        val quote = sender.quote(wallet, DESTINATION, FeeLevel.Normal) as Quote.Ready
        coEvery { adapter.sweepAll(any(), any()) } throws NotBroadcastException(IllegalStateException("no outputs"))

        assertEquals(AssetState.NotSent(SkipReason.Error), sender.send(quote, mockk(relaxed = true)))
        coVerify { pendingRegistrar.deleteFailed("draft") }
    }

    private companion object {
        const val DESTINATION = "destination"
    }
}
