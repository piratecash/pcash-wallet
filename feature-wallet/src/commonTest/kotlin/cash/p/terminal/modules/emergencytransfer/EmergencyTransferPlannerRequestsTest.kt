package cash.p.terminal.modules.emergencytransfer

import cash.p.terminal.wallet.AdapterState
import cash.p.terminal.wallet.Wallet
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.coEvery
import io.mockk.every
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

internal class EmergencyTransferPlannerRequestsTest : EmergencyTransferPlannerTestBase() {
    @Test
    fun plan_slowQuote_marksNotRespondingThenUsesItsAnswer() = runTest(dispatcher) {
        balance("1", AdapterState.Synced)
        var calls = 0
        coEvery { sender.quote(any(), any(), any(), any()) } coAnswers {
            if (calls++ == 0) delay(1.minutes)
            readyQuote()
        }

        val emissions = planner().plan(source, destination, FeeLevel.Normal).toList()

        assertEquals(mapOf(btcWallet to false), emissions.first().quoting)
        assertTrue(emissions.any { it.quoting == mapOf(btcWallet to true) })
        assertTrue(emissions.last().assets.single().state is AssetState.Planned)
        assertEquals(1, calls)
    }

    @Test
    fun plan_quoteFailed_asksAgain() = runTest(dispatcher) {
        balance("1", AdapterState.Synced)
        var calls = 0
        coEvery { sender.quote(any(), any(), any(), any()) } coAnswers {
            if (calls++ == 0) error("rate limited")
            readyQuote()
        }

        val asset = planner().planAll(source, destination, FeeLevel.Normal).single()

        assertTrue(asset.state is AssetState.Planned)
        assertEquals(2, calls)
    }

    @Test
    fun plan_manyWalletsOnOneNetwork_quotesAtMostTwoAtOnce() = runTest(dispatcher) {
        val wallets = (1..4).map { testWallet(testToken(BlockchainType.Bitcoin, code = "BTC$it"), source) }
        every { walletManager.activeWallets } returns wallets
        every { adapterManager.getBalanceAdapterForWallet(any()) } returns null
        var running = 0
        var peak = 0
        coEvery { sender.quote(any(), any(), any(), any()) } coAnswers {
            peak = maxOf(peak, ++running)
            delay(1.seconds)
            running--
            AssetState.Skipped(SkipReason.BelowFee)
        }

        planner().planAll(source, destination, FeeLevel.Normal)

        assertEquals(2, peak)
    }

    @Test
    fun plan_replacedWhileItsRequestsBlock_endsAtOnceAndStaysWithinTheNetworkLimit() = runTest(dispatcher) {
        val wallets = (1..4).map { testWallet(testToken(BlockchainType.Bitcoin, code = "BTC$it"), source) }
        every { walletManager.activeWallets } returns wallets
        every { adapterManager.getBalanceAdapterForWallet(any()) } returns null
        var running = 0
        var peak = 0
        coEvery { sender.quote(any(), any(), any(), any()) } coAnswers {
            peak = maxOf(peak, ++running)
            withContext(NonCancellable) { delay(1.minutes) }
            running--
            AssetState.Skipped(SkipReason.BelowFee)
        }
        val planner = planner()

        planner.plan(source, destination, FeeLevel.Normal).first()
        val endedAt = testScheduler.currentTime
        planner.planAll(source, destination, FeeLevel.Normal)

        assertTrue(endedAt < 1.minutes.inWholeMilliseconds)
        assertEquals(2, peak)
    }

    @Test
    fun plan_replacedWhileAnUnchangedWalletIsAsked_takesItsRequestOver() = runTest(dispatcher) {
        val calls = replaceWhileAsking(stillAsked = setOf(btcWallet))

        assertEquals(1, calls)
    }

    @Test
    fun plan_replacedWhileAChangedWalletIsAsked_asksItAnew() = runTest(dispatcher) {
        val calls = replaceWhileAsking(stillAsked = emptySet())

        assertEquals(2, calls)
    }

    @Test
    fun plan_leftWhileAsking_dropsTheRequestAfterTheTakeoverWindow() = runTest(dispatcher) {
        balance("1", AdapterState.Synced)
        var dropped = false
        coEvery { sender.quote(any(), any(), any(), any()) } coAnswers {
            try {
                awaitCancellation()
            } finally {
                dropped = true
            }
        }
        val left = launch { planner().plan(source, destination, FeeLevel.Normal).collect {} }
        runCurrent()
        left.cancel()

        advanceTimeBy(4.seconds)
        val droppedEarly = dropped
        advanceTimeBy(2.seconds)

        assertFalse(droppedEarly)
        assertTrue(dropped)
    }

    @Test
    fun quote_whilePlanRequestsBlock_waitsForTheNetworkSlot() = runTest(dispatcher) {
        val wallets = (1..2).map { testWallet(testToken(BlockchainType.Bitcoin, code = "BTC$it"), source) }
        every { walletManager.activeWallets } returns wallets
        every { adapterManager.getBalanceAdapterForWallet(any()) } returns null
        var running = 0
        var peak = 0
        coEvery { sender.quote(any(), any(), any(), any()) } coAnswers {
            peak = maxOf(peak, ++running)
            withContext(NonCancellable) { delay(1.minutes) }
            running--
            AssetState.Skipped(SkipReason.BelowFee)
        }
        val planner = planner()
        planner.plan(source, destination, FeeLevel.Normal).first()

        planner.quote(btcWallet, DEST_ADDRESS, FeeLevel.Normal)

        assertEquals(2, peak)
    }

    private suspend fun TestScope.replaceWhileAsking(stillAsked: Set<Wallet>): Int {
        balance("1", AdapterState.Synced)
        val reply = CompletableDeferred<Quote>()
        var calls = 0
        coEvery { sender.quote(any(), any(), any(), any()) } coAnswers {
            calls++
            reply.await()
        }
        val planner = planner()
        val replaced = launch { planner.plan(source, destination, FeeLevel.Normal).collect {} }
        runCurrent()
        replaced.cancel()

        val next = async { planner.plan(source, destination, FeeLevel.Normal, stillAsked = stillAsked).last() }
        runCurrent()
        reply.complete(readyQuote())

        assertTrue(next.await().assets.single().state is AssetState.Planned)
        return calls
    }
}
