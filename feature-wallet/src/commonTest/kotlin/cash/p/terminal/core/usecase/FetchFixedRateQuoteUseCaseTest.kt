package cash.p.terminal.core.usecase

import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.modules.multiswap.ISwapQuote
import cash.p.terminal.modules.multiswap.SwapAmountAccuracy
import cash.p.terminal.modules.multiswap.SwapAmountDirection
import cash.p.terminal.modules.multiswap.SwapAmountOutOfRange
import cash.p.terminal.modules.multiswap.SwapExecutionMode
import cash.p.terminal.modules.multiswap.SwapFixedRateUnavailable
import cash.p.terminal.modules.multiswap.SwapRouteNotFound
import cash.p.terminal.modules.multiswap.providers.IFixedRateSwapProvider
import cash.p.terminal.modules.multiswap.providers.nativeTestToken
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import kotlin.test.assertFailsWith

class FetchFixedRateQuoteUseCaseTest {
    private val btc = nativeTestToken(BlockchainType.Bitcoin, "BTC")
    private val ltc = nativeTestToken(BlockchainType.Litecoin, "LTC")

    @Test
    fun invoke_amountIn_asksExactIn() = runTest {
        val provider = provider(exactOut = true)

        val quote = useCase()(provider, btc, ltc, BigDecimal.TEN, SwapAmountDirection.In)

        assertEquals(SwapExecutionMode.ExactIn, quote.executionMode)
        coVerify(exactly = 1) { provider.fetchFixedRateQuote(btc, ltc, BigDecimal.TEN, SwapExecutionMode.ExactIn) }
    }

    @Test
    fun invoke_amountOutWithNativeSupport_asksExactOutOnce() = runTest {
        val provider = provider(exactOut = true)

        val quote = useCase()(provider, btc, ltc, BigDecimal.TEN, SwapAmountDirection.Out)

        assertEquals(SwapExecutionMode.NativeExactOut, quote.executionMode)
        assertEquals(SwapAmountAccuracy.Exact, quote.amountOutAccuracy)
        coVerify(exactly = 1) { provider.fetchFixedRateQuote(any(), any(), any(), any()) }
    }

    @Test
    fun invoke_amountOutWithoutNativeSupport_searchesWithFixedExactInQuotes() = runTest {
        val provider = provider(exactOut = false)

        val quote = useCase()(provider, btc, ltc, BigDecimal.TEN, SwapAmountDirection.Out)

        assertEquals(SwapExecutionMode.ExactIn, quote.executionMode)
        assertEquals(SwapAmountAccuracy.Estimated, quote.amountOutAccuracy)
        assertTrue(quote.amountOut >= BigDecimal.TEN)
        coVerify(exactly = 0) { provider.fetchQuote(any(), any(), any(), any()) }
        coVerify(exactly = 0) { provider.fetchFixedRateQuote(any(), any(), any(), SwapExecutionMode.NativeExactOut) }
    }

    @Test
    fun invoke_searchHitsLimit_throwsTheLimit() = runTest {
        val provider = provider(exactOut = false)
        coEvery { provider.fetchFixedRateQuote(any(), any(), any(), any()) } throws SwapAmountOutOfRange(BigDecimal.ONE)

        val error = assertFailsWith<SwapAmountOutOfRange> {
            useCase()(provider, btc, ltc, BigDecimal.TEN, SwapAmountDirection.Out)
        }

        assertEquals(BigDecimal.ONE, error.maxValue)
    }

    @Test
    fun invoke_pairWithoutFixedRate_throwsUnavailable() = runTest {
        val provider = provider(exactOut = true)
        coEvery { provider.fetchFixedRateQuote(any(), any(), any(), any()) } throws SwapFixedRateUnavailable()

        assertFailsWith<SwapFixedRateUnavailable> {
            useCase()(provider, btc, ltc, BigDecimal.TEN, SwapAmountDirection.In)
        }
    }

    @Test
    fun invoke_providerHangs_throwsRouteNotFoundAfterTimeout() = runTest {
        val provider = provider(exactOut = true)
        coEvery { provider.fetchFixedRateQuote(any(), any(), any(), any()) } coAnswers { awaitCancellation() }

        assertFailsWith<SwapRouteNotFound> {
            useCase()(provider, btc, ltc, BigDecimal.TEN, SwapAmountDirection.In)
        }
        assertEquals(5_000L, testScheduler.currentTime)
    }

    private fun TestScope.useCase(): FetchFixedRateQuoteUseCase {
        val dispatcher = StandardTestDispatcher(testScheduler)
        return FetchFixedRateQuoteUseCase(
            IterativeExactOutSearch(
                assetFiatRateService = mockk { every { rate(any(), any()) } returns null },
                currencyManager = mockk(relaxed = true),
                dispatcherProvider = TestDispatcherProvider(dispatcher, CoroutineScope(dispatcher)),
            )
        )
    }

    private fun provider(exactOut: Boolean): IFixedRateSwapProvider = mockk(relaxed = true) {
        every { id } returns "fixed"
        every { fixedRateExactOut } returns exactOut
        coEvery { fetchFixedRateQuote(any(), any(), any(), any()) } coAnswers {
            val amount = thirdArg<BigDecimal>()
            mockk<ISwapQuote>(relaxed = true) {
                every { amountIn } returns amount
                every { amountOut } returns amount
            }
        }
    }
}
