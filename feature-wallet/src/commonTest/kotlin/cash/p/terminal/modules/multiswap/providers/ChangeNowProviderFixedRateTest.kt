package cash.p.terminal.modules.multiswap.providers

import cash.p.terminal.modules.multiswap.ISwapFinalQuote
import cash.p.terminal.modules.multiswap.SwapAmountOutOfRange
import cash.p.terminal.modules.multiswap.SwapDepositTooSmall
import cash.p.terminal.modules.multiswap.SwapExecutionMode
import cash.p.terminal.modules.multiswap.SwapFixedRateUnavailable
import cash.p.terminal.modules.multiswap.sendtransaction.SendTransactionData
import cash.p.terminal.network.changenow.data.entity.BackendChangeNowResponseError
import cash.p.terminal.network.changenow.domain.entity.FixedRateOrder
import cash.p.terminal.network.changenow.domain.entity.FixedRateOrderRequest
import cash.p.terminal.network.changenow.domain.entity.FixedRateQuote
import cash.p.terminal.network.changenow.domain.entity.FixedRateRange
import cash.p.terminal.network.changenow.domain.repository.ChangeNowRepository
import cash.p.terminal.network.pirate.domain.useCase.GetChangeNowAssociatedCoinTickerUseCase
import cash.p.terminal.network.swaprepository.SwapProvider
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.useCases.WalletUseCase
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.math.BigDecimal
import kotlin.test.assertFailsWith
import kotlin.time.Clock
import kotlin.time.Instant

class ChangeNowProviderFixedRateTest {
    private val btc = nativeTestToken(BlockchainType.Bitcoin, "BTC")
    private val xlm = nativeTestToken(BlockchainType.Stellar, "XLM")
    private val repository = mockk<ChangeNowRepository>()
    private val walletUseCase = mockk<WalletUseCase>(relaxed = true)
    private val tickers = mockk<GetChangeNowAssociatedCoinTickerUseCase>()
    private val accountManager = mockk<IAccountManager>(relaxed = true) {
        every { activeAccount } returns buildTestAccount("acc-1")
    }
    private var now = 1_000_000L
    private var orders = 0

    private val provider = ChangeNowProvider(
        walletUseCase = walletUseCase,
        changeNowRepository = repository,
        getChangeNowAssociatedCoinTickerUseCase = tickers,
        accountManager = accountManager,
        providerSupport = buildOffChainSwapProviderSupport(
            walletUseCase = walletUseCase,
            accountManager = accountManager,
            storage = mockk(relaxed = true),
            marketKit = mockk(relaxed = true),
        ),
    ).apply {
        fixedRateOrders.clock = object : Clock {
            override fun now() = Instant.fromEpochMilliseconds(now)
        }
    }

    @Before
    fun setUp() {
        coEvery { tickers(any(), any()) } answers { if (firstArg<String>() == "btc") "btc" else "xlm" }
        rateIs("2.5")
        orderIs { order(it.amount, BigDecimal("2.5")) }
    }

    @Test
    fun fetchFixedRateQuote_exactIn_returnsFixedOutput() = runTest {
        val quote = provider.fetchFixedRateQuote(btc, xlm, BigDecimal.ONE, SwapExecutionMode.ExactIn)

        assertEquals(BigDecimal.ONE, quote.amountIn)
        assertEquals(BigDecimal("2.5"), quote.amountOut)
        assertTrue(quote.fixedRate)
        coVerify { repository.getFixedRateQuote("btc", "xlm", BigDecimal.ONE, false) }
    }

    @Test
    fun fetchFixedRateQuote_exactOut_roundsDepositUp() = runTest {
        rateIs("0.1234567801")

        val quote = provider.fetchFixedRateQuote(btc, xlm, BigDecimal.TEN, SwapExecutionMode.NativeExactOut)

        assertEquals(BigDecimal("0.12345679"), quote.amountIn)
        assertEquals(BigDecimal.TEN, quote.amountOut)
        coVerify { repository.getFixedRateQuote("btc", "xlm", BigDecimal.TEN, true) }
    }

    @Test
    fun fetchFixedRateQuote_pairWithoutFixedRate_throwsUnavailable() = runTest {
        rateFails(BackendChangeNowResponseError.NOT_VALID_FIXED_RATE_PAIR)

        assertFailsWith<SwapFixedRateUnavailable> { quoteExactIn() }
        coVerify(exactly = 0) { repository.getFixedRateRange(any(), any()) }
    }

