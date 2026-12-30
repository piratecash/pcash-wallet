package cash.p.terminal.modules.emergencytransfer

import cash.p.terminal.core.ICoinManager
import cash.p.terminal.core.ISendSolanaAdapter
import cash.p.terminal.core.TransactionMaybeSentException
import cash.p.terminal.core.adapters.SolanaAdapter
import cash.p.terminal.core.adapters.SplAdapter
import cash.p.terminal.core.managers.PendingTransactionRegistrar
import cash.p.terminal.network.binance.api.SolanaAccountInfo
import cash.p.terminal.network.binance.api.SolanaRpcApi
import cash.p.terminal.wallet.AdapterState
import cash.p.terminal.wallet.IAdapterManager
import cash.p.terminal.wallet.entities.BalanceData
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.solanakit.SolanaKit
import io.horizontalsystems.solanakit.models.FullTransaction
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException
import java.math.BigDecimal

class SolanaEmergencySenderTest {

    private val account = testAccount("source")
    private val sol = testToken(BlockchainType.Solana, code = "SOL", decimals = 9)
    private val usdc = testToken(BlockchainType.Solana, TokenType.Spl(MINT), "USDC", decimals = 6)
    private val solWallet = testWallet(sol, account)
    private val usdcWallet = testWallet(usdc, account)
    private val solAdapter = mockk<SolanaAdapter>(relaxed = true) {
        every { balanceState } returns AdapterState.Synced
        every { maxSpendableBalance } returns BigDecimal("0.998845")
        every { fee.value } returns BigDecimal("0.001155")
    }
    private val splAdapter = mockk<SplAdapter>(relaxed = true) {
        every { balanceState } returns AdapterState.Synced
        every { balanceData } returns BalanceData(BigDecimal("25"))
        every { nativeBalanceData } returns BalanceData(BigDecimal.ONE)
    }
    private val adapterManager = mockk<IAdapterManager>(relaxed = true) {
        every { getAdapterForWallet<ISendSolanaAdapter>(solWallet) } returns solAdapter
        every { getAdapterForWallet<ISendSolanaAdapter>(usdcWallet) } returns splAdapter
        every { getBalanceAdapterForWallet(any()) } returns null
    }
    private val pendingRegistrar = mockk<PendingTransactionRegistrar>(relaxed = true) {
        coEvery { register(any()) } returns "draft"
    }
    private val solanaRpcApi = mockk<SolanaRpcApi> { coEvery { getAccountInfo(any()) } returns null }
    private val sender = SolanaEmergencySender(
        adapterManager = adapterManager,
        pendingRegistrar = pendingRegistrar,
        coinManager = mockk<ICoinManager> { every { getToken(any()) } returns sol },
        solanaRpcApi = solanaRpcApi,
    )

    @Test
    fun quote_sol_keepsFeeAndAccountRentBack() = runTest {
        val quote = sender.quote(solWallet, DESTINATION, FeeLevel.High) as Quote.Ready

        assertEquals(BigDecimal("0.998845"), quote.amount)
        assertEquals(BigDecimal("0.001155"), quote.fee)
    }

    @Test
    fun quote_solBelowFeeAndRent_belowFee() = runTest {
        every { solAdapter.maxSpendableBalance } returns BigDecimal.ZERO

        assertEquals(AssetState.Skipped(SkipReason.BelowFee), sender.quote(solWallet, DESTINATION, FeeLevel.High))
    }

    @Test
    fun quote_splWithoutSolForFeeAndRecipientRent_notEnoughForFee() = runTest {
        every { splAdapter.nativeBalanceData } returns BalanceData(BigDecimal("0.002"))

        assertEquals(
            AssetState.Skipped(SkipReason.NotEnoughForFee, "SOL"),
            sender.quote(usdcWallet, DESTINATION, FeeLevel.High),
        )
    }

    @Test
    fun quote_spl_wholeBalanceWithFeeAndRentInSol() = runTest {
        val quote = sender.quote(usdcWallet, DESTINATION, FeeLevel.High) as Quote.Ready

        assertEquals(BigDecimal("25"), quote.amount)
        assertEquals(SplAdapter.TRANSFER_REQUIRED_BALANCE, quote.fee)
        assertEquals(sol, quote.feeToken)
    }

    @Test
    fun quote_splRecipientHasTokenAccount_needsOnlyTheFee() = runTest {
        // What is left after the first of two SPL sends from 0.00230 SOL.
        every { splAdapter.nativeBalanceData } returns BalanceData(BigDecimal("0.002145"))
        coEvery { solanaRpcApi.getAccountInfo(any()) } returns SolanaAccountInfo(executable = false)

        val quote = sender.quote(usdcWallet, DESTINATION, FeeLevel.High)

        assertEquals(quote.toString(), SolanaKit.fee, (quote as? Quote.Ready)?.nativeCost)
    }

    @Test
    fun quote_splRecipientAccountLookupFails_keepsTheRentBack() = runTest {
        coEvery { solanaRpcApi.getAccountInfo(any()) } throws IOException("rate limited")

        val quote = sender.quote(usdcWallet, DESTINATION, FeeLevel.High) as Quote.Ready

        assertEquals(SplAdapter.TRANSFER_REQUIRED_BALANCE, quote.nativeCost)
    }

    @Test
    fun send_kitReturnsTransaction_sentWithHash() = runTest {
        val quote = sender.quote(solWallet, DESTINATION, FeeLevel.High) as Quote.Ready
        coEvery { solAdapter.send(any(), any()) } returns transaction(HASH)

        assertEquals(AssetState.Sent(listOf(HASH)), sender.send(quote, mockk(relaxed = true)))
        coVerify { pendingRegistrar.updateTxId("draft", HASH) }
    }

    @Test
    fun send_kitThrowsDuringBroadcast_unacknowledgedAndPendingRowKept() = runTest {
        val quote = sender.quote(solWallet, DESTINATION, FeeLevel.High) as Quote.Ready
        coEvery { solAdapter.send(any(), any()) } throws IOException("timeout")

        assertEquals(AssetState.Unacknowledged(emptyList()), sender.send(quote, mockk(relaxed = true)))
        coVerify(exactly = 0) { pendingRegistrar.deleteFailed(any()) }
    }

    @Test
    fun send_unknownOutcome_unacknowledgedWithHashAndPendingRowKept() = runTest {
        val quote = sender.quote(usdcWallet, DESTINATION, FeeLevel.High) as Quote.Ready
        coEvery { splAdapter.send(any(), any()) } throws TransactionMaybeSentException(HASH, null, null)

        assertEquals(AssetState.Unacknowledged(listOf(HASH)), sender.send(quote, mockk(relaxed = true)))
        coVerify { pendingRegistrar.updateTxId("draft", HASH) }
        coVerify(exactly = 0) { pendingRegistrar.deleteFailed(any()) }
    }

    private fun transaction(hash: String) = mockk<FullTransaction> { every { transaction.hash } returns hash }

    private companion object {
        const val MINT = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"
        const val DESTINATION = "9WzDXwBbmkg8ZTbNMqUxvQRAyrZzDsGYdLVL9zYtAWWM"
        const val HASH = "solana-hash"
    }
}
