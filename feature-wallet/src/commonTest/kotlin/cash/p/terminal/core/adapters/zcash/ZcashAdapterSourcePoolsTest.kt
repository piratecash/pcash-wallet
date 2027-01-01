package cash.p.terminal.core.adapters.zcash

import cash.p.terminal.core.LocalizedException
import cash.p.terminal.core.OfflineZcashSignRequest
import cash.p.terminal.core.adapters.zcash.session.ZcashOutgoing
import cash.p.terminal.core.managers.NotBroadcastException
import cash.p.terminal.core.managers.OfflineKey
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Swap_ErrorInsufficientBalance
import cash.p.terminal.wallet.entities.TokenType.AddressSpecType
import cash.p.zcash.Balance
import cash.p.zcash.BroadcastResult
import cash.p.zcash.PaymentOptions
import cash.p.zcash.PlanInput
import cash.p.zcash.Pool
import cash.p.zcash.PoolBalance
import cash.p.zcash.PoolSet
import cash.p.zcash.PreparedTransaction
import cash.p.zcash.SendSummary
import cash.p.zcash.SyncState
import cash.p.zcash.TransactionPlan
import cash.p.zcash.ZcashAddressKind
import cash.p.zcash.ZcashException
import cash.p.zcash.ZcashSdk
import cash.p.zcash.addressKind
import cash.p.zcash.deriveSpendingKey
import cash.p.zcash.transactionId
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.math.BigDecimal

