package cash.p.terminal.modules.emergencytransfer

import cash.p.terminal.core.ICoinManager
import cash.p.terminal.core.adapters.thorchain.ThorchainAdapter
import cash.p.terminal.core.adapters.thorchain.ThorchainSendRefusedException
import cash.p.terminal.core.adapters.thorchain.ThorchainSendResult
import cash.p.terminal.core.managers.NotBroadcastException
import cash.p.terminal.core.managers.PendingTransactionRegistrar
import cash.p.terminal.wallet.AdapterState
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.entities.BalanceData
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.thorchainkit.network.BroadcastError
import io.horizontalsystems.thorchainkit.transaction.TransactionSender.SendError
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigDecimal

class ThorchainEmergencySenderTest {

    private val account = testAccount("source")
    private val rune = testToken(BlockchainType.Thorchain, code = "RUNE", decimals = 8)
    private val tcy = testToken(BlockchainType.Thorchain, TokenType.ThorchainAsset("tcy"), "TCY", decimals = 8)
    private val runeWallet = testWallet(rune, account)
    private val tcyWallet = testWallet(tcy, account)
    private var nativeBalance = BigDecimal("10")
    private val nativeUpdates = MutableSharedFlow<Unit>()
    private val adapter = mockk<ThorchainAdapter>(relaxed = true) {
        every { balanceState } returns AdapterState.Synced
        every { balanceData } returns BalanceData(BigDecimal("30"))
        every { maxSpendableBalance } returns BigDecimal("9.98")
        every { sendFee } returns BigDecimal("0.02")
        every { nativeBalanceData } answers { BalanceData(nativeBalance) }
        every { nativeBalanceUpdatedFlow } returns nativeUpdates
    }
    private val adapterManager = mockk<IAdapterManager>(relaxed = true) {
        every { getAdapterForWallet<ThorchainAdapter>(any()) } returns adapter
        every { getBalanceAdapterForWallet(any()) } returns null
    }
    private val pendingRegistrar = mockk<PendingTransactionRegistrar>(relaxed = true) {
        coEvery { register(any()) } returns "draft"
    }
    private val sender = ThorchainEmergencySender(
        adapterManager = adapterManager,
        pendingRegistrar = pendingRegistrar,
        coinManager = mockk<ICoinManager> { every { getToken(any()) } returns rune },
    )

    @Test
    fun quote_rune_maxSpendableWithNetworkFee() = runTest {
        val quote = sender.quote(runeWallet, DESTINATION, FeeLevel.High) as Quote.Ready

        assertEquals(BigDecimal("9.98"), quote.amount)
        assertEquals(BigDecimal("0.02"), quote.fee)
    }

    @Test
    fun quote_tokenWithoutRuneForFee_notEnoughForFee() = runTest {
        nativeBalance = BigDecimal("0.01")

        assertEquals(
            AssetState.Skipped(SkipReason.NotEnoughForFee, "RUNE"),
            sender.quote(tcyWallet, DESTINATION, FeeLevel.High),
        )
    }

    @Test
    fun send_possiblyAccepted_unacknowledgedWithHash() = runTest {
        val quote = sender.quote(runeWallet, DESTINATION, FeeLevel.High) as Quote.Ready
        coEvery { adapter.sendWithStatus(any(), any()) } returns ThorchainSendResult(HASH, accepted = false)

        assertEquals(AssetState.Unacknowledged(listOf(HASH)), sender.send(quote, mockk(relaxed = true)))
    }

    @Test
    fun send_refusedByKit_notSentAndPendingRowDropped() = runTest {
        val quote = sender.quote(runeWallet, DESTINATION, FeeLevel.High) as Quote.Ready
        coEvery { adapter.sendWithStatus(any(), any()) } throws
            NotBroadcastException(ThorchainSendRefusedException(SendError.AccountNotFound()))

        assertEquals(SkipReason.Error, (sender.send(quote, mockk(relaxed = true)) as AssetState.NotSent).reason)
        coVerify { pendingRegistrar.deleteFailed("draft") }
    }

    @Test
    fun send_checkTxRefusesForFunds_notSentInsufficientFundsPendingRowDropped() = runTest {
        val quote = sender.quote(runeWallet, DESTINATION, FeeLevel.High) as Quote.Ready
        coEvery { adapter.sendWithStatus(any(), any()) } throws BroadcastError(5, "insufficient funds", "sdk")

        assertEquals(AssetState.NotSent(SkipReason.InsufficientFunds), sender.send(quote, mockk(relaxed = true)))
        coVerify { pendingRegistrar.deleteFailed("draft") }
    }

    @Test
    fun send_failedInBlockWithoutCodespace_unacknowledged() = runTest {
        val quote = sender.quote(runeWallet, DESTINATION, FeeLevel.High) as Quote.Ready
        coEvery { adapter.sendWithStatus(any(), any()) } throws BroadcastError(5, "insufficient funds")

        assertEquals(AssetState.Unacknowledged(emptyList()), sender.send(quote, mockk(relaxed = true)))
        coVerify(exactly = 0) { pendingRegistrar.deleteFailed(any()) }
    }

    @Test
    fun send_staleSequence_notSentForEngineRetryWithoutResending() = runTest {
        val quote = sender.quote(tcyWallet, DESTINATION, FeeLevel.High) as Quote.Ready
        coEvery { adapter.sendWithStatus(any(), any()) } throws
            NotBroadcastException(ThorchainSendRefusedException(SendError.SequenceConsumed())) andThen
            ThorchainSendResult(HASH, accepted = true)

        assertEquals(AssetState.NotSent(SkipReason.StaleSequence), sender.send(quote, mockk(relaxed = true)))
        coVerify(exactly = 1) { adapter.sendWithStatus(any(), any()) }
        coVerify { pendingRegistrar.deleteFailed("draft") }
    }

    @Test
    fun send_checkTxRefusesWithOtherCode_notSentAndPendingRowDropped() = runTest {
        val quote = sender.quote(runeWallet, DESTINATION, FeeLevel.High) as Quote.Ready
        coEvery { adapter.sendWithStatus(any(), any()) } throws
            BroadcastError(32, "account sequence mismatch, expected 7, got 8", "sdk")

        assertEquals(SkipReason.Error, (sender.send(quote, mockk(relaxed = true)) as AssetState.NotSent).reason)
        coVerify { pendingRegistrar.deleteFailed("draft") }
    }

    private companion object {
        const val DESTINATION = "thor1destination"
        const val HASH = "THOR-HASH"
    }
}