    @Test
    fun fetchFixedRateQuote_outOfRange_throwsTheLimitThatWasCrossed() = runTest {
        rateFails(BackendChangeNowResponseError.OUT_OF_RANGE)

        coEvery { repository.getFixedRateRange("btc", "xlm") } returns FixedRateRange(BigDecimal("2"), null)
        assertEquals(BigDecimal("2"), assertFailsWith<SwapDepositTooSmall> { quoteExactIn() }.minValue)

        coEvery { repository.getFixedRateRange("btc", "xlm") } returns
            FixedRateRange(BigDecimal("0.1"), BigDecimal("0.5"))
        assertEquals(BigDecimal("0.5"), assertFailsWith<SwapAmountOutOfRange> { quoteExactIn() }.maxValue)
    }

    @Test
    fun fetchFixedRateQuote_exactOutOutOfRange_hasNoValueOfAnotherToken() = runTest {
        rateFails(BackendChangeNowResponseError.OUT_OF_RANGE)

        val error = assertFailsWith<SwapAmountOutOfRange> {
            provider.fetchFixedRateQuote(btc, xlm, BigDecimal.ONE, SwapExecutionMode.NativeExactOut)
        }

        assertNull(error.maxValue)
    }

    @Test
    fun fetchFixedRateFinalQuote_exactIn_returnsOrderTermsAsGuarantee() = runTest {
        val quote = finalQuote()

        assertEquals(BigDecimal.ONE, quote.amountIn)
        assertEquals(BigDecimal("2.5"), quote.amountOut)
        assertEquals(BigDecimal("2.5"), quote.amountOutMin)
        assertEquals(now + 600_000, quote.validUntilMillis)
        assertEquals("order-1", quote.swapProviderTransaction?.transactionId)
        assertEquals(true, quote.swapProviderTransaction?.fixedRate)
        assertEquals(BigDecimal.ONE, (quote.sendTransactionData as SendTransactionData.Btc).amount)
        coVerify(exactly = 0) { repository.createTransaction(any()) }
    }

    @Test
    fun fetchFixedRateFinalQuote_exactOut_sendsDepositRoundedUp() = runTest {
        rateIs("0.1234567801")
        orderIs { order(BigDecimal("0.1234567801"), it.amount) }

        val quote = finalQuote(amount = BigDecimal.TEN, mode = SwapExecutionMode.NativeExactOut)

        assertEquals(BigDecimal("0.12345679"), quote.amountIn)
        assertEquals(BigDecimal("0.12345679"), (quote.sendTransactionData as SendTransactionData.Btc).amount)
        assertEquals(BigDecimal.TEN, quote.amountOutMin)
        coVerify { repository.createFixedRateTransaction(match { it.reverse && it.amount == BigDecimal.TEN }, "rate") }
    }

    @Test
    fun fetchFixedRateFinalQuote_orderAmountsDifferFromQuote_rejectedAndNotReused() = runTest {
        orderIs { order(it.amount, BigDecimal("2.4")) }
        assertFailsWith<IllegalStateException> { finalQuote() }

        orderIs { order(BigDecimal("1.1"), BigDecimal("2.5")) }
        assertFailsWith<IllegalStateException> { finalQuote() }

        assertEquals(2, orders)
    }

    @Test
    fun fetchFixedRateFinalQuote_beforeDeadline_reusesOrderAndThenRecreatesIt() = runTest {
        val deadline = finalQuote().validUntilMillis
        now = requireNotNull(deadline) - 1_001
        assertEquals("order-1", finalQuote().swapProviderTransaction?.transactionId)

        now += 1

        assertEquals("order-2", finalQuote().swapProviderTransaction?.transactionId)
    }

    @Test
    fun fetchFixedRateFinalQuote_orderWithoutDeadline_expiresInTwoMinutes() = runTest {
        orderIs { order(it.amount, BigDecimal("2.5")).copy(validUntilMillis = null) }

        assertEquals(now + 120_000, finalQuote().validUntilMillis)
    }

    @Test
    fun fetchFixedRateFinalQuote_sameAmountOtherMode_createsOwnOrder() = runTest {
        rateIs("1")
        orderIs { order(BigDecimal.ONE, BigDecimal.ONE) }

        finalQuote(mode = SwapExecutionMode.ExactIn)
        finalQuote(mode = SwapExecutionMode.NativeExactOut)

        assertEquals(2, orders)
    }

    @Test
    fun fetchFixedRateFinalQuote_accountChanged_createsOwnOrder() = runTest {
        finalQuote()

        every { accountManager.activeAccount } returns buildTestAccount("acc-2")
        finalQuote()

        assertEquals(2, orders)
    }

