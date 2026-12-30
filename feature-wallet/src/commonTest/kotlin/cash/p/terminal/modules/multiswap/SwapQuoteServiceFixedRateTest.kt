package cash.p.terminal.modules.multiswap

import cash.p.terminal.core.usecase.FetchSwapQuotesUseCase
import cash.p.terminal.modules.multiswap.providers.IFixedRateSwapProvider
import cash.p.terminal.modules.multiswap.providers.IMultiSwapProvider
import cash.p.terminal.network.pirate.data.entity.CexProviderFlags
import cash.p.terminal.network.pirate.data.entity.FeatureFlags
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.entities.BlockchainType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

@OptIn(ExperimentalCoroutinesApi::class)
abstract class SwapQuoteServiceFixedRateFixture : SwapQuoteServiceTestFixture() {
    protected val fixedProvider = mockk<IFixedRateSwapProvider>(relaxed = true) {
        every { id } returns "fixed"
        every { title } returns "Fixed"
        every { isCex } returns true
    }
    protected val other = mockProvider("other").also { every { it.title } returns "Other" }
    protected val disabledIds = MutableStateFlow(emptySet<String>())
    protected val flags = MutableStateFlow(FeatureFlags())

    /** The best floating quote belongs to [fixedProvider]. */
    protected val fetch = mockk<FetchSwapQuotesUseCase>(relaxed = true) {
        coEvery { this@mockk(any(), any(), any(), any(), any(), any(), any()) } coAnswers {
            val direction = arg<SwapAmountDirection>(4)
            firstArg<List<IMultiSwapProvider>>().map {
                providerQuote(it, BigDecimal("2"), if (it.id == "fixed") BigDecimal("100") else BigDecimal("90"))
            }.sortedByBest(direction)
        }
    }

    protected fun fixedQuote(amountOut: String) = SwapProviderQuote(
        provider = fixedProvider,
        swapQuote = SwapQuoteOffChain(
            amountOut = BigDecimal(amountOut),
            priceImpact = null,
            fields = emptyList(),
            settings = emptyList(),
            tokenIn = tokenIn,
            tokenOut = tokenOut,
            amountIn = BigDecimal("2"),
            actionRequired = null,
            fixedRate = true,
        ),
    )

    protected fun fixedRateAnswers(answer: suspend () -> SwapProviderQuote) {
        coEvery { fetchFixedRateQuoteUseCase(any(), any(), any(), any(), any()) } coAnswers { answer() }
    }

    protected fun TestScope.floatingService(
        direction: SwapAmountDirection = SwapAmountDirection.In,
        routeResolver: MultiSwapRouteResolver? = null,
    ): SwapQuoteService =
        createService(listOf(fixedProvider, other), testScheduler, disabledIds, fetch, routeResolver, flags).also {
            it.enter(BigDecimal("2"), direction)
            advanceUntilIdle()
        }

    protected fun TestScope.fixedService(direction: SwapAmountDirection = SwapAmountDirection.In): SwapQuoteService =
        floatingService(direction).also {
            it.setFixedRateEnabled(true)
            advanceUntilIdle()
        }

    protected val SwapQuoteService.state get() = stateFlow.value
}

@OptIn(ExperimentalCoroutinesApi::class)
class SwapQuoteServiceFixedRateTest : SwapQuoteServiceFixedRateFixture() {

    @Test
    fun setFixedRateEnabled_on_replacesFloatingQuoteEvenWhenWorse() = runTest {
        fixedRateAnswers { fixedQuote("80") }

        val state = fixedService().state

        assertTrue(state.fixedRateEnabled)
        assertTrue(state.quoteMatchesInput)
        assertEquals(BigDecimal("80"), state.quote?.amountOut)
        assertEquals(true, state.quote?.fixedRate)
        assertEquals(listOf("other", "fixed"), state.quotes.map { it.provider.id })
        assertNull(state.error)
    }

    @Test
    fun setFixedRateEnabled_toggled_doesNotMatchInputUntilNewQuote() = runTest {
        fixedRateAnswers { delay(1_000); fixedQuote("80") }
        val service = floatingService()
        assertTrue(service.state.quoteMatchesInput)

        service.setFixedRateEnabled(true)
        assertTrue(service.state.quoting)
        assertFalse(service.state.quoteMatchesInput)
        advanceTimeBy(500)
        assertFalse(service.state.quoteMatchesInput)
        advanceUntilIdle()
        assertTrue(service.state.quoteMatchesInput)

        service.setFixedRateEnabled(false)
        assertFalse(service.state.quoteMatchesInput)
        advanceUntilIdle()
        assertEquals(BigDecimal("100"), service.state.quote?.amountOut)
        assertEquals(false, service.state.quote?.fixedRate)
    }

