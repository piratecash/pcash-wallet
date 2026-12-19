package cash.p.terminal.modules.emergencytransfer

import cash.p.terminal.core.INativeBalanceProvider
import cash.p.terminal.wallet.entities.BalanceData
import cash.p.terminal.wallet.tokenQueryId
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigDecimal

internal class EmergencyTransferEngineBudgetTest : EmergencyTransferEngineTestBase() {

    @Test
    fun start_tokenAndNative_sendsTokenFirstAndCapsNativeByTokenFee() = runTest(dispatcher) {
        nativeBalance(ethWallet, "1.01")
        quote(usdtWallet, amount = "100", fee = "0.05")
        // The adapter has not seen the token fee yet: its max still counts the coins the token send paid.
        quote(ethWallet, amount = "1.0", fee = "0.01")
        val sent = mutableListOf<Quote.Ready>()
        coEvery { sender.send(capture(sent), any()) } returns AssetState.Sent(listOf("hash"))

        engine().start(plan(planned(ethWallet), planned(usdtWallet))).join()

        assertEquals(listOf(usdt, eth), sent.map { it.wallet.token })
        assertEquals(0, BigDecimal("0.95").compareTo(sent[1].amount))
    }

    @Test
    fun start_tokenNotSent_nativeStillSentWithFullBudget() = runTest(dispatcher) {
        nativeBalance(ethWallet, "1.01")
        quote(usdtWallet, amount = "100", fee = "0.05")
        quote(ethWallet, amount = "1.0", fee = "0.01")
        val sent = mutableListOf<Quote.Ready>()
        coEvery { sender.send(capture(sent), any()) } coAnswers {
            if (firstArg<Quote.Ready>().wallet == usdtWallet) {
                AssetState.NotSent(SkipReason.Error, "rejected")
            } else {
                AssetState.Sent(listOf("hash"))
            }
        }

        val engine = engine()
        engine.start(plan(planned(ethWallet), planned(usdtWallet))).join()

        assertEquals(AssetState.NotSent(SkipReason.Error, "rejected"), engine.stateOf(usdtWallet))
        assertEquals(AssetState.Sent(listOf("hash")), engine.stateOf(ethWallet))
        assertEquals(0, BigDecimal("1.0").compareTo(sent[1].amount))
    }

    @Test
    fun start_tokenCostAboveNativeEstimateDebitUnseen_tokenSentNativeNotSentBelowFee() = runTest(dispatcher) {
        nativeBalance(ethWallet, "0.01")
        // The token's own quote admits it; the estimate only caps the native coin sent after it.
        quote(usdtWallet, amount = "100", fee = "0.05")
        quote(ethWallet, amount = "0.005", fee = "0.005")
        coEvery { sender.send(any(), any()) } returns AssetState.Sent(listOf("hash"))

        val engine = engine()
        engine.start(plan(planned(ethWallet), planned(usdtWallet))).join()

        assertEquals(AssetState.Sent(listOf("hash")), engine.stateOf(usdtWallet))
        assertEquals(AssetState.NotSent(SkipReason.BelowFee), engine.stateOf(ethWallet))
        coVerify(exactly = 0) { sender.send(match { it.wallet == ethWallet }, any()) }
    }

    @Test
    fun start_solDisabledTwoSplToExistingAccounts_sendsBothTokens() = runTest(dispatcher) {
        val splWallet = testWallet(spl, source)
        val secondSplWallet = testWallet(secondSpl, source)
        var solBalance = BigDecimal("0.0035")
        val solView = mockk<INativeBalanceProvider> {
            every { nativeBalanceData } answers { BalanceData(solBalance) }
            every { nativeBalanceUpdatedFlow } returns flowOf(Unit)
        }
        every { adapterManager.getAdapterForWallet<INativeBalanceProvider>(any()) } returns solView
        // Each estimate counts a token account rent the recipient does not need: each send pays only the fee.
        quote(splWallet, amount = "50", fee = "0.00219428")
        quote(secondSplWallet, amount = "20", fee = "0.00219428")
        val sent = mutableListOf<Quote.Ready>()
        coEvery { sender.send(capture(sent), any()) } coAnswers {
            solBalance -= BigDecimal("0.000155")
            AssetState.Sent(listOf("hash"))
        }

        engine().start(plan(planned(splWallet), planned(secondSplWallet))).join()

        assertEquals(listOf(splWallet, secondSplWallet), sent.map { it.wallet })
    }

    @Test
    fun start_splToExistingTokenAccountThenBalanceRefreshed_solSentAtAdapterMax() = runTest(dispatcher) {
        val splWallet = testWallet(spl, source)
        val solWallet = testWallet(sol, source)
        var solBalance = BigDecimal("1")
        every { adapterManager.getBalanceAdapterForWallet(solWallet) } returns mockk {
            every { balanceData } answers { BalanceData(solBalance) }
            every { balanceUpdatedFlow } returns flowOf(Unit)
        }
        // The estimate counts the recipient's token account rent; the account exists, so only the fee is spent.
        quote(splWallet, amount = "50", fee = "0.00219428")
        quote(solWallet, amount = "0.99869", fee = "0.000005")
        val sent = mutableListOf<Quote.Ready>()
        coEvery { sender.send(capture(sent), any()) } coAnswers {
            if (firstArg<Quote.Ready>().wallet == splWallet) solBalance = BigDecimal("0.999995")
            AssetState.Sent(listOf("hash"))
        }

        engine().start(plan(planned(solWallet), planned(splWallet))).join()

        assertEquals(0, BigDecimal("0.99869").compareTo(sent.single { it.wallet == solWallet }.amount))
    }