    @Test
    fun onFixedRateDepositStarted_dropsOnlyThePaidOrder() = runTest {
        finalQuote()

        provider.onFixedRateDepositStarted("another")
        finalQuote()
        assertEquals(1, orders)

        provider.onFixedRateDepositStarted("order-1")
        finalQuote()
        assertEquals(2, orders)
    }

    @Test
    fun onTransactionCompleted_otherOrder_keepsFixedOrder() = runTest {
        finalQuote()

        provider.onTransactionCompleted(
            buildSwapProviderTransaction(SwapProvider.CHANGENOW, "another"),
            mockk(relaxed = true),
        )
        finalQuote()
        assertEquals(1, orders)

        provider.onTransactionCompleted(
            buildSwapProviderTransaction(SwapProvider.CHANGENOW, "order-1"),
            mockk(relaxed = true),
        )
        finalQuote()
        assertEquals(2, orders)
    }

    @Test
    fun fetchFixedRateFinalQuote_cancelledWhileOrderIsCreated_nextRequestGetsThatOrder() = runTest {
        val started = CompletableDeferred<Unit>()
        val answer = CompletableDeferred<Unit>()
        coEvery { repository.createFixedRateTransaction(any(), any()) } coAnswers {
            started.complete(Unit)
            answer.await()
            order(BigDecimal.ONE, BigDecimal("2.5"))
        }
        val cancelled = launch { finalQuote() }
        started.await()
        cancelled.cancel()
        val next = async { finalQuote() }

        answer.complete(Unit)
        cancelled.cancelAndJoin()

        assertEquals("order-1", next.await().swapProviderTransaction?.transactionId)
        coVerify(exactly = 1) { repository.createFixedRateTransaction(any(), any()) }
    }

    @Test
    fun fetchFixedRateFinalQuote_rateExpiredOnce_retriesWithFreshRate() = runTest {
        coEvery { repository.getFixedRateQuote(any(), any(), any(), any()) } returnsMany listOf(
            FixedRateQuote(BigDecimal("2.6"), "old"),
            FixedRateQuote(BigDecimal("2.5"), "fresh"),
        )
        coEvery { repository.createFixedRateTransaction(any(), "old") } throws
            BackendChangeNowResponseError(BackendChangeNowResponseError.RATE_ID_EXPIRED, null)

        assertEquals(BigDecimal("2.5"), finalQuote().amountOut)
        coVerify(exactly = 1) { repository.createFixedRateTransaction(any(), "fresh") }
    }

    @Test
    fun fetchFixedRateFinalQuote_rateAlwaysExpired_failsAfterOneRetry() = runTest {
        coEvery { repository.createFixedRateTransaction(any(), any()) } throws
            BackendChangeNowResponseError(BackendChangeNowResponseError.RATE_ID_EXPIRED, null)

        assertFailsWith<FixedRateExpired> { finalQuote() }

        coVerify(exactly = 2) { repository.createFixedRateTransaction(any(), any()) }
    }

    @Test
    fun fetchFixedRateFinalQuote_memoOnInputChainWithoutMemo_isRejected() = runTest {
        orderIs { order(it.amount, BigDecimal("2.5"), memo = "777") }

        assertFailsWith<SwapDepositMemoUnsupported> { finalQuote() }
    }

    private suspend fun quoteExactIn() =
        provider.fetchFixedRateQuote(btc, xlm, BigDecimal.ONE, SwapExecutionMode.ExactIn)

    private suspend fun finalQuote(
        amount: BigDecimal = BigDecimal.ONE,
        mode: SwapExecutionMode = SwapExecutionMode.ExactIn,
    ): ISwapFinalQuote = provider.fetchFixedRateFinalQuote(btc, xlm, amount, mode)

    private fun rateIs(amount: String) {
        coEvery { repository.getFixedRateQuote(any(), any(), any(), any()) } returns
            FixedRateQuote(BigDecimal(amount), "rate")
    }

    private fun rateFails(code: String) {
        coEvery { repository.getFixedRateQuote(any(), any(), any(), any()) } throws
            BackendChangeNowResponseError(code, null)
    }

    private fun orderIs(answer: (FixedRateOrderRequest) -> FixedRateOrder) {
        coEvery { repository.createFixedRateTransaction(any(), any()) } answers { answer(firstArg()) }
    }

    private fun order(amountIn: BigDecimal, amountOut: BigDecimal, memo: String = "") = FixedRateOrder(
        id = "order-${++orders}",
        payinAddress = "deposit",
        memo = memo,
        amountIn = amountIn,
        amountOut = amountOut,
        validUntilMillis = now + 600_000,
    )
}