    @Test
    fun setFixedRateEnabled_providerWithoutFixedRate_staysFloating() = runTest {
        disabledIds.value = setOf("fixed")
        val service = floatingService()

        service.setFixedRateEnabled(true)
        advanceUntilIdle()

        assertFalse(service.state.fixedRateEnabled)
        assertEquals("other", service.state.quote?.provider?.id)
    }

    @Test
    fun setFixedRateEnabled_switchedOffByServer_staysFloatingAndOfferSaysWhy() = runTest {
        flags.value = FeatureFlags(cexProviders = mapOf("fixed" to CexProviderFlags(fixedRateEnabled = false)))
        val service = floatingService()

        service.setFixedRateEnabled(true)
        advanceUntilIdle()

        assertFalse(service.state.fixedRateEnabled)
        assertEquals("fixed", service.state.quote?.provider?.id)
        assertEquals(FixedRateOffer.NotInProvider("Fixed"), service.fixedRateOffer.value)
        coVerify(exactly = 0) { fetchFixedRateQuoteUseCase(any(), any(), any(), any(), any()) }
    }

    @Test
    fun fixedQuoteFails_reasonShownWithoutFloatingFallback() = runTest {
        val reasons = mapOf(
            SwapFixedRateUnavailable() to SwapFixedRateUnavailable::class,
            SwapDepositTooSmall(BigDecimal.TEN) to SwapDepositTooSmall::class,
            SwapAmountOutOfRange() to SwapAmountOutOfRange::class,
            IllegalStateException("offline") to SwapRouteNotFound::class,
        )
        reasons.forEach { (failure, expected) ->
            fixedRateAnswers { throw failure }
            val routeResolver = mockk<MultiSwapRouteResolver>()
            val service = floatingService(routeResolver = routeResolver)

            service.setFixedRateEnabled(true)
            advanceUntilIdle()

            assertNull(service.state.quote)
            assertEquals(expected, service.state.error?.let { it::class })
            assertTrue(service.state.fixedRateEnabled)
            assertFalse(service.state.quoting)
            assertEquals(listOf("other"), service.state.quotes.map { it.provider.id })
            coVerify(exactly = 0) { routeResolver.findRoute(any(), any(), any(), any(), any(), any()) }
        }
    }

    @Test
    fun disabledIdsChange_unrelatedProviderAfterFailedFixedQuote_doesNotPublishFloating() = runTest {
        fixedRateAnswers { throw SwapFixedRateUnavailable() }
        SwapAmountDirection.entries.forEach { direction ->
            disabledIds.value = setOf("other")
            val service = fixedService(direction)

            disabledIds.value = emptySet()
            advanceUntilIdle()

            assertNull(service.state.quote)
            assertTrue(service.state.error is SwapFixedRateUnavailable)
            assertTrue(service.state.fixedRateEnabled)
            service.clear()
        }
    }

    @Test
    fun disabledIdsChange_unrelatedProvider_keepsFixedQuote() = runTest {
        fixedRateAnswers { fixedQuote("80") }
        val service = fixedService()

        disabledIds.value = setOf("other")
        advanceUntilIdle()

        assertEquals(true, service.state.quote?.fixedRate)
        assertFalse(service.state.quoting)
    }

    @Test
    fun disabledIdsChange_fixedProviderDisabled_returnsToFloatingOfOthers() = runTest {
        fixedRateAnswers { fixedQuote("80") }
        val service = fixedService()

        disabledIds.value = setOf("fixed")
        advanceUntilIdle()

        assertFalse(service.state.fixedRateEnabled)
        assertEquals("other", service.state.quote?.provider?.id)
        assertFalse(service.state.quoting)
    }

    @Test
    fun selectQuote_anotherProvider_turnsFixedRateOffAndRequotes() = runTest {
        fixedRateAnswers { fixedQuote("80") }
        val service = fixedService()
        val picked = service.state.quotes.first { it.provider.id == "other" }

        service.selectQuote(picked, SwapQuoteSelectionTarget.Primary)
        assertTrue(service.state.quoting)
        assertFalse(service.state.quoteMatchesInput)
        advanceUntilIdle()

        assertFalse(service.state.fixedRateEnabled)
        assertEquals("other", service.state.quote?.provider?.id)
        assertTrue(service.state.quotes.none { it.fixedRate })
    }