    @Test
    fun start_twoSplBalanceShowsOnlyFirst_solCappedByTokenCosts() = runTest(dispatcher) {
        val splWallet = testWallet(spl, source)
        val secondSplWallet = testWallet(secondSpl, source)
        val solWallet = testWallet(sol, source)
        var solBalance = BigDecimal("1")
        every { adapterManager.getBalanceAdapterForWallet(solWallet) } returns mockk {
            every { balanceData } answers { BalanceData(solBalance) }
            every { balanceUpdatedFlow } returns flowOf(Unit)
        }
        quote(splWallet, amount = "50", fee = "0.00219428")
        quote(secondSplWallet, amount = "20", fee = "0.00219428")
        quote(solWallet, amount = "0.99869", fee = "0.000005")
        val sent = mutableListOf<Quote.Ready>()
        // The first token's debit shows at once; the second one's refresh never comes.
        coEvery { sender.send(capture(sent), any()) } coAnswers {
            if (firstArg<Quote.Ready>().wallet == splWallet) solBalance = BigDecimal("0.999845")
            AssetState.Sent(listOf("hash"))
        }

        engine().start(plan(planned(solWallet), planned(splWallet), planned(secondSplWallet))).join()

        // The first token's refresh is the balance from then on; the second token's cost stays an estimate.
        val expected = BigDecimal("0.999845") - BigDecimal("0.00219428") - BigDecimal("0.000005")
        assertEquals(0, expected.compareTo(sent.single { it.wallet == solWallet }.amount))
    }

    @Test
    fun start_twoSplToExistingTokenAccountsBothRefreshed_sendsBothTokensThenSol() = runTest(dispatcher) {
        val splWallet = testWallet(spl, source)
        val secondSplWallet = testWallet(secondSpl, source)
        val solWallet = testWallet(sol, source)
        var solBalance = BigDecimal("0.0035")
        every { adapterManager.getBalanceAdapterForWallet(solWallet) } returns mockk {
            every { balanceData } answers { BalanceData(solBalance) }
            every { balanceUpdatedFlow } returns flowOf(Unit)
        }
        // Each estimate counts a token account rent the recipient does not need: each send pays only the fee.
        quote(splWallet, amount = "50", fee = "0.00219428")
        quote(secondSplWallet, amount = "20", fee = "0.00219428")
        quote(solWallet, amount = "0.00318", fee = "0.000005")
        val sent = mutableListOf<Quote.Ready>()
        coEvery { sender.send(capture(sent), any()) } coAnswers {
            if (firstArg<Quote.Ready>().wallet != solWallet) solBalance -= BigDecimal("0.000155")
            AssetState.Sent(listOf("hash"))
        }

        engine().start(plan(planned(solWallet), planned(splWallet), planned(secondSplWallet))).join()

        assertEquals(listOf(splWallet, secondSplWallet, solWallet), sent.map { it.wallet })
        assertEquals(0, BigDecimal("0.00318").compareTo(sent.last().amount))
    }

    @Test
    fun start_nativeCappedAtSendTime_stateCarriesTheSentAmount() = runTest(dispatcher) {
        nativeBalance(ethWallet, "1.01")
        quote(usdtWallet, amount = "100", fee = "0.05")
        quote(ethWallet, amount = "1.0", fee = "0.01")
        coEvery { sender.send(any(), any()) } returns AssetState.Sent(listOf("hash"))

        val engine = engine()
        engine.start(plan(planned(ethWallet), planned(usdtWallet))).join()

        assertEquals(0, BigDecimal("0.95").compareTo(engine.state.value.amounts[ethWallet.tokenQueryId]))
    }

    @Test
    fun start_tonV4R2AndW5WithW5Jetton_w5NativeNotCappedByV4R2Balance() = runTest(dispatcher) {
        val v4Wallet = testWallet(tonV4, source)
        val w5Wallet = testWallet(tonW5, source)
        val jettonWallet = testWallet(jettonW5, source)
        nativeBalance(v4Wallet, "1")
        nativeBalance(w5Wallet, "10")
        quote(v4Wallet, amount = "0.99", fee = "0.01")
        quote(w5Wallet, amount = "9.89", fee = "0.01")
        quote(jettonWallet, amount = "50", fee = "0.1")
        val sent = mutableListOf<Quote.Ready>()
        coEvery { sender.send(capture(sent), any()) } returns AssetState.Sent(emptyList())

        engine().start(plan(planned(v4Wallet), planned(w5Wallet), planned(jettonWallet))).join()

        assertEquals(0, BigDecimal("9.89").compareTo(sent.single { it.wallet == w5Wallet }.amount))
        assertEquals(0, BigDecimal("0.99").compareTo(sent.single { it.wallet == v4Wallet }.amount))
    }
}
