package cash.p.terminal.modules.emergencytransfer

import cash.p.beam.BeamAddress
import cash.p.beam.BeamSendOperation
import cash.p.beam.BeamSendQuote
import cash.p.beam.BeamSendResolution
import cash.p.beam.BeamTransactionStatus
import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.adapters.BeamAdapter
import cash.p.terminal.core.managers.BeamNetwork
import cash.p.terminal.core.managers.BeamSendCoordinator
import cash.p.terminal.core.managers.BeamSendCoordinator.Reason
import cash.p.terminal.core.managers.BeamSessionOwner
import cash.p.terminal.wallet.AdapterState
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.entities.BalanceData
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigDecimal

@OptIn(ExperimentalCoroutinesApi::class)
class BeamEmergencySenderTest {

    private val account = testAccount("source")
    private val beam = testToken(BlockchainType.Beam, code = "beam", decimals = 8)
    private val wallet = testWallet(beam, account)
    private val session = mockk<BeamSessionOwner.Session> {
        every { accountId } returns account.id
        every { network } returns BeamNetwork.Mainnet
        every { receiveAddress } returns mockk<BeamAddress> { every { token } returns OWN_ADDRESS }
    }
    private val owner = mockk<BeamSessionOwner> { every { current } returns session }
    private val adapter = mockk<BeamAdapter>(relaxed = true) {
        every { accountId } returns account.id
        every { balanceState } returns AdapterState.Synced
        every { balanceData } returns BalanceData(BigDecimal("2"))
        coEvery { withCriticalOperation<BeamSendCoordinator.Outcome>(any()) } coAnswers {
            firstArg<suspend () -> BeamSendCoordinator.Outcome>().invoke()
        }
    }
    private val quoteValue = mockk<BeamSendQuote> {
        every { amount } returns 199_000_000
        every { fee } returns 1_000_000
        every { remainder } returns 0
    }
    private val coordinator = mockk<BeamSendCoordinator> {
        coEvery { quote(session, any()) } answers { BeamSendCoordinator.Quote(session, secondArg(), quoteValue) }
    }
    private val adapterManager = mockk<IAdapterManager>(relaxed = true) {
        every { getAdapterForWallet<BeamAdapter>(wallet) } returns adapter
    }
    private val sender = BeamEmergencySender(
        adapterManager = adapterManager,
        owner = owner,
        coordinator = coordinator,
        offlineModeManager = mockk(relaxed = true),
        dispatcherProvider = TestDispatcherProvider(UnconfinedTestDispatcher(), TestScope()),
    )

    @Test
    fun quote_max_amountAndFeeOfSessionQuote() = runTest {
        val quote = sender.quote(wallet, DESTINATION, FeeLevel.High) as Quote.Ready

        assertEquals(BigDecimal("1.99000000"), quote.amount)
        assertEquals(BigDecimal("0.01000000"), quote.fee)
    }

    @Test
    fun quote_runningSessionAddress_estimatesLikeAnyRecipient() = runTest {
        val quote = sender.quote(wallet, OWN_ADDRESS, FeeLevel.High) as Quote.Ready

        assertEquals(BigDecimal("0.01000000"), quote.fee)
    }

    @Test
    fun quote_maxLeavesShieldedInputsBehind_remainderKeptAsLocked() = runTest {
        every { quoteValue.remainder } returns 100_000_000

        val quote = sender.quote(wallet, DESTINATION, FeeLevel.High) as Quote.Ready

        assertEquals(0, BigDecimal.ONE.compareTo(quote.lockedAmount))
    }

    @Test
    fun quote_maxRefusedWithOnlyMaturingCoins_locked() = runTest {
        every { adapter.balanceData } returns BalanceData(BigDecimal.ZERO, timeLocked = BigDecimal("3"))
        coEvery { coordinator.quote(session, any()) } throws BeamSendCoordinator.SendException(Reason.InsufficientFunds)

        assertEquals(AssetState.Skipped(SkipReason.Locked), sender.quote(wallet, DESTINATION, FeeLevel.High))
    }

    @Test
    fun quote_maxRefusedWithDustOnly_belowFee() = runTest {
        every { adapter.balanceData } returns BalanceData(BigDecimal("0.00001"))
        coEvery { coordinator.quote(session, any()) } throws BeamSendCoordinator.SendException(Reason.InsufficientFunds)

        assertEquals(AssetState.Skipped(SkipReason.BelowFee), sender.quote(wallet, DESTINATION, FeeLevel.High))
    }

    @Test
    fun send_quoteToRunningSessionAddress_notSentAndNeverConfirmed() = runTest {
        val estimate = sender.quote(wallet, OWN_ADDRESS, FeeLevel.High) as Quote.Ready

        assertEquals(AssetState.NotSent(SkipReason.SameAddress), sender.send(estimate, mockk(relaxed = true)))
        coVerify(exactly = 0) { coordinator.confirmQuote(any()) }
    }

    @Test
    fun send_submitted_unacknowledgedWithTransactionId() = runTest {
        val quote = sender.quote(wallet, DESTINATION, FeeLevel.High) as Quote.Ready
        recorded(BeamSendResolution.Submitted(TX_ID))

        assertEquals(AssetState.Unacknowledged(listOf(TX_ID)), sender.send(quote, mockk(relaxed = true)))
    }

    @Test
    fun send_completed_sent() = runTest {
        val quote = sender.quote(wallet, DESTINATION, FeeLevel.High) as Quote.Ready
        recorded(BeamSendResolution.Terminal(TX_ID, BeamTransactionStatus.Completed))

        assertEquals(AssetState.Sent(listOf(TX_ID)), sender.send(quote, mockk(relaxed = true)))
    }

    @Test
    fun send_quoteChangedBeforeConfirm_notSent() = runTest {
        val quote = sender.quote(wallet, DESTINATION, FeeLevel.High) as Quote.Ready
        coEvery { coordinator.confirmQuote(any()) } throws BeamSendCoordinator.SendException(Reason.QuoteChanged)

        assertEquals(SkipReason.Error, (sender.send(quote, mockk(relaxed = true)) as AssetState.NotSent).reason)
    }

    @Test
    fun send_externalFailure_unacknowledged() = runTest {
        val quote = sender.quote(wallet, DESTINATION, FeeLevel.High) as Quote.Ready
        coEvery { coordinator.confirmQuote(any()) } throws BeamSendCoordinator.SendException(Reason.ExternalFailure)

        assertEquals(AssetState.Unacknowledged(emptyList()), sender.send(quote, mockk(relaxed = true)))
    }

    private fun recorded(resolution: BeamSendResolution) {
        val operation = mockk<BeamSendOperation> { every { this@mockk.resolution } returns resolution }
        coEvery { coordinator.confirmQuote(any()) } returns BeamSendCoordinator.Outcome.Recorded(operation)
    }

    private companion object {
        const val OWN_ADDRESS = "own-beam-address"
        const val DESTINATION = "destination-beam-address"
        const val TX_ID = "0123456789abcdef0123456789abcdef"
    }
}