    @Test
    fun pairChange_turnsFixedRateOff() = runTest {
        fixedRateAnswers { fixedQuote("80") }
        val changes = listOf<SwapQuoteService.() -> Unit>(
            { setTokenIn(mockk(relaxed = true)) },
            { setTokenOut(mockk(relaxed = true)) },
            { switchPairs() },
        )
        changes.forEach { change ->
            val service = fixedService()
            assertTrue(service.state.fixedRateEnabled)

            service.change()
            advanceUntilIdle()

            assertFalse(service.state.fixedRateEnabled)
        }
    }

    @Test
    fun switchPairs_fixedQuoteShown_movesItsOutput() = runTest {
        fixedRateAnswers { fixedQuote("80") }

        assertEquals(0, fixedService().switchPairs()?.compareTo(BigDecimal("80")))
    }

    @Test
    fun amountSideOrRefresh_keepsFixedRate() = runTest {
        fixedRateAnswers { fixedQuote("80") }
        val service = fixedService()

        service.setAmount(BigDecimal("3"), SwapAmountDirection.In)
        advanceUntilIdle()
        assertEquals(true, service.state.quote?.fixedRate)

        service.clearPreferredProvider()
        service.setAmount(BigDecimal("4"), SwapAmountDirection.Out)
        advanceUntilIdle()
        assertEquals(true, service.state.quote?.fixedRate)
        coVerify {
            fetchFixedRateQuoteUseCase(fixedProvider, tokenIn, tokenOut, BigDecimal("4"), SwapAmountDirection.Out)
        }

        service.reQuote()
        advanceTimeBy(1)
        assertTrue(service.state.quoteMatchesInput)
        advanceUntilIdle()
        assertEquals(true, service.state.quote?.fixedRate)
    }