/**
 * Every plan a Zcash wallet makes may spend only from the pools its address spec owns: a
 * transparent wallet never touches shielded notes, and a shortfall is refused rather than
 * topped up from another pool.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ZcashAdapterSourcePoolsTest : ZcashAdapterTestFixture() {

    /** Options of every plan the adapter asked for — they expose the source pools it restricts to. */
    private val plannedOptions = mutableListOf<PaymentOptions>()

    /** What `prepare` does instead of returning — the insufficient-funds cases fail here. */
    private var prepareFailure: (() -> Nothing)? = null

    override fun stubWallet() {
        coEvery { zcashWallet.prepare(any(), any(), any()) } coAnswers {
            plannedOptions += thirdArg<PaymentOptions>()
            prepareFailure?.invoke() ?: PREPARED
        }
        coEvery { zcashWallet.plan(any()) } returns TransactionPlan(
            height = HEIGHT,
            inputs = emptyList(),
            outputs = emptyList(),
            fee = FEE_ZAT,
            canSign = true,
            canBroadcast = true,
        )
        coEvery { zcashWallet.sign(any(), any(), any()) } returns PREPARED
        coEvery { zcashWallet.extract(any()) } returns RAW
        coEvery { zcashWallet.broadcast(any(), any<PreparedTransaction>(), any(), any()) } returns
            BroadcastResult(errorCode = 0, message = TX_ID)
    }

    @Before
    fun stubSdkKeyDerivation() {
        coEvery { ZcashSdk.deriveSpendingKey(any(), any(), any(), any()) } returns ByteArray(32)
        coEvery { ZcashSdk.transactionId(any()) } returns TX_ID
        every { ZcashSdk.addressKind(any(), any()) } returns ZcashAddressKind.TRANSPARENT
    }

    // region Spec -> pools

    @Test
    fun pools_transparentSpec_isTransparentOnly() {
        assertEquals(PoolSet.of(Pool.TRANSPARENT), AddressSpecType.Transparent.pools())
    }

    @Test
    fun pools_shieldedSpec_isSaplingOnly() {
        assertEquals(PoolSet.of(Pool.SAPLING), AddressSpecType.Shielded.pools())
    }

    @Test
    fun pools_unifiedSpec_isOrchardAndIronwood() {
        assertEquals(
            PoolSet.of(Pool.ORCHARD, Pool.IRONWOOD),
            AddressSpecType.Unified.pools(),
        )
    }

    @Test
    fun pools_postQuantumSpec_isPostQuantumOnly() {
        assertEquals(PoolSet.of(Pool.POST_QUANTUM), AddressSpecType.PostQuantum.pools())
    }

    @Test
    fun pools_noSpec_isSaplingOnly() {
        assertEquals(PoolSet.of(Pool.SAPLING), null.pools())
    }

    // endregion

    // region Pool-restricted planning

    // Each site gets a different spec on purpose: a hardcoded pool set would pass at most one.
    // Shielding is the exception — it always spends transparent funds, whatever the spec.

    @Test
    fun fee_transparentSpec_plansFromTransparentPoolOnly() = runTest(dispatcher) {
        startAdapter(AddressSpecType.Transparent)
        emitSessionSyncState(SyncState.Synced)
        advanceUntilIdle()
        emitSessionBalance(poolBalance(Pool.TRANSPARENT to Balance(available = 100_000_000)))
        advanceUntilIdle()

        val options = plannedOptions.single()
        assertEquals(PoolSet.of(Pool.TRANSPARENT), options.sourcePools)
        assertTrue("the fee probe spends the whole balance", options.recipientPaysFee)
    }

    @Test
    fun send_shieldedSpec_plansFromSaplingPoolOnly() = runTest(dispatcher) {
        startAdapter(AddressSpecType.Shielded)

        adapter.send(AMOUNT, RECIPIENT, memo = "")

        assertEquals(PoolSet.of(Pool.SAPLING), plannedOptions.single().sourcePools)
    }

    @Test
    fun signOffline_unifiedSpec_plansFromOrchardAndIronwoodPools() = runTest(dispatcher) {
        startAdapter(AddressSpecType.Unified)

        adapter.signOffline(OfflineZcashSignRequest(AMOUNT, RECIPIENT, memo = ""))

        assertEquals(
            PoolSet.of(Pool.ORCHARD, Pool.IRONWOOD),
            plannedOptions.single().sourcePools,
        )
    }

    @Test
    fun proposeShielding_shieldedSpec_stillPlansFromTheTransparentPool() = runTest(dispatcher) {
        startAdapter(AddressSpecType.Shielded)

        adapter.proposeShielding(
            ZcashAdapter.ShieldingTarget(address = SHIELDED_RECIPIENT, amount = 100_000_000L)
        )

        assertEquals(PoolSet.of(Pool.TRANSPARENT), plannedOptions.single().sourcePools)
    }

    @Test
    fun shieldingTarget_transparentSpec_targetsTheShieldableTransparentAmount() = runTest(dispatcher) {
        coEvery { zcashWallet.shieldingAmount(any(), Pool.TRANSPARENT, OWN_UNIFIED, any()) } returns 40_670
        startAdapter(AddressSpecType.Transparent)

        assertEquals(ZcashAdapter.ShieldingTarget(OWN_UNIFIED, 40_670), adapter.shieldingTarget())
    }

    @Test
    fun shieldingTarget_postQuantumSpec_targetsTheShieldablePostQuantumAmount() = runTest(dispatcher) {
        coEvery { zcashWallet.shieldingAmount(any(), Pool.POST_QUANTUM, OWN_UNIFIED, any()) } returns 380_000
        startAdapter(AddressSpecType.PostQuantum)

        assertEquals(380_000L, adapter.shieldingTarget().amount)
    }

    @Test
    fun proposeShielding_postQuantumSpec_plansFromThePostQuantumPool() = runTest(dispatcher) {
        startAdapter(AddressSpecType.PostQuantum)

        adapter.proposeShielding(ZcashAdapter.ShieldingTarget(address = SHIELDED_RECIPIENT, amount = 380_000L))

        assertEquals(PoolSet.of(Pool.POST_QUANTUM), plannedOptions.single().sourcePools)
    }

    @Test
    fun shieldingQuote_postQuantumSpec_reportsPlanFeeAndSourceCoinsWithoutPadding() = runTest(dispatcher) {
        coEvery { zcashWallet.plan(PREPARED) } returns TransactionPlan(
            height = HEIGHT,
            inputs = listOf(
                PlanInput(Pool.POST_QUANTUM, 200_000L, "ZEC"),
                PlanInput(Pool.POST_QUANTUM, 180_000L, "ZEC"),
                PlanInput(Pool.IRONWOOD, 0L, "ZEC"),
                PlanInput(Pool.IRONWOOD, 0L, "ZEC"),
            ),
            outputs = emptyList(),
            fee = 30_000L,
            canSign = true,
            canBroadcast = true,
        )
        startAdapter(AddressSpecType.PostQuantum)

        val quote = adapter.shieldingQuote(PQ_SHIELDING_TARGET)

        assertEquals(30_000L, quote.fee)
        assertEquals(2, quote.coins)
        coVerify(exactly = 0) { zcashWallet.sign(any(), any(), any()) }
    }

    @Test
    fun shield_selectionChangedAfterQuote_signsTheQuotedTransaction() = runTest(dispatcher) {
        startAdapter(AddressSpecType.PostQuantum)
        val quote = adapter.shieldingQuote(PQ_SHIELDING_TARGET)
        coEvery { zcashWallet.prepare(any(), any(), any()) } returns RESELECTED

        adapter.shield(quote)

        coVerify(exactly = 1) { zcashWallet.sign(any(), PREPARED, any()) }
        coVerify(exactly = 0) { zcashWallet.sign(any(), RESELECTED, any()) }
    }

    @Test
    fun postQuantumShieldable_postQuantumCoinsWorthShielding_isTrue() = runTest(dispatcher) {
        coEvery { zcashWallet.shieldingAmount(any(), Pool.POST_QUANTUM, any(), any()) } returns 380_000
        startAdapter(AddressSpecType.PostQuantum)

        emitMaxSpendable(postQuantumSpendable)

        assertTrue(adapter.postQuantumShieldable)
    }

    @Test
    fun postQuantumShieldable_nothingWorthShielding_isFalse() = runTest(dispatcher) {
        coEvery { zcashWallet.shieldingAmount(any(), any(), any(), any()) } returns 0
        startAdapter(AddressSpecType.PostQuantum)

        emitMaxSpendable(postQuantumSpendable)

        assertFalse(adapter.postQuantumShieldable)
    }

    @Test
    fun postQuantumShieldable_networkPaused_doesNotQuoteShielding() = runTest(dispatcher) {
        every { offlineModeManager.isNetworkPaused(OfflineKey(ACCOUNT_ID, BlockchainType.Zcash)) } returns true
        startAdapter(AddressSpecType.PostQuantum)

        emitMaxSpendable(postQuantumSpendable)

        coVerify(exactly = 0) { zcashWallet.shieldingAmount(any(), any(), any(), any()) }
    }

    @Test
    fun postQuantumShieldable_quoteFailedThenSynced_quotesAgain() = runTest(dispatcher) {
        coEvery { zcashWallet.shieldingAmount(any(), any(), any(), any()) } throws ZcashException("unreachable")
        startAdapter(AddressSpecType.PostQuantum)
        emitMaxSpendable(postQuantumSpendable)
        coEvery { zcashWallet.shieldingAmount(any(), Pool.POST_QUANTUM, any(), any()) } returns 380_000

        emitSessionSyncState(SyncState.Synced)
        advanceUntilIdle()

        assertTrue(adapter.postQuantumShieldable)
    }

    @Test
    fun balanceData_shieldingQuoteStalled_publishesEveryBalance() = runTest(dispatcher) {
        coEvery { zcashWallet.shieldingAmount(any(), any(), any(), any()) } coAnswers { awaitCancellation() }
        startAdapter(AddressSpecType.PostQuantum)

        emitPostQuantumBalance(400_000)
        assertBigDecimalEquals("0.004", adapter.balanceData.available)
        emitPostQuantumBalance(100_000)

        assertBigDecimalEquals("0.001", adapter.balanceData.available)
    }

    @Test
    fun postQuantumShieldableFlow_quoteResolvesAfterPublish_emitsTheFlag() = runTest(dispatcher) {
        val quote = CompletableDeferred<Long>()
        coEvery { zcashWallet.shieldingAmount(any(), Pool.POST_QUANTUM, any(), any()) } coAnswers { quote.await() }
        startAdapter(AddressSpecType.PostQuantum)
        emitPostQuantumBalance(400_000)
        assertFalse(adapter.postQuantumShieldableFlow.value)

        quote.complete(380_000)
        advanceUntilIdle()

        assertTrue(adapter.postQuantumShieldableFlow.value)
    }

    @Test
    fun postQuantumShieldable_quoteStuckThenNothingSpendable_isFalse() = runTest(dispatcher) {
        coEvery { zcashWallet.shieldingAmount(any(), Pool.POST_QUANTUM, any(), any()) } returns 380_000
        startAdapter(AddressSpecType.PostQuantum)
        emitPostQuantumBalance(400_000)
        val stuck = CompletableDeferred<Long>()
        coEvery { zcashWallet.shieldingAmount(any(), Pool.POST_QUANTUM, any(), any()) } coAnswers {
            withContext(NonCancellable) { stuck.await() }
        }
        emitPostQuantumBalance(390_000)

        emitPostQuantumBalance(0)

        assertFalse(adapter.postQuantumShieldable)
        stuck.complete(380_000)
        advanceUntilIdle()
        assertFalse(adapter.postQuantumShieldable)
    }

    @Test
    fun postQuantumShieldable_nothingSpendable_doesNotQuoteShielding() = runTest(dispatcher) {
        startAdapter(AddressSpecType.PostQuantum)

        emitMaxSpendable(PoolSet.of(Pool.POST_QUANTUM) to 0L)

        coVerify(exactly = 0) { zcashWallet.shieldingAmount(any(), any(), any(), any()) }
        assertFalse(adapter.postQuantumShieldable)
    }

    @Test
    fun shieldingTarget_nothingWorthShielding_reportsInsufficientBalance() = runTest(dispatcher) {
        coEvery { zcashWallet.shieldingAmount(any(), any(), any(), any()) } returns 0
        startAdapter(AddressSpecType.Transparent)

        val failure = failureOf { adapter.shieldingTarget() }

        assertEquals(
            Res.string.Swap_ErrorInsufficientBalance,
            (failure as LocalizedException).errorTextRes,
        )
    }

    @Test
    fun proposeShielding_feeAboveAmount_reportsInsufficientBalance() = runTest(dispatcher) {
        prepareFailure = { throw ZcashException("No feasible note selection found") }
        startAdapter(AddressSpecType.Transparent)

        val failure = failureOf {
            adapter.proposeShielding(ZcashAdapter.ShieldingTarget(address = SHIELDED_RECIPIENT, amount = 20_000L))
        }

        assertEquals(
            Res.string.Swap_ErrorInsufficientBalance,
            (failure.cause as LocalizedException).errorTextRes,
        )
    }

    // endregion

    // region Shortfall is refused, never topped up from another pool

    /** A TEX payment is two transactions, so the signed package goes out, never its extracted bytes. */
    @Test
    fun send_ownTransaction_broadcastsTheSignedPackageAtItsPlannedHeight() = runTest(dispatcher) {
        startAdapter(AddressSpecType.Transparent)

        adapter.send(AMOUNT, RECIPIENT, memo = "")

        coVerify(exactly = 1) {
            session.broadcastReserved(
                match { it is ZcashOutgoing.Signed && it.signedPackage == PREPARED && it.plan.height == HEIGHT },
            )
        }
        coVerify(exactly = 0) { zcashWallet.extract(any()) }
    }

    @Test
    fun send_enteredAddress_isKeptWithTheAmountItReceives() = runTest(dispatcher) {
        startAdapter(AddressSpecType.Transparent)

        adapter.send(AMOUNT, RECIPIENT, memo = "")

        coVerify(exactly = 1) {
            session.broadcastReserved(
                match { (it as? ZcashOutgoing.Signed)?.summary == SendSummary(listOf(RECIPIENT), 10_000_000L) },
            )
        }
    }

    /** Shield Funds moves the user's own money: a retry after a failure pays no one twice. */
    @Test
    fun proposeShielding_isNotKeptForResending() = runTest(dispatcher) {
        startAdapter(AddressSpecType.Transparent)

        adapter.proposeShielding(ZcashAdapter.ShieldingTarget(address = SHIELDED_RECIPIENT, amount = 100_000L))

        coVerify(exactly = 1) { session.broadcastReserved(match { it is ZcashOutgoing.Signed && it.summary == null }) }
    }

    @Test
    fun send_noFeasibleNoteSelection_reportsInsufficientBalance() = runTest(dispatcher) {
        prepareFailure = { throw ZcashException("No feasible note selection found") }
        startAdapter(AddressSpecType.Transparent)

        val failure = failureOf { adapter.send(AMOUNT, RECIPIENT, memo = "") }

        assertTrue("planning fails before the broadcast", failure is NotBroadcastException)
        assertEquals(
            Res.string.Swap_ErrorInsufficientBalance,
            (failure.cause as LocalizedException).errorTextRes,
        )
    }

    @Test
    fun send_otherPlanningFailure_keepsTheNativeMessage() = runTest(dispatcher) {
        prepareFailure = { throw ZcashException(OTHER_FAILURE) }
        startAdapter(AddressSpecType.Transparent)

        val failure = failureOf { adapter.send(AMOUNT, RECIPIENT, memo = "") }

        assertEquals(OTHER_FAILURE, failure.cause?.message)
    }

    @Test
    fun signOffline_noFeasibleNoteSelection_reportsInsufficientBalance() = runTest(dispatcher) {
        prepareFailure = { throw ZcashException("No feasible note selection found") }
        startAdapter(AddressSpecType.Unified)

        val failure = failureOf {
            adapter.signOffline(OfflineZcashSignRequest(AMOUNT, RECIPIENT, memo = ""))
        }

        assertEquals(
            Res.string.Swap_ErrorInsufficientBalance,
            (failure as LocalizedException).errorTextRes,
        )
    }

    // endregion

    // region Maximum spendable

    @Test
    fun maxSpendableBalance_beforeTheFirstSnapshot_isZero() = runTest(dispatcher) {
        startAdapter(AddressSpecType.Transparent)

        assertBigDecimalEquals("0", adapter.maxSpendableBalance)
    }

    @Test
    fun maxSpendableBalance_snapshotForOwnPools_isTheAdvertisedAmount() = runTest(dispatcher) {
        startAdapter(AddressSpecType.Transparent)

        emitMaxSpendable(
            PoolSet.of(Pool.TRANSPARENT) to 70_000_000L,
            PoolSet.of(Pool.SAPLING) to 5_000_000L,
        )

        assertBigDecimalEquals("0.7", adapter.maxSpendableBalance)
    }

    @Test
    fun maxSpendableBalance_snapshotWithoutOwnPools_isZero() = runTest(dispatcher) {
        startAdapter(AddressSpecType.Unified)

        emitMaxSpendable(PoolSet.of(Pool.TRANSPARENT) to 70_000_000L)

        assertBigDecimalEquals("0", adapter.maxSpendableBalance)
    }

    // endregion

    // region Harness

    private fun TestScope.startAdapter(spec: AddressSpecType?) {
        adapter = createAdapter(spec)
        adapter.start()
        advanceUntilIdle()
        plannedOptions.clear()
    }

    /** A maximum arrives with the balance it was computed from, as the session publishes it. */
    private fun TestScope.emitMaxSpendable(vararg maxSpendable: Pair<PoolSet, Long>) {
        emitSessionBalance(
            balance = poolBalance(Pool.TRANSPARENT to Balance(available = 100_000_000)),
            maxSpendable = maxSpendable.toMap(),
        )
        advanceUntilIdle()
    }

    private val postQuantumSpendable = PoolSet.of(Pool.POST_QUANTUM) to 400_000L

    private fun TestScope.emitPostQuantumBalance(zatoshi: Long) {
        emitSessionBalance(
            balance = poolBalance(Pool.POST_QUANTUM to Balance(available = zatoshi)),
            maxSpendable = mapOf(PoolSet.of(Pool.POST_QUANTUM) to zatoshi),
        )
        advanceUntilIdle()
    }

    private fun poolBalance(vararg pools: Pair<Pool, Balance>) = PoolBalance(pools.toMap())

    /** `assertThrows` cannot call a suspend function, so the failure is captured here. */
    private suspend fun failureOf(block: suspend () -> Unit): Throwable = try {
        block()
        throw AssertionError("Expected a failure, but the call succeeded")
    } catch (e: AssertionError) {
        throw e
    } catch (e: Throwable) {
        e
    }

    private fun assertBigDecimalEquals(expected: String, actual: BigDecimal) {
        assertEquals(BigDecimal(expected).stripTrailingZeros(), actual.stripTrailingZeros())
    }

    private companion object {
        const val HEIGHT = 3_428_200
        const val FEE_ZAT = 10_000L
        const val RECIPIENT = "t1RecipientAddress"
        const val SHIELDED_RECIPIENT = "u1ShieldedRecipient"
        const val OWN_UNIFIED = "u1test"
        const val OTHER_FAILURE = "Wallet database is locked"
        val AMOUNT: BigDecimal = BigDecimal("0.1")
        val RAW = byteArrayOf(1, 2, 3, 4)
        val PREPARED = PreparedTransaction(byteArrayOf(9, 9, 9, 9))
        val RESELECTED = PreparedTransaction(byteArrayOf(5))
        val PQ_SHIELDING_TARGET = ZcashAdapter.ShieldingTarget(address = SHIELDED_RECIPIENT, amount = 380_000L)
        const val TX_ID =
            "b7c4a1f0d3e2b5a698877665544332211ffeeddccbbaa99887766554433221100"
    }

    // endregion
}