    @Test
    fun fixedQuoteFails_otherAddressTypePossible_reasonIsNotReplacedByHint() = runTest {
        every { tokenOut.blockchainType } returns BlockchainType.Zcash
        every { tokenOut.type } returns TokenType.AddressSpecTyped(TokenType.AddressSpecType.Unified)
        fixedRateAnswers { throw SwapAmountOutOfRange(BigDecimal.ONE) }
        val service = fixedService(SwapAmountDirection.Out)

        assertTrue(service.state.error is SwapAmountOutOfRange)
        assertNull(service.state.addressHint)
        coVerify(exactly = 0) { addressHintResolver.resolve(any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun belowCexMinimum_fixedRateIsNotAskedAndMinimumShown() = runTest {
        fixedRateAnswers { fixedQuote("80") }
        coEvery { fetch.findSupportedProviders(any(), any(), any(), any()) } returns
            listOf(FetchSwapQuotesUseCase.SupportedProvider(fixedProvider, nativeExactOut = false))
        val service = fixedService()

        coEvery { cexMinimumAmount.belowMinimum(any(), any()) } returns BigDecimal.TEN
        service.setAmount(BigDecimal.ONE, SwapAmountDirection.In)
        advanceUntilIdle()

        val error = service.state.error as SwapDepositTooSmall
        assertTrue(error.belowCexThreshold)
        assertEquals(BigDecimal.TEN, error.minValue)
        assertNull(service.state.quote)
        coVerify(exactly = 0) { fetchFixedRateQuoteUseCase(any(), any(), any(), BigDecimal.ONE, any()) }
    }

    @Test
    fun invalidateAndReQuote_clearsFixedSearchBeforeRequoting() = runTest {
        fixedRateAnswers { fixedQuote("80") }
        val service = fixedService()
        var invalidated = false
        coEvery { fetchFixedRateQuoteUseCase.invalidateSearchCache() } coAnswers { invalidated = true }
        fixedRateAnswers { fixedQuote(if (invalidated) "81" else "80") }

        service.invalidateAndReQuote()
        advanceUntilIdle()

        assertEquals(BigDecimal("81"), service.state.quote?.amountOut)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class SwapQuoteServiceFixedRateOfferTest : SwapQuoteServiceFixedRateFixture() {

    @Test
    fun floatingQuoteShown_offerHasDifferenceOnTheSameInput() = runTest {
        fixedRateAnswers { fixedQuote("99.5") }

        val service = floatingService(SwapAmountDirection.Out)

        assertDifference("0.5", service)
        coVerify(exactly = 1) {
            fetchFixedRateQuoteUseCase(fixedProvider, tokenIn, tokenOut, BigDecimal("2"), SwapAmountDirection.In)
        }
    }

    @Test
    fun fixedRateBetter_differenceIsNegative() = runTest {
        fixedRateAnswers { fixedQuote("101") }

        assertDifference("-1", floatingService())
    }

    @Test
    fun offerCheckIsSlow_floatingQuoteIsNotDelayed() = runTest {
        fixedRateAnswers { awaitCancellation() }
        val service = createService(listOf(fixedProvider, other), testScheduler, disabledIds, fetch)
        val offers = record(service.fixedRateOffer)
        service.enter(BigDecimal("2"))
        advanceTimeBy(301)
        runCurrent()

        assertTrue(service.state.quoteMatchesInput)
        assertFalse(service.state.quoting)
        assertEquals(listOf(FixedRateOffer.None, FixedRateOffer.Checking), offers)
        service.clear()
    }

    @Test
    fun fixedQuoteFails_offerTellsWhy() = runTest {
        val expected = mapOf(
            SwapFixedRateUnavailable() to FixedRateOffer.NotForPair,
            SwapDepositTooSmall(BigDecimal.TEN) to FixedRateOffer.NotForAmount,
            SwapAmountOutOfRange() to FixedRateOffer.NotForAmount,
            SwapRouteNotFound() to FixedRateOffer.Checking,
        )
        expected.forEach { (failure, offer) ->
            fixedRateAnswers { throw failure }

            assertEquals(offer, floatingService().fixedRateOffer.value)
        }
    }

    @Test
    fun failedCheck_nextRefreshAsksAgain() = runTest {
        fixedRateAnswers { throw SwapRouteNotFound() }
        val service = floatingService()

        fixedRateAnswers { fixedQuote("99") }
        service.reQuote()
        advanceUntilIdle()

        assertDifference("1", service)
    }

    @Test
    fun selectQuote_providerWithoutFixedRate_offerNamesIt() = runTest {
        fixedRateAnswers { fixedQuote("99") }
        val service = floatingService()

        service.selectQuote(service.state.quotes.first { it.provider == other }, SwapQuoteSelectionTarget.Primary)

        assertEquals(FixedRateOffer.NotInProvider("Other"), service.fixedRateOffer.value)
    }

    @Test
    fun twoStepRoute_offerIsNotForPair() = runTest {
        val leg = providerQuote(fixedProvider, BigDecimal.ONE, BigDecimal.ONE)

        val service = createRouteService(routeWithLeg2Quotes(leg, leg), testScheduler)
        service.enter(BigDecimal.ONE)
        advanceUntilIdle()

        assertEquals(FixedRateOffer.NotForPair, service.fixedRateOffer.value)
        coVerify(exactly = 0) { fetchFixedRateQuoteUseCase(any(), any(), any(), any(), any()) }
    }

    @Test
    fun reQuote_sameInput_keepsOfferUntilNewAnswer() = runTest {
        fixedRateAnswers { delay(1_000); fixedQuote("99") }
        val service = floatingService()
        val offers = record(service.fixedRateOffer)

        fixedRateAnswers { delay(1_000); fixedQuote("98") }
        service.reQuote()
        advanceUntilIdle()

        assertEquals(2, offers.size)
        assertDifference("2", service)
    }

    @Test
    fun setAmount_whileChecking_olderAnswerIsIgnored() = runTest {
        listOf(false, true).forEach { followsRate ->
            val gate = CompletableDeferred<Unit>()
            // Models a request that does not observe cancellation
            fixedRateAnswers {
                withContext(NonCancellable) { gate.await() }
                fixedQuote("50")
            }
            val service = floatingService()
            val offers = record(service.fixedRateOffer)

            service.setAmount(BigDecimal("3"), SwapAmountDirection.In, followsRate)
            gate.complete(Unit)
            advanceTimeBy(100)

            assertEquals(listOf<FixedRateOffer>(FixedRateOffer.Checking), offers)
            service.clear()
        }
    }

    @Test
    fun fixedRateOn_noOffer() = runTest {
        fixedRateAnswers { fixedQuote("99") }

        assertEquals(FixedRateOffer.None, fixedService().fixedRateOffer.value)
    }

    private fun assertDifference(expected: String, service: SwapQuoteService) {
        val offer = service.fixedRateOffer.value as FixedRateOffer.Available
        assertEquals(0, offer.differencePercent.compareTo(BigDecimal(expected)))
    }
}
