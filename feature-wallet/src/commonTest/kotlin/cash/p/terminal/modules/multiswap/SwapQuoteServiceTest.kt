package cash.p.terminal.modules.multiswap

import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.core.usecase.FetchFixedRateQuoteUseCase
import cash.p.terminal.core.usecase.FetchSwapQuotesUseCase
import cash.p.terminal.core.usecase.SwapQuoteFetchers
import cash.p.terminal.entities.Address
import cash.p.terminal.modules.multiswap.action.ISwapProviderAction
import cash.p.terminal.modules.multiswap.providers.IMultiSwapProvider
import cash.p.terminal.modules.multiswap.providers.SwapProvidersOffer
import cash.p.terminal.modules.multiswap.providers.SwapProvidersRegistry
import cash.p.terminal.modules.multiswap.providers.SwapProvidersRepository
import cash.p.terminal.network.pirate.data.entity.CexFlags
import cash.p.terminal.network.pirate.data.entity.CexProviderFlags
import cash.p.terminal.network.pirate.data.entity.FeatureFlags
import cash.p.terminal.network.pirate.domain.useCase.FiatCurrencyRateService
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.entities.TokenType.AddressSpecType
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.entities.Currency
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.math.BigDecimal

@OptIn(ExperimentalCoroutinesApi::class)
class SwapQuoteServiceTest : SwapQuoteServiceTestFixture() {
    @Test
    fun flagsChange_providerSwitchedOff_openServiceKeepsItAndTheNextOneDoesNot() = runTest {
        val flags = MutableStateFlow(FeatureFlags())
        val providers = listOf(mockProvider("changenow", BigDecimal.TEN), mockProvider("other"))
        val quotedService = {
            createService(providers, testScheduler, MutableStateFlow(emptySet()), flags = flags)
                .also { it.enter(BigDecimal.ONE) }
        }
        val opened = quotedService()
        advanceUntilIdle()

        flags.value = FeatureFlags(cexProviders = mapOf("changenow" to CexProviderFlags(enabled = false)))
        opened.reQuote()
        val next = quotedService()
        advanceUntilIdle()

        assertEquals(listOf("changenow", "other"), opened.stateFlow.value.quotes.map { it.provider.id })
        assertEquals("changenow", opened.stateFlow.value.quote?.provider?.id)
        assertEquals(listOf("other"), next.stateFlow.value.quotes.map { it.provider.id })
    }

    @Test
    fun setTokens_allProvidersSlow_noSupportedSwapProviderError() = runTest {
        val slowProvider = mockk<IMultiSwapProvider>(relaxed = true) {
            every { id } returns "slow"
            coEvery { supports(tokenIn, tokenOut) } coAnswers {
                delay(6000)
                true
            }
        }

        val service = createService(listOf(slowProvider), testScheduler)
        service.setTokenIn(tokenIn)
        service.setTokenOut(tokenOut)
        service.setAmount(BigDecimal.ONE, SwapAmountDirection.In)
        advanceUntilIdle()

        val state = service.stateFlow.value
        assertTrue(state.error is NoSupportedSwapProvider)
    }

    @Test
    fun setTokens_fastProvider_noError() = runTest {
        val fastProvider = mockk<IMultiSwapProvider>(relaxed = true) {
            every { id } returns "fast"
            coEvery { supports(tokenIn, tokenOut) } returns true
        }

        val service = createService(listOf(fastProvider), testScheduler)
        service.setTokenIn(tokenIn)
        service.setTokenOut(tokenOut)
        advanceUntilIdle()

        val state = service.stateFlow.value
        assertNull(state.error)
    }

    @Test
    fun setTokens_slowProviderSkipped_fastProviderKept() = runTest {
        val fastProvider = mockk<IMultiSwapProvider>(relaxed = true) {
            every { id } returns "fast"
            coEvery { supports(tokenIn, tokenOut) } returns true
        }
        val slowProvider = mockk<IMultiSwapProvider>(relaxed = true) {
            every { id } returns "slow"
            coEvery { supports(tokenIn, tokenOut) } coAnswers {
                delay(6000)
                true
            }
        }

        val service = createService(listOf(fastProvider, slowProvider), testScheduler)
        service.setTokenIn(tokenIn)
        service.setTokenOut(tokenOut)
        advanceUntilIdle()

        val state = service.stateFlow.value
        assertNull(state.error)
    }

    @Test
    fun setTokens_providerThrows_excluded() = runTest {
        val failingProvider = mockk<IMultiSwapProvider>(relaxed = true) {
            every { id } returns "failing"
            coEvery { supports(tokenIn, tokenOut) } throws RuntimeException("network error")
        }

        val service = createService(listOf(failingProvider), testScheduler)
        service.setTokenIn(tokenIn)
        service.setTokenOut(tokenOut)
        service.setAmount(BigDecimal.ONE, SwapAmountDirection.In)
        advanceUntilIdle()

        val state = service.stateFlow.value
        assertTrue(state.error is NoSupportedSwapProvider)
    }

    @Test
    fun setTokens_unsupportedProvider_noSupportedError() = runTest {
        val unsupported = mockk<IMultiSwapProvider>(relaxed = true) {
            every { id } returns "unsupported"
            coEvery { supports(tokenIn, tokenOut) } returns false
        }

        val service = createService(listOf(unsupported), testScheduler)
        service.setTokenIn(tokenIn)
        service.setTokenOut(tokenOut)
        service.setAmount(BigDecimal.ONE, SwapAmountDirection.In)
        advanceUntilIdle()

        val state = service.stateFlow.value
        assertTrue(state.error is NoSupportedSwapProvider)
    }

    @Test
    fun start_callsStartOnAllProviders() = runTest {
        val provider1 = mockk<IMultiSwapProvider>(relaxed = true) {
            every { id } returns "provider1"
        }
        val provider2 = mockk<IMultiSwapProvider>(relaxed = true) {
            every { id } returns "provider2"
        }

        val service = createService(listOf(provider1, provider2), testScheduler)
        service.start()
        advanceUntilIdle()

        coVerify(exactly = 1) { provider1.start() }
        coVerify(exactly = 1) { provider2.start() }
    }

    @Test
    fun start_providerThrows_continuesWithOthers() = runTest {
        val failingProvider = mockk<IMultiSwapProvider>(relaxed = true) {
            every { id } returns "failing"
            coEvery { start() } throws RuntimeException("init failed")
        }
        val healthyProvider = mockk<IMultiSwapProvider>(relaxed = true) {
            every { id } returns "healthy"
        }

        val service = createService(listOf(failingProvider, healthyProvider), testScheduler)
        service.start()
        advanceUntilIdle()

        coVerify(exactly = 1) { failingProvider.start() }
        coVerify(exactly = 1) { healthyProvider.start() }
    }

    @Test
    fun start_slowProvider_doesNotDelayOthers() = runTest {
        var fastStartedAt: Long? = null
        val slowProvider = mockk<IMultiSwapProvider>(relaxed = true) {
            every { id } returns "slow"
            coEvery { start() } coAnswers { delay(10_000) }
        }
        val fastProvider = mockk<IMultiSwapProvider>(relaxed = true) {
            every { id } returns "fast"
            coEvery { start() } coAnswers { fastStartedAt = testScheduler.currentTime }
        }

        createService(listOf(slowProvider, fastProvider), testScheduler).start()

        assertEquals(0L, fastStartedAt)
    }

    @Test
    fun start_providerExceedsLimit_isCancelledAndStartReturnsAt15s() = runTest {
        val stuckCancelled = CompletableDeferred<Unit>()
        val stuckProvider = mockk<IMultiSwapProvider>(relaxed = true) {
            every { id } returns "stuck"
            coEvery { start() } coAnswers {
                try {
                    awaitCancellation()
                } finally {
                    stuckCancelled.complete(Unit)
                }
            }
        }

        createService(listOf(stuckProvider), testScheduler).start()

        assertEquals(15_000L, testScheduler.currentTime)
        assertTrue(stuckCancelled.isCompleted)
    }

    @Test
    fun setAmount_quotesAvailable_autoSelectsHighestAmountOut() = runTest {
        val lowerQuoteProvider = mockProvider(providerId = "lower", quoteAmountOut = BigDecimal("5"))
        val higherQuoteProvider = mockProvider(providerId = "higher", quoteAmountOut = BigDecimal("10"))

        val service = createService(listOf(lowerQuoteProvider, higherQuoteProvider), testScheduler)
        service.setTokenIn(tokenIn)
        service.setTokenOut(tokenOut)
        service.setAmount(BigDecimal.ONE, SwapAmountDirection.In)
        advanceUntilIdle()

        val state = service.stateFlow.value
        assertEquals(listOf("higher", "lower"), state.quotes.map { it.provider.id })
        assertEquals("higher", state.quote?.provider?.id)
    }

    @Test
    fun setAmount_disabledProviderSupportsPair_stillVisibleInQuotesButNotAutoSelected() = runTest {
        val enabledProvider = mockProvider(providerId = "enabled", quoteAmountOut = BigDecimal("5"))
        val disabledProvider = mockProvider(providerId = "disabled", quoteAmountOut = BigDecimal("10"))

        val service = createService(
            providers = listOf(enabledProvider, disabledProvider),
            scheduler = testScheduler,
            disabledIds = setOf("disabled"),
        )
        service.setTokenIn(tokenIn)
        service.setTokenOut(tokenOut)
        service.setAmount(BigDecimal.ONE, SwapAmountDirection.In)
        advanceUntilIdle()

        val state = service.stateFlow.value
        val quoteIds = state.quotes.map { it.provider.id }
        // Regression guard: a disabled provider that supports the pair MUST still be fetched and kept in
        // `quotes`. The provider-selection screen (SwapSelectProviderScreen) renders these greyed-out
        // (alpha 0.4) with an inline toggle so the user can see the rate they're missing and re-enable it.
        // Fetching only enabled providers would hide disabled providers from that screen entirely.
        assertTrue(
            "Disabled provider must remain visible in quotes so the selection screen can show it",
            "disabled" in quoteIds,
        )
        assertTrue("Enabled provider must be in quotes", "enabled" in quoteIds)
        assertEquals(
            "Auto-selected quote must be from an enabled provider",
            "enabled",
            state.quote?.provider?.id,
        )
    }

    @Test
    fun disabledIdsChange_currentlySelectedDisabled_immediatelySwitchesToBestEnabled() = runTest {
        val higher = mockProvider(providerId = "higher", quoteAmountOut = BigDecimal("10"))
        val lower = mockProvider(providerId = "lower", quoteAmountOut = BigDecimal("5"))

        val disabledIdsFlow = MutableStateFlow(emptySet<String>())
        val service = createService(
            providers = listOf(higher, lower),
            scheduler = testScheduler,
            disabledIdsFlow = disabledIdsFlow,
        )
        service.setTokenIn(tokenIn)
        service.setTokenOut(tokenOut)
        service.setAmount(BigDecimal.ONE, SwapAmountDirection.In)
        advanceUntilIdle()

        assertEquals("higher", service.stateFlow.value.quote?.provider?.id)

        disabledIdsFlow.value = setOf("higher")
        advanceUntilIdle()

        assertEquals(
            "Selecting must immediately move to next-best enabled provider",
            "lower",
            service.stateFlow.value.quote?.provider?.id,
        )
    }

    @Test
    fun setAmount_singleProviderThrowsAmountOutOfRange_emitsSwapAmountOutOfRange() = runTest {
        val provider = mockk<IMultiSwapProvider>(relaxed = true) {
            every { id } returns "range-limited"
            coEvery { supports(tokenIn, tokenOut) } returns true
            coEvery { fetchQuote(tokenIn, tokenOut, any(), any()) } throws SwapAmountOutOfRange()
        }

        val service = createService(listOf(provider), testScheduler)
        service.setTokenIn(tokenIn)
        service.setTokenOut(tokenOut)
        service.setAmount(BigDecimal.ONE, SwapAmountDirection.In)
        advanceUntilIdle()

        val state = service.stateFlow.value
        assertTrue(
            "Expected SwapAmountOutOfRange but got ${state.error}",
            state.error is SwapAmountOutOfRange,
        )
        assertTrue("Quotes must be empty when only provider failed", state.quotes.isEmpty())
    }

    @Test
    fun setAmount_someProvidersSucceedAndOneAmountOutOfRange_errorCleared() = runTest {
        val succeeding = mockProvider(providerId = "ok", quoteAmountOut = BigDecimal("5"))
        val failing = mockk<IMultiSwapProvider>(relaxed = true) {
            every { id } returns "range-limited"
            coEvery { supports(tokenIn, tokenOut) } returns true
            coEvery { fetchQuote(tokenIn, tokenOut, any(), any()) } throws SwapAmountOutOfRange()
        }

        val service = createService(listOf(succeeding, failing), testScheduler)
        service.setTokenIn(tokenIn)
        service.setTokenOut(tokenOut)
        service.setAmount(BigDecimal.ONE, SwapAmountDirection.In)
        advanceUntilIdle()

        val state = service.stateFlow.value
        assertNull("Error must be cleared when at least one provider has a quote", state.error)
        assertEquals(listOf("ok"), state.quotes.map { it.provider.id })
    }

    @Test
    fun setAmount_allProvidersFailAtLeastOneAmountOutOfRange_emitsSwapAmountOutOfRange() = runTest {
        val networkFailing = mockk<IMultiSwapProvider>(relaxed = true) {
            every { id } returns "network"
            coEvery { supports(tokenIn, tokenOut) } returns true
            coEvery { fetchQuote(tokenIn, tokenOut, any(), any()) } throws RuntimeException("offline")
        }
        val amountFailing = mockk<IMultiSwapProvider>(relaxed = true) {
            every { id } returns "range-limited"
            coEvery { supports(tokenIn, tokenOut) } returns true
            coEvery { fetchQuote(tokenIn, tokenOut, any(), any()) } throws SwapAmountOutOfRange()
        }

        val service = createService(listOf(networkFailing, amountFailing), testScheduler)
        service.setTokenIn(tokenIn)
        service.setTokenOut(tokenOut)
        service.setAmount(BigDecimal.ONE, SwapAmountDirection.In)
        advanceUntilIdle()

        val state = service.stateFlow.value
        assertTrue(
            "Generic provider failure must NOT override SwapAmountOutOfRange (got ${state.error})",
            state.error is SwapAmountOutOfRange,
        )
    }

    @Test
    fun setAmount_swapDepositTooSmallTakesPrecedenceOverAmountOutOfRange() = runTest {
        val depositTooSmall = mockk<IMultiSwapProvider>(relaxed = true) {
            every { id } returns "changenow"
            coEvery { supports(tokenIn, tokenOut) } returns true
            coEvery { fetchQuote(tokenIn, tokenOut, any(), any()) } throws SwapDepositTooSmall(BigDecimal("0.001"))
        }
        val amountOutOfRange = mockk<IMultiSwapProvider>(relaxed = true) {
            every { id } returns "range-limited"
            coEvery { supports(tokenIn, tokenOut) } returns true
            coEvery { fetchQuote(tokenIn, tokenOut, any(), any()) } throws SwapAmountOutOfRange()
        }

        val service = createService(listOf(amountOutOfRange, depositTooSmall), testScheduler)
        service.setTokenIn(tokenIn)
        service.setTokenOut(tokenOut)
        service.setAmount(BigDecimal.ONE, SwapAmountDirection.In)
        advanceUntilIdle()

        val state = service.stateFlow.value
        assertTrue(
            "SwapDepositTooSmall must take precedence (got ${state.error})",
            state.error is SwapDepositTooSmall,
        )
    }

    @Test
    fun disabledIdsChange_reEnablePreviouslyDisabled_currentSelectionStays() = runTest {
        val higher = mockProvider(providerId = "higher", quoteAmountOut = BigDecimal("10"))
        val lower = mockProvider(providerId = "lower", quoteAmountOut = BigDecimal("5"))

        val disabledIdsFlow = MutableStateFlow(emptySet<String>())
        val service = createService(
            providers = listOf(higher, lower),
            scheduler = testScheduler,
            disabledIdsFlow = disabledIdsFlow,
        )
        service.setTokenIn(tokenIn)
        service.setTokenOut(tokenOut)
        service.setAmount(BigDecimal.ONE, SwapAmountDirection.In)
        advanceUntilIdle()

        disabledIdsFlow.value = setOf("higher")
        advanceUntilIdle()
        assertEquals("lower", service.stateFlow.value.quote?.provider?.id)

        disabledIdsFlow.value = emptySet()
        advanceUntilIdle()

        assertEquals(
            "Re-enabling a provider must NOT change the current selection",
            "lower",
            service.stateFlow.value.quote?.provider?.id,
        )
    }

    @Test
    fun setAmount_amountChanged_marksQuotingImmediately() = runTest {
        val provider = mockProvider(providerId = "provider")
        val service = createService(listOf(provider), testScheduler)

        service.setTokenIn(tokenIn)
        service.setTokenOut(tokenOut)
        advanceUntilIdle()

        // Both tokens chosen but no amount yet -> not quoting.
        assertFalse(service.stateFlow.value.quoting)

        service.setAmount(BigDecimal.ONE, SwapAmountDirection.In)

        // Changing the amount flips quoting=true immediately, before the debounced fetch
        // runs, so the swap button shows the spinner and cannot act on a stale quote.
        assertTrue(service.stateFlow.value.quoting)
    }

    @Test
    fun switchPairs_exactIn_movesQuotedOutputToInput() = runTest {
        val provider = mockProvider("provider", quoteAmountOut = BigDecimal("5"))
        val service = createService(listOf(provider), testScheduler)
        service.setTokenIn(tokenIn)
        service.setTokenOut(tokenOut)
        service.setAmount(BigDecimal.ONE, SwapAmountDirection.In)
        advanceUntilIdle()

        service.switchPairs()

        val state = service.stateFlow.value
        assertEquals(tokenOut, state.tokenIn)
        assertEquals(tokenIn, state.tokenOut)
        assertEquals(BigDecimal("5"), state.amountIn)
        assertEquals(SwapAmountDirection.In, state.direction)
        assertNull(state.requestedAmountOut)
        assertNull(state.amountInMax)
    }

    @Test
    fun switchPairs_multiSwap_movesFinalLegOutputToInput() = runTest {
        val provider = mockProvider("provider")
        val leg1 = providerQuote(provider, BigDecimal.ONE, BigDecimal("2"))
        val leg2 = providerQuote(provider, BigDecimal("2"), BigDecimal("9"))
        val route = MultiSwapRoute(
            intermediateCoin = mockk(),
            leg1Quotes = listOf(leg1),
            leg2Quotes = listOf(leg2),
            commissionReserve = BigDecimal.ZERO,
            selectedLeg1Quote = leg1,
            selectedLeg2Quote = leg2,
        )
        val fetch = mockk<FetchSwapQuotesUseCase> {
            coEvery { this@mockk(any(), any(), any(), any(), any(), any(), any()) } returns emptyList()
        }
        val resolver = mockk<MultiSwapRouteResolver> {
            coEvery { findRoute(any(), any(), any(), any(), any(), any()) } returns route
        }
        val service = createService(
            providers = listOf(provider),
            scheduler = testScheduler,
            fetchSwapQuotesUseCase = fetch,
            routeResolver = resolver,
        )
        service.setTokenIn(tokenIn)
        service.setTokenOut(tokenOut)
        service.setAmount(BigDecimal.ONE, SwapAmountDirection.In)
        advanceUntilIdle()

        service.switchPairs()

        assertEquals(BigDecimal("9"), service.stateFlow.value.amountIn)
    }

    @Test
    fun switchPairs_exactOut_movesRequestedOutputToInputAndClearsExactOutState() = runTest {
        val provider = mockProvider("provider")
        val exactOutQuote = providerQuote(
            provider,
            amountIn = BigDecimal("3"),
            amountOut = BigDecimal("7"),
            amountInMax = BigDecimal("4"),
        )
        val fetch = mockk<FetchSwapQuotesUseCase> {
            coEvery { this@mockk(any(), any(), any(), any(), any(), any(), any()) } returns
                listOf(exactOutQuote)
        }
        val service = createService(
            providers = listOf(provider),
            scheduler = testScheduler,
            fetchSwapQuotesUseCase = fetch,
        )
        service.setTokenIn(tokenIn)
        service.setTokenOut(tokenOut)
        service.setAmount(BigDecimal("7"), SwapAmountDirection.Out)
        advanceUntilIdle()

        assertEquals(BigDecimal("7"), service.stateFlow.value.requestedAmountOut)
        assertEquals(BigDecimal("4"), service.stateFlow.value.amountInMax)

        service.switchPairs()

        val state = service.stateFlow.value
        assertEquals(BigDecimal("7"), state.amountIn)
        assertEquals(SwapAmountDirection.In, state.direction)
        assertNull(state.requestedAmountOut)
        assertNull(state.amountInMax)
    }

    @Test
    fun setAmount_afterSelectingWorseQuote_keepsPreferredProvider() = runTest {
        val service = createServiceWithRankedQuotes(testScheduler)
        selectLowerQuote(service)

        service.setAmount(BigDecimal("2"), SwapAmountDirection.In)
        advanceUntilIdle()

        val state = service.stateFlow.value
        assertEquals("lower", state.preferredProvider?.id)
        assertEquals("lower", state.quote?.provider?.id)
    }

    @Test
    fun clearPreferredProvider_setAmount_selectsBestQuoteAgain() = runTest {
        val service = createServiceWithRankedQuotes(testScheduler)
        selectLowerQuote(service)

        service.clearPreferredProvider()
        service.setAmount(BigDecimal("2"), SwapAmountDirection.In)
        advanceUntilIdle()

        val state = service.stateFlow.value
        assertNull(state.preferredProvider)
        assertEquals("higher", state.quote?.provider?.id)
    }

    @Test
    fun setTokenIn_amountDebouncePending_quotesOnce() = runTest {
        val fetch = mockk<FetchSwapQuotesUseCase>(relaxed = true) {
            coEvery { this@mockk(any(), any(), any(), any(), any(), any(), any()) } returns emptyList()
        }
        val service = createService(listOf(mockProvider("provider")), testScheduler, fetchSwapQuotesUseCase = fetch)
        service.setTokenOut(tokenOut)
        service.setAmount(BigDecimal.ONE, SwapAmountDirection.In)

        service.setTokenIn(tokenIn)
        advanceUntilIdle()

        coVerify(exactly = 1) { fetch(any(), any(), any(), any(), any(), any(), any()) }
    }

    private fun createServiceWithRankedQuotes(scheduler: TestCoroutineScheduler): SwapQuoteService {
        val higher = mockProvider("higher")
        val lower = mockProvider("lower")
        val quotes = listOf(
            providerQuote(higher, BigDecimal.ONE, BigDecimal("10")),
            providerQuote(lower, BigDecimal.ONE, BigDecimal("5")),
        )
        val fetch = mockk<FetchSwapQuotesUseCase> {
            coEvery { this@mockk(any(), any(), any(), any(), any(), any(), any()) } returns quotes
        }
        return createService(
            providers = listOf(higher, lower),
            scheduler = scheduler,
            fetchSwapQuotesUseCase = fetch,
        )
    }

    private fun TestScope.selectLowerQuote(service: SwapQuoteService) {
        service.setTokenIn(tokenIn)
        service.setTokenOut(tokenOut)
        service.setAmount(BigDecimal.ONE, SwapAmountDirection.In)
        advanceUntilIdle()

        val lowerQuote = service.stateFlow.value.quotes.first { it.provider.id == "lower" }
        service.selectQuote(lowerQuote, SwapQuoteSelectionTarget.Primary)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class SwapQuoteServiceRouteSelectionTest : SwapQuoteServiceTestFixture() {
    private val leg1ProviderA = mockk<IMultiSwapProvider>(relaxed = true) {
        every { id } returns "leg1a"
    }
    private val leg1ProviderB = mockk<IMultiSwapProvider>(relaxed = true) {
        every { id } returns "leg1b"
    }
    private val leg1QuoteA = routeQuote(leg1ProviderA)
    private val leg1QuoteB = routeQuote(leg1ProviderB)

    @Test
    fun setAmount_noDirectQuotesButRouteFound_exposesLeg1QuotesForSelection() = runTest {
        val service = createService(
            providers = listOf(unsupportedDirectProvider()),
            scheduler = testScheduler,
            routeResolver = routeResolverWithLeg1Quotes(),
        )
        service.setTokenIn(tokenIn)
        service.setTokenOut(tokenOut)
        service.setAmount(BigDecimal.ONE, SwapAmountDirection.In)
        advanceUntilIdle()

        val state = service.stateFlow.value
        // The provider picker closes on an empty `quotes` list, so a 2-step route must publish
        // its leg 1 quotes there - otherwise the user cannot switch the first swap provider.
        assertEquals(listOf("leg1a", "leg1b"), state.quotes.map { it.provider.id })
        assertEquals("leg1a", state.quote?.provider?.id)
    }

    @Test
    fun selectQuote_routeActive_rebuildsRouteWithSelectedLeg1Provider() = runTest {
        val routeResolver = routeResolverWithLeg1Quotes()
        val service = createService(
            providers = listOf(unsupportedDirectProvider()),
            scheduler = testScheduler,
            routeResolver = routeResolver,
        )
        service.setTokenIn(tokenIn)
        service.setTokenOut(tokenOut)
        service.setAmount(BigDecimal.ONE, SwapAmountDirection.In)
        advanceUntilIdle()

        service.selectQuote(leg1QuoteB, SwapQuoteSelectionTarget.Primary)
        advanceUntilIdle()

        // Leg 2 is quoted for the leg 1 output, so picking another leg 1 provider must re-resolve the route
        coVerify { routeResolver.findRoute(any(), any(), any(), any(), any(), leg1ProviderB) }
    }

    @Test
    fun selectQuote_routeLeg1Changed_quoteDoesNotMatchUntilNewRoute() = runTest {
        val service = createService(
            providers = listOf(unsupportedDirectProvider()),
            scheduler = testScheduler,
            routeResolver = routeResolverWithLeg1Quotes(),
        )
        service.enter(BigDecimal.ONE)
        advanceUntilIdle()
        assertTrue(service.stateFlow.value.quoteMatchesInput)

        service.selectQuote(leg1QuoteB, SwapQuoteSelectionTarget.Primary)
        assertFalse(service.stateFlow.value.quoteMatchesInput)

        advanceUntilIdle()
        assertTrue(service.stateFlow.value.quoteMatchesInput)
    }

    @Test
    fun disabledIdsChange_routeActive_keepsRouteInsteadOfPublishingLeg1QuoteAsDirect() = runTest {
        val disabledIdsFlow = MutableStateFlow(emptySet<String>())
        val service = createService(
            providers = listOf(unsupportedDirectProvider()),
            scheduler = testScheduler,
            disabledIdsFlow = disabledIdsFlow,
            routeResolver = routeResolverWithLeg1Quotes { "leg1a" in disabledIdsFlow.value },
        )
        service.setTokenIn(tokenIn)
        service.setTokenOut(tokenOut)
        service.setAmount(BigDecimal.ONE, SwapAmountDirection.In)
        advanceUntilIdle()

        disabledIdsFlow.value = setOf("leg1a")
        advanceUntilIdle()

        // `quotes` holds leg 1 quotes while a route is active, so treating them as direct quotes
        // would drop the route and show the intermediate amount as the final one.
        assertNotNull(service.stateFlow.value.multiSwapRoute)
    }

    @Test
    fun selectQuote_directQuoteFromCurrentList_selectsItWithoutRequoting() = runTest {
        val higher = mockProvider(providerId = "higher", quoteAmountOut = BigDecimal("10"))
        val lower = mockProvider(providerId = "lower", quoteAmountOut = BigDecimal("5"))

        val service = createService(listOf(higher, lower), testScheduler)
        service.setTokenIn(tokenIn)
        service.setTokenOut(tokenOut)
        service.setAmount(BigDecimal.ONE, SwapAmountDirection.In)
        advanceUntilIdle()

        val worseQuote = service.stateFlow.value.quotes.first { it.provider.id == "lower" }
        service.selectQuote(worseQuote, SwapQuoteSelectionTarget.Primary)

        // A direct swap keeps the plain path: the picked quote is published right away,
        // without a refetch and without blocking the swap button.
        val state = service.stateFlow.value
        assertEquals("lower", state.quote?.provider?.id)
        assertFalse(state.quoting)
    }

    @Test
    fun selectQuote_routeActive_marksQuotingImmediately() = runTest {
        val service = createService(
            providers = listOf(unsupportedDirectProvider()),
            scheduler = testScheduler,
            routeResolver = routeResolverWithLeg1Quotes(),
        )
        service.setTokenIn(tokenIn)
        service.setTokenOut(tokenOut)
        service.setAmount(BigDecimal.ONE, SwapAmountDirection.In)
        advanceUntilIdle()

        service.selectQuote(leg1QuoteB, SwapQuoteSelectionTarget.Primary)

        // The rebuild runs asynchronously, so quoting must be published synchronously - otherwise
        // the user could confirm the swap on the superseded route right after closing the picker.
        assertTrue(service.stateFlow.value.quoting)
    }

    @Test
    fun selectQuote_quoteMissingFromCurrentQuotes_doesNotPublishStaleQuote() = runTest {
        val direct = mockProvider(providerId = "direct", quoteAmountOut = BigDecimal("5"))
        val service = createService(listOf(direct), testScheduler)
        service.setTokenIn(tokenIn)
        service.setTokenOut(tokenOut)
        service.setAmount(BigDecimal.ONE, SwapAmountDirection.In)
        advanceUntilIdle()

        // The picker may hold a snapshot taken while a 2-step route was active. Publishing such a
        // leg 1 quote as the current one would show the intermediate amount as the final output.
        service.selectQuote(leg1QuoteB, SwapQuoteSelectionTarget.Primary)
        advanceUntilIdle()

        assertEquals("direct", service.stateFlow.value.quote?.provider?.id)
    }

    @Test
    fun selectQuote_routeLeg2CurrentRouteQuote_updatesSelectedQuote() = runTest {
        val leg1Quote = routeQuote(mockProvider("leg1"))
        val leg2Quote = routeQuote(mockProvider("leg2"))
        val route = routeWithLeg2Quotes(leg1Quote, leg2Quote)
        val service = createRouteService(route, testScheduler)

        service.setTokenIn(tokenIn)
        service.setTokenOut(tokenOut)
        service.setAmount(BigDecimal.ONE, SwapAmountDirection.In)
        advanceUntilIdle()

        assertTrue(service.selectQuote(leg2Quote, SwapQuoteSelectionTarget.RouteLeg2))
        assertEquals(leg2Quote, service.stateFlow.value.multiSwapRoute?.selectedLeg2Quote)
    }

    @Test
    fun selectQuote_routeLeg2StaleQuote_doesNotUpdateRoute() = runTest {
        val leg1Quote = routeQuote(mockProvider("leg1"))
        val route = routeWithLeg2Quotes(leg1Quote, routeQuote(mockProvider("current")))
        val service = createRouteService(route, testScheduler)

        service.setTokenIn(tokenIn)
        service.setTokenOut(tokenOut)
        service.setAmount(BigDecimal.ONE, SwapAmountDirection.In)
        advanceUntilIdle()

        assertFalse(service.selectQuote(routeQuote(mockProvider("stale")), SwapQuoteSelectionTarget.RouteLeg2))
        assertEquals(route.selectedLeg2Quote, service.stateFlow.value.multiSwapRoute?.selectedLeg2Quote)
    }

    /** Like the real resolver, the route never selects a leg 1 provider that is turned off. */
    @Test
    fun switchPairs_routeRefreshFailsDuringErrorLookup_movesRouteOutput() = runTest {
        val leg1 = providerQuote(leg1ProviderA, BigDecimal.ONE, BigDecimal("3"))
        val route = routeWithLeg2Quotes(leg1, providerQuote(leg1ProviderB, BigDecimal("3"), BigDecimal("0.5")))
        var routeFound = true
        val resolver = mockk<MultiSwapRouteResolver> {
            coEvery { findRoute(any(), any(), any(), any(), any(), any()) } answers { route.takeIf { routeFound } }
        }
        val fetch = mockk<FetchSwapQuotesUseCase>(relaxed = true) {
            coEvery { this@mockk(any(), any(), any(), any(), any(), any(), any()) } returns emptyList()
            coEvery { findSupportedProviders(any(), any(), any(), any()) } coAnswers {
                delay(5_000)
                emptyList()
            }
        }
        val service = createService(
            providers = listOf(unsupportedDirectProvider(), mockProvider("off")),
            scheduler = testScheduler,
            disabledIds = setOf("off"),
            fetchSwapQuotesUseCase = fetch,
            routeResolver = resolver,
        )
        service.enter(BigDecimal.ONE)
        advanceUntilIdle()
        routeFound = false

        service.setAmount(BigDecimal("2"), SwapAmountDirection.In, followsRate = true)
        advanceTimeBy(2_000)

        assertEquals(BigDecimal("0.5"), service.switchPairs())
    }

    private fun routeResolverWithLeg1Quotes(leg1aDisabled: () -> Boolean = { false }): MultiSwapRouteResolver {
        val route = mockk<MultiSwapRoute>(relaxed = true) {
            every { leg1Quotes } returns listOf(leg1QuoteA, leg1QuoteB)
            every { selectedLeg1Quote } answers { if (leg1aDisabled()) leg1QuoteB else leg1QuoteA }
        }
        return mockk(relaxed = true) {
            coEvery { findRoute(any(), any(), any(), any(), any(), any()) } returns route
        }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class SwapQuoteServiceExactOutTest : SwapQuoteServiceTestFixture() {
    @Test
    fun setAmount_exactOutDisabledProvider_isNotRequested() = runTest {
        val enabled = mockProvider("enabled")
        val disabled = mockProvider("disabled")
        val fetch = mockk<FetchSwapQuotesUseCase>(relaxed = true)
        val service = createService(
            providers = listOf(enabled, disabled),
            scheduler = testScheduler,
            disabledIds = setOf("disabled"),
            fetchSwapQuotesUseCase = fetch,
        )
        service.setTokenIn(tokenIn)
        service.setTokenOut(tokenOut)
        service.setAmount(BigDecimal.ONE, SwapAmountDirection.Out)
        advanceUntilIdle()

        coVerify(exactly = 1) {
            fetch(
                match { it == listOf(enabled) },
                tokenIn,
                tokenOut,
                BigDecimal.ONE,
                SwapAmountDirection.Out,
                any(),
                any(),
            )
        }
    }

    @Test
    fun disabledIdsChange_exactOutProviderReEnabled_requotesOnceAndKeepsSelection() = runTest {
        val selected = mockProvider("selected")
        val reEnabled = mockProvider("re-enabled")
        val selectedQuote = providerQuote(selected, BigDecimal("2"), BigDecimal.ONE)
        val reEnabledQuote = providerQuote(reEnabled, BigDecimal("3"), BigDecimal.ONE)
        val disabledIdsFlow = MutableStateFlow(setOf("re-enabled"))
        val fetch = mockk<FetchSwapQuotesUseCase> {
            coEvery { this@mockk(any(), any(), any(), any(), any(), any(), any()) } coAnswers {
                firstArg<List<IMultiSwapProvider>>().mapNotNull { provider ->
                    when (provider.id) {
                        "selected" -> selectedQuote
                        "re-enabled" -> reEnabledQuote
                        else -> null
                    }
                }
            }
        }
        val service = createService(
            providers = listOf(selected, reEnabled),
            scheduler = testScheduler,
            disabledIdsFlow = disabledIdsFlow,
            fetchSwapQuotesUseCase = fetch,
        )
        service.setTokenIn(tokenIn)
        service.setTokenOut(tokenOut)
        service.setAmount(BigDecimal.ONE, SwapAmountDirection.Out)
        advanceUntilIdle()

        disabledIdsFlow.value = emptySet()
        advanceUntilIdle()

        coVerify(exactly = 2) { fetch(any(), any(), any(), any(), any(), any(), any()) }
        assertEquals("selected", service.stateFlow.value.quote?.provider?.id)
    }

    @Test
    fun disabledIdsChange_exactOutProviderDisabled_doesNotRequote() = runTest {
        val provider = mockProvider("selected")
        val quote = providerQuote(provider, BigDecimal("2"), BigDecimal.ONE)
        val disabledIdsFlow = MutableStateFlow(emptySet<String>())
        val fetch = mockk<FetchSwapQuotesUseCase> {
            coEvery { this@mockk(any(), any(), any(), any(), any(), any(), any()) } returns listOf(quote)
        }
        val service = createService(
            providers = listOf(provider),
            scheduler = testScheduler,
            disabledIdsFlow = disabledIdsFlow,
            fetchSwapQuotesUseCase = fetch,
        )
        service.setTokenIn(tokenIn)
        service.setTokenOut(tokenOut)
        service.setAmount(BigDecimal.ONE, SwapAmountDirection.Out)
        advanceUntilIdle()

        disabledIdsFlow.value = setOf(provider.id)
        advanceUntilIdle()

        coVerify(exactly = 1) { fetch(any(), any(), any(), any(), any(), any(), any()) }
        assertNull(service.stateFlow.value.quote)
        assertTrue(service.stateFlow.value.error is NoExactOutSwapProvider)
    }

    @Test
    fun disabledIdsChange_duringExactOutQuotation_keepsLoadingUntilSuccess() = runTest {
        val selected = mockProvider("selected")
        val other = mockProvider("other")
        val selectedQuote = providerQuote(selected, BigDecimal("2"), BigDecimal.ONE)
        val otherQuote = providerQuote(other, BigDecimal("3"), BigDecimal("2"))
        val disabledIdsFlow = MutableStateFlow(emptySet<String>())
        val fetchStarted = CompletableDeferred<Unit>()
        val fetchResult = CompletableDeferred<List<SwapProviderQuote>>()
        var fetchCount = 0
        val fetch = mockk<FetchSwapQuotesUseCase> {
            coEvery { this@mockk(any(), any(), any(), any(), any(), any(), any()) } coAnswers {
                fetchCount++
                if (fetchCount == 1) {
                    listOf(selectedQuote)
                } else {
                    fetchStarted.complete(Unit)
                    fetchResult.await()
                }
            }
        }
        val service = createService(
            providers = listOf(selected, other),
            scheduler = testScheduler,
            disabledIdsFlow = disabledIdsFlow,
            fetchSwapQuotesUseCase = fetch,
        )
        service.setTokenIn(tokenIn)
        service.setTokenOut(tokenOut)
        service.setAmount(BigDecimal.ONE, SwapAmountDirection.Out)
        advanceUntilIdle()

        service.setAmount(BigDecimal("2"), SwapAmountDirection.Out)
        advanceTimeBy(601)
        runCurrent()
        assertTrue(fetchStarted.isCompleted)

        disabledIdsFlow.value = setOf(selected.id)
        runCurrent()

        assertTrue(service.stateFlow.value.quoting)
        assertNull(service.stateFlow.value.quote)
        assertNull(service.stateFlow.value.error)

        fetchResult.complete(listOf(otherQuote))
        advanceUntilIdle()

        assertFalse(service.stateFlow.value.quoting)
        assertEquals(other.id, service.stateFlow.value.quote?.provider?.id)
        assertNull(service.stateFlow.value.error)
    }

    @Test
    fun disabledIdsChange_exactOutProviderReEnabledDuringDebounce_quotesOnce() = runTest {
        val provider = mockProvider("re-enabled")
        val quote = providerQuote(provider, BigDecimal("2"), BigDecimal.ONE)
        val disabledIdsFlow = MutableStateFlow(setOf(provider.id))
        val fetch = mockk<FetchSwapQuotesUseCase> {
            coEvery { this@mockk(any(), any(), any(), any(), any(), any(), any()) } returns listOf(quote)
        }
        val service = createService(
            providers = listOf(provider),
            scheduler = testScheduler,
            disabledIdsFlow = disabledIdsFlow,
            fetchSwapQuotesUseCase = fetch,
        )
        advanceUntilIdle()
        service.setTokenIn(tokenIn)
        service.setTokenOut(tokenOut)
        service.setAmount(BigDecimal.ONE, SwapAmountDirection.Out)

        disabledIdsFlow.value = emptySet()
        advanceUntilIdle()

        coVerify(exactly = 1) { fetch(any(), any(), any(), any(), any(), any(), any()) }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class SwapQuoteServiceOtherOptionsTest : SwapQuoteServiceTestFixture() {

    private val routeResolver = mockk<MultiSwapRouteResolver> {
        coEvery { findRoute(any(), any(), any(), any(), any(), any()) } coAnswers {
            delay(1_000)
            null
        }
    }

    private fun receiveZcashWithSlowLookup() {
        every { tokenOut.tokenQuery } returns
            TokenQuery(BlockchainType.Zcash, TokenType.AddressSpecTyped(AddressSpecType.Unified))
        coEvery { addressHintResolver.resolve(any(), any(), any(), any(), any(), any()) } coAnswers {
            delay(1_000)
            null
        }
    }

    @Test
    fun setAmount_directQuoteFound_isNotSearchingOtherOptions() = runTest {
        val provider = mockProvider("direct")
        val fetch = mockk<FetchSwapQuotesUseCase> {
            coEvery { this@mockk(any(), any(), any(), any(), any(), any(), any()) } returns
                listOf(providerQuote(provider, BigDecimal.ONE, BigDecimal.ONE))
        }
        val service = createService(listOf(provider), testScheduler, fetchSwapQuotesUseCase = fetch)
        val searching = record(service.searchingOtherOptions)

        service.enter(BigDecimal.ONE)
        advanceUntilIdle()

        assertEquals(listOf(false), searching)
    }

    @Test
    fun setAmount_noDirectQuote_searchesOtherOptionsWithoutNewState() = runTest {
        val provider = mockProvider("direct")
        val fetch = mockk<FetchSwapQuotesUseCase> {
            coEvery { this@mockk(any(), any(), any(), any(), any(), any(), any()) } coAnswers {
                arg<(IMultiSwapProvider, Throwable) -> Unit>(6).invoke(provider, SwapDepositTooSmall(BigDecimal.TEN))
                delay(100)
                emptyList()
            }
        }
        val service = createService(
            providers = listOf(provider),
            scheduler = testScheduler,
            fetchSwapQuotesUseCase = fetch,
            routeResolver = routeResolver,
        )
        service.enter(BigDecimal.ONE)
        advanceTimeBy(350)
        assertFalse(service.searchingOtherOptions.value)
        val states = record(service.stateFlow)

        advanceTimeBy(500)
        assertTrue(service.searchingOtherOptions.value)
        assertEquals(1, states.size)
        assertNull(states.single().error)

        advanceUntilIdle()
        assertFalse(service.searchingOtherOptions.value)
        assertTrue(service.stateFlow.value.error is SwapDepositTooSmall)
    }

    @Test
    fun setAmount_zcashLookupAfterRouteSearch_staysSearchingWithoutGap() = runTest {
        receiveZcashWithSlowLookup()
        val service = createService(listOf(unsupportedDirectProvider()), testScheduler, routeResolver = routeResolver)
        val searching = record(service.searchingOtherOptions)

        service.enter(BigDecimal.ONE)
        advanceTimeBy(1_800)
        coVerify(exactly = 1) { addressHintResolver.resolve(any(), any(), any(), any(), any(), any()) }
        assertEquals(listOf(false, true), searching)

        advanceUntilIdle()
        assertEquals(listOf(false, true, false), searching)
    }

    @Test
    fun setAmount_exactOutZcashLookup_searchesOtherOptions() = runTest {
        receiveZcashWithSlowLookup()
        val service = createService(listOf(unsupportedDirectProvider()), testScheduler)

        service.enter(BigDecimal.ONE, SwapAmountDirection.Out)
        advanceTimeBy(1_000)

        assertTrue(service.searchingOtherOptions.value)
    }

    @Test
    fun setAmount_duringOtherOptionsSearch_startsWithDirectSearchAgain() = runTest {
        val service = createService(listOf(unsupportedDirectProvider()), testScheduler, routeResolver = routeResolver)
        service.enter(BigDecimal.ONE)
        advanceTimeBy(700)
        assertTrue(service.searchingOtherOptions.value)

        service.setAmount(BigDecimal.TEN, SwapAmountDirection.In)

        assertFalse(service.searchingOtherOptions.value)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class SwapQuoteServiceTokenOutActionTest : SwapQuoteServiceTestFixture() {
    private val action = mockk<ISwapProviderAction>()

    @Test
    fun runQuotation_resolverReturnsAction_stateCarriesTokenOutAction() = runTest {
        coEvery { stellarTrustlineActionResolver.resolve(any(), any()) } returns action
        val service = createService(listOf(mockProvider("provider")), testScheduler)

        quoteOne(service)

        assertSame(action, service.stateFlow.value.tokenOutAction)
        assertFalse(service.stateFlow.value.quoting)
    }

    @Test
    fun runQuotation_noQuote_tokenOutActionNull() = runTest {
        val service = createService(listOf(unsupportedDirectProvider()), testScheduler)

        quoteOne(service)

        assertNull(service.stateFlow.value.tokenOutAction)
        coVerify(exactly = 0) { stellarTrustlineActionResolver.resolve(any(), any()) }
    }

    @Test
    fun invalidateAndReQuote_trustlineEstablished_tokenOutActionCleared() = runTest {
        coEvery { stellarTrustlineActionResolver.resolve(any(), any()) } returnsMany listOf(action, null)
        val service = createService(listOf(mockProvider("provider")), testScheduler)
        quoteOne(service)
        assertSame(action, service.stateFlow.value.tokenOutAction)

        service.invalidateAndReQuote()
        advanceUntilIdle()

        assertNull(service.stateFlow.value.tokenOutAction)
    }

    @Test
    fun runQuotation_tokenOutChangedWhileResolving_staleActionNotPublished() = runTest {
        val tokenB = mockk<Token> {
            every { blockchainType } returns BlockchainType.Ethereum
            every { type } returns TokenType.Eip20("0x2")
        }
        val provider = mockk<IMultiSwapProvider>(relaxed = true) {
            every { id } returns "provider"
            coEvery { supports(any(), any()) } returns true
            coEvery { fetchQuote(any(), any(), any(), any()) } returns mockk(relaxed = true) {
                every { amountOut } returns BigDecimal.ONE
                every { amountIn } returns BigDecimal.ONE
            }
        }
        val gateA = CompletableDeferred<Unit>()
        // Models a blocking HTTP call that does not observe cancellation
        coEvery { stellarTrustlineActionResolver.resolve(any(), tokenOut) } coAnswers {
            withContext(NonCancellable) { gateA.await() }
            action
        }
        coEvery { stellarTrustlineActionResolver.resolve(any(), tokenB) } returns null
        val service = createService(listOf(provider), testScheduler)

        quoteOne(service)
        service.setTokenOut(tokenB)
        advanceUntilIdle()
        gateA.complete(Unit)
        advanceUntilIdle()

        val state = service.stateFlow.value
        assertEquals(tokenB, state.tokenOut)
        assertNull(state.tokenOutAction)
        assertFalse(state.quoting)
    }

    @Test
    fun selectQuote_duringRequoteTrustlineLookup_keepsPickWithItsOwnStep() = runTest {
        val best = mockProvider("best", quoteAmountOut = BigDecimal("10"))
        val other = mockProvider("other", quoteAmountOut = BigDecimal("5"))
        val otherAction = mockk<ISwapProviderAction>()
        val bestLookup = CompletableDeferred<Unit>()
        var lookupBlocks = false
        coEvery { stellarTrustlineActionResolver.resolve(best, tokenOut) } coAnswers {
            if (lookupBlocks) withContext(NonCancellable) { bestLookup.await() }
            action
        }
        coEvery { stellarTrustlineActionResolver.resolve(other, tokenOut) } returns otherAction
        val service = createService(listOf(best, other), testScheduler)
        quoteOne(service)
        lookupBlocks = true

        service.setAmount(BigDecimal.ONE, SwapAmountDirection.In)
        advanceTimeBy(500)
        val otherQuote = service.stateFlow.value.quotes.first { it.provider == other }
        service.selectQuote(otherQuote, SwapQuoteSelectionTarget.Primary)
        advanceUntilIdle()
        bestLookup.complete(Unit)
        advanceUntilIdle()

        val state = service.stateFlow.value
        assertEquals("other", state.quote?.provider?.id)
        assertEquals("other", state.preferredProvider?.id)
        assertSame(otherAction, state.tokenOutAction)
        assertFalse(state.quoting)
        assertTrue(state.quoteMatchesInput)
    }

    @Test
    fun selectQuote_cachedReplacementNotStartedYet_keepsPick() = runTest {
        val best = mockProvider("best", quoteAmountOut = BigDecimal("10"))
        val second = mockProvider("second", quoteAmountOut = BigDecimal("5"))
        val third = mockProvider("third", quoteAmountOut = BigDecimal("3"))
        val disabledIdsFlow = MutableStateFlow(emptySet<String>())
        val service = createService(listOf(best, second, third), testScheduler, disabledIdsFlow)
        quoteOne(service)
        val thirdQuote = service.stateFlow.value.quotes.first { it.provider == third }
        // Resumed by the replacement's quoting state, before its publication coroutine runs
        backgroundScope.launch {
            service.stateFlow.first { it.quoting }
            service.selectQuote(thirdQuote, SwapQuoteSelectionTarget.Primary)
        }
        runCurrent()

        disabledIdsFlow.value = setOf("best")
        advanceUntilIdle()

        val state = service.stateFlow.value
        assertEquals("third", state.quote?.provider?.id)
        assertFalse(state.quoting)
    }

    private fun TestScope.quoteOne(service: SwapQuoteService) {
        service.setTokenIn(tokenIn)
        service.setTokenOut(tokenOut)
        service.setAmount(BigDecimal.ONE, SwapAmountDirection.In)
        advanceUntilIdle()
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class SwapQuoteServiceAddressHintTest : SwapQuoteServiceTestFixture() {

    private val otherTokenOut = mockk<Token>(relaxed = true)
    private val hint = SwapAddressHint(
        options = listOf(SwapAddressOption(otherTokenOut, BigDecimal.ONE)),
        best = otherTokenOut,
    )

    private fun hintAfter(delayMs: Long) {
        coEvery { addressHintResolver.resolve(any(), any(), tokenOut, any(), any(), any()) } coAnswers {
            delay(delayMs)
            hint
        }
    }

    @Before
    fun receiveZcash() = receive(BlockchainType.Zcash, TokenType.AddressSpecTyped(AddressSpecType.Unified))

    private fun receive(blockchainType: BlockchainType, type: TokenType) {
        every { tokenOut.tokenQuery } returns TokenQuery(blockchainType, type)
    }

    @Test
    fun noProviders_staysQuotingUntilHint() = runTest {
        hintAfter(1_000)
        val service = createService(listOf(unsupportedDirectProvider()), testScheduler)
        val states = record(service.stateFlow)
        service.enter(BigDecimal.ONE)

        advanceTimeBy(900)
        assertTrue(service.stateFlow.value.quoting)

        advanceUntilIdle()
        assertEquals(hint, service.stateFlow.value.addressHint)
        assertTrue(service.stateFlow.value.error is NoSupportedSwapProvider)
        assertFalse(service.stateFlow.value.quoting)
        assertTrue(states.none { it.error != null && it.addressHint == null })
    }

    @Test
    fun noProviders_multiAddressNativeCoins_triggerLookupWithoutPrematureError() = runTest {
        val multiAddressTokens = listOf(
            BlockchainType.Bitcoin to TokenType.Derived(TokenType.Derivation.Bip86),
            BlockchainType.Litecoin to TokenType.Mweb,
            BlockchainType.BitcoinCash to TokenType.AddressTyped(TokenType.AddressType.Type0),
            BlockchainType.Ton to TokenType.TonW5Native,
        )
        multiAddressTokens.forEach { (chain, type) ->
            receive(chain, type)
            hintAfter(1_000)
            val service = createService(listOf(unsupportedDirectProvider()), testScheduler)
            val states = record(service.stateFlow)
            service.enter(BigDecimal.ONE)

            advanceTimeBy(900)
            assertTrue("Expected quoting for $chain/$type", service.stateFlow.value.quoting)

            advanceUntilIdle()
            assertEquals("Expected hint for $chain/$type", hint, service.stateFlow.value.addressHint)
            assertTrue(
                "No premature error for $chain/$type",
                states.none { it.error != null && it.addressHint == null },
            )
        }
    }

    @Test
    fun noProviders_singleAddressAndNonNativeTokens_doNotTriggerLookup() = runTest {
        val skipped = listOf(
            BlockchainType.BinanceSmartChain to TokenType.Native,
            BlockchainType.BinanceSmartChain to TokenType.Eip20("0x1ba42e5193dfa8b03d15dd1b86a3113bbbef8eeb"),
            BlockchainType.Thorchain to TokenType.ThorchainAsset("btc-btc"),
            BlockchainType.Ton to TokenType.TonW5Jetton("EQMaster"),
            BlockchainType.Beam to TokenType.Native,
        )
        skipped.forEach { (chain, type) ->
            receive(chain, type)
            val service = createService(listOf(unsupportedDirectProvider()), testScheduler)
            service.enter(BigDecimal.ONE)
            advanceUntilIdle()
            assertNull(service.stateFlow.value.addressHint)
            assertTrue(service.stateFlow.value.error is NoSupportedSwapProvider)
        }
        coVerify(exactly = 0) { addressHintResolver.resolve(any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun noProviders_noTypeFits_showsErrorAfterLookup() = runTest {
        hintFromProvider("absent", delayMs = 1_000)
        val service = createService(listOf(unsupportedDirectProvider()), testScheduler)
        service.enter(BigDecimal.ONE)

        advanceTimeBy(900)
        assertNull(service.stateFlow.value.error)
        assertTrue(service.stateFlow.value.quoting)

        advanceUntilIdle()
        assertTrue(service.stateFlow.value.error is NoSupportedSwapProvider)
        assertFalse(service.stateFlow.value.quoting)
    }

    @Test
    fun selectQuote_otherProviderStillAnswering_hidesAmountErrorForZcash() = runTest {
        assertNull(stateAfterPickDuringRequote().error)
    }

    @Test
    fun selectQuote_otherProviderStillAnswering_keepsAmountErrorForOtherCoins() = runTest {
        receive(BlockchainType.Ethereum, TokenType.Eip20("0x1"))

        assertTrue(stateAfterPickDuringRequote().error is SwapAmountOutOfRange)
    }

    /** The amount is edited, one provider refuses it, and a retained row is picked while the rest are answering. */
    private fun TestScope.stateAfterPickDuringRequote(): SwapQuoteService.State {
        val provider = mockProvider("kept")
        val keptQuote = providerQuote(provider, BigDecimal.ONE, BigDecimal.ONE)
        val fetch = mockk<FetchSwapQuotesUseCase> {
            coEvery { this@mockk(any(), any(), any(), any(), any(), any(), any()) } returns listOf(keptQuote)
            coEvery { this@mockk(any(), any(), any(), BigDecimal.TEN, any(), any(), any()) } coAnswers {
                arg<(IMultiSwapProvider, Throwable) -> Unit>(6).invoke(provider, SwapAmountOutOfRange())
                delay(5_000)
                listOf(keptQuote)
            }
        }
        val service = createService(listOf(provider), testScheduler, fetchSwapQuotesUseCase = fetch)
        service.enter(BigDecimal.ONE)
        advanceUntilIdle()
        service.setAmount(BigDecimal.TEN, SwapAmountDirection.In)
        advanceTimeBy(2_000)

        service.selectQuote(keptQuote, SwapQuoteSelectionTarget.Primary)
        return service.stateFlow.value
    }

    @Test
    fun setAmount_hintShown_clearsHint() = runTest {
        hintAfter(0)
        val service = createService(listOf(unsupportedDirectProvider()), testScheduler)
        service.enter(BigDecimal.ONE)
        advanceUntilIdle()
        assertEquals(hint, service.stateFlow.value.addressHint)

        service.setAmount(BigDecimal.TEN, SwapAmountDirection.In)

        assertNull(service.stateFlow.value.addressHint)
    }

    @Test
    fun setAmount_previousLookupOutlivesCancellation_ignoresItsResult() = runTest {
        coEvery {
            addressHintResolver.resolve(any(), any(), any(), BigDecimal.ONE, any(), any())
        } coAnswers {
            withContext(NonCancellable) { delay(5_000) }
            hint
        }
        val service = createService(listOf(unsupportedDirectProvider()), testScheduler)
        service.enter(BigDecimal.ONE)
        advanceTimeBy(1_000)

        service.setAmount(BigDecimal.TEN, SwapAmountDirection.In)
        advanceUntilIdle()

        assertTrue(service.stateFlow.value.error is NoSupportedSwapProvider)
        assertNull(service.stateFlow.value.addressHint)
    }

    @Test
    fun setTokenOut_suggestedType_keepsAmountAndClearsHint() = runTest {
        hintAfter(0)
        val service = createService(listOf(unsupportedDirectProvider()), testScheduler)
        service.enter(BigDecimal.TEN)
        advanceUntilIdle()

        service.setTokenOut(hint.best)
        advanceUntilIdle()

        assertEquals(BigDecimal.TEN, service.stateFlow.value.amountIn)
        assertEquals(otherTokenOut, service.stateFlow.value.tokenOut)
        assertNull(service.stateFlow.value.addressHint)
    }

    @Test
    fun setTokenOut_customRecipientConfigured_clearsRecipientAndKeepsOtherSettings() = runTest {
        val service = createService(listOf(unsupportedDirectProvider()), testScheduler)
        service.enter(BigDecimal.ONE)
        service.setSwapSettings(mapOf("recipient" to Address("bc1qcustom"), "slippage" to BigDecimal.ONE))

        service.setTokenOut(otherTokenOut)

        assertFalse("recipient" in service.swapSettings)
        assertEquals(BigDecimal.ONE, service.swapSettings["slippage"])
    }

    @Test
    fun customRecipientConfigured_hintIsNotRequested() = runTest {
        hintAfter(0)
        val service = createService(listOf(unsupportedDirectProvider()), testScheduler)
        service.enter(BigDecimal.ONE)
        service.setSwapSettings(mapOf("recipient" to Address("bc1qcustom")))
        advanceUntilIdle()

        assertTrue(service.stateFlow.value.error is NoSupportedSwapProvider)
        assertNull(service.stateFlow.value.addressHint)
        coVerify(exactly = 0) { addressHintResolver.resolve(any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun quoteFound_hintIsNotRequested() = runTest {
        val service = createService(listOf(mockProvider("direct")), testScheduler)
        service.enter(BigDecimal.ONE)
        advanceUntilIdle()

        coVerify(exactly = 0) { addressHintResolver.resolve(any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun depositTooSmall_hintIsNotRequested() = runTest {
        val provider = mockk<IMultiSwapProvider>(relaxed = true) {
            every { id } returns "direct"
            coEvery { supports(tokenIn, tokenOut) } returns true
            coEvery { fetchQuote(any(), any(), any(), any()) } throws SwapDepositTooSmall(BigDecimal.TEN)
        }
        val service = createService(listOf(provider), testScheduler)
        service.enter(BigDecimal.ONE)
        advanceUntilIdle()

        assertTrue(service.stateFlow.value.error is SwapDepositTooSmall)
        coVerify(exactly = 0) { addressHintResolver.resolve(any(), any(), any(), any(), any(), any()) }
    }

    @Test
    fun cexMinimumError_hintRequestedWithoutCex() = runTest {
        hintAfter(1_000)
        priceIs(tokenIn, "0.5")
        val cex = cexProvider("cex")
        val service = createService(listOf(unsupportedDirectProvider(), cex), testScheduler)
        service.enter(BigDecimal.ONE)
        advanceUntilIdle()

        assertEquals(hint, service.stateFlow.value.addressHint)
        coVerify { addressHintResolver.resolve(match { cex !in it }, any(), tokenOut, any(), any(), any()) }
        coVerify(exactly = 0) { cex.fetchQuote(any(), any(), any(), any()) }
    }

    @Test
    fun disabledIdsChange_lastExactOutProviderDisabled_showsHint() = runTest {
        hintAfter(1_000)
        val disabledIds = MutableStateFlow(emptySet<String>())
        val service = exactOutService(disabledIds)
        val states = record(service.stateFlow)

        disabledIds.value = setOf("selected")
        advanceTimeBy(500)
        assertTrue(service.stateFlow.value.quoting)

        advanceUntilIdle()
        assertEquals(hint, service.stateFlow.value.addressHint)
        assertTrue(service.stateFlow.value.error is NoExactOutSwapProvider)
        assertFalse(service.stateFlow.value.quoting)
        assertTrue(states.none { it.error != null && it.addressHint == null })
    }

    @Test
    fun disabledIdsChange_providerReEnabledAfterHint_restoresQuoteWithoutHint() = runTest {
        hintAfter(0)
        val disabledIds = MutableStateFlow(emptySet<String>())
        val service = exactOutService(disabledIds)
        disabledIds.value = setOf("selected")
        advanceUntilIdle()
        assertEquals(hint, service.stateFlow.value.addressHint)

        disabledIds.value = emptySet()
        advanceUntilIdle()

        assertNotNull(service.stateFlow.value.quote)
        assertNull(service.stateFlow.value.addressHint)
    }

    @Test
    fun disabledIdsChange_providerReEnabledDuringLookup_restoresQuoteWithoutHint() = runTest {
        hintAfter(1_000)
        val disabledIds = MutableStateFlow(emptySet<String>())
        val service = exactOutService(disabledIds)
        disabledIds.value = setOf("selected")
        advanceTimeBy(500)

        disabledIds.value = emptySet()
        advanceTimeBy(100)
        assertNotNull(service.stateFlow.value.quote)
        assertFalse(service.stateFlow.value.quoting)

        advanceUntilIdle()
        assertNotNull(service.stateFlow.value.quote)
        assertNull(service.stateFlow.value.addressHint)
    }

    @Test
    fun disabledIdsChange_providerBehindShownHintDisabled_removesHint() = runTest {
        hintFromProvider("other", delayMs = 0)
        val disabledIds = MutableStateFlow(emptySet<String>())
        val service = exactOutService(disabledIds)
        disabledIds.value = setOf("selected")
        advanceUntilIdle()
        assertEquals(hint, service.stateFlow.value.addressHint)

        disabledIds.value = setOf("selected", "other")
        advanceUntilIdle()

        assertNull(service.stateFlow.value.addressHint)
    }

    @Test
    fun disabledIdsChange_providerDisabledDuringLookup_restartsLookup() = runTest {
        hintFromProvider("other", delayMs = 1_000)
        val disabledIds = MutableStateFlow(emptySet<String>())
        val service = exactOutService(disabledIds)
        disabledIds.value = setOf("selected")
        advanceTimeBy(500)

        disabledIds.value = setOf("selected", "other")
        advanceUntilIdle()

        assertNull(service.stateFlow.value.addressHint)
        coVerify(exactly = 2) { addressHintResolver.resolve(any(), any(), any(), any(), any(), any()) }
    }

    private fun hintFromProvider(providerId: String, delayMs: Long) {
        coEvery { addressHintResolver.resolve(any(), any(), any(), any(), any(), any()) } coAnswers {
            val providers = firstArg<List<IMultiSwapProvider>>()
            delay(delayMs)
            hint.takeIf { providers.any { it.id == providerId } }
        }
    }

    private fun TestScope.exactOutService(disabledIds: MutableStateFlow<Set<String>>): SwapQuoteService {
        val provider = mockProvider("selected")
        val quote = providerQuote(provider, BigDecimal("2"), BigDecimal.ONE)
        val fetch = mockk<FetchSwapQuotesUseCase> {
            coEvery { this@mockk(any(), any(), any(), any(), any(), any(), any()) } returns listOf(quote)
        }
        val service = createService(
            providers = listOf(provider, mockProvider("other")),
            scheduler = testScheduler,
            disabledIdsFlow = disabledIds,
            fetchSwapQuotesUseCase = fetch,
        )
        service.enter(BigDecimal.ONE, SwapAmountDirection.Out)
        advanceUntilIdle()
        return service
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class SwapQuoteServiceCexMinimumTest : SwapQuoteServiceTestFixture() {
    private val dex = mockProvider("dex", quoteAmountOut = BigDecimal("2"))
    private val cex = cexProvider("cex", quoteAmountOut = BigDecimal("3"))

    private val flags = MutableStateFlow(FeatureFlags())
    private val disabledIds = MutableStateFlow(emptySet<String>())

    private fun cexMinimumIs(common: String, vararg own: Pair<String, String>) {
        priceIs(tokenIn, "1")
        priceIs(tokenOut, "1")
        flags.value = flagsWithMinimums(common, *own)
    }

    private fun TestScope.service(
        vararg providers: IMultiSwapProvider,
        fetch: FetchSwapQuotesUseCase? = null,
        routeResolver: MultiSwapRouteResolver? = null,
    ) = createService(providers.toList(), testScheduler, disabledIds, fetch, routeResolver, flags)

    private fun cexWithoutPair(id: String) =
        mockProvider(id, supports = false).also { every { it.isCex } returns true }

    private fun SwapQuoteService.cexMinimumError(): String? =
        (stateFlow.value.error as? SwapDepositTooSmall)?.takeIf { it.belowCexThreshold }?.minValue?.toPlainString()

    @Test
    fun setAmount_ownAndCommonMinimums_asksOnlyCexWhoseMinimumIsReached() = runTest {
        cexMinimumIs("10", "quickex" to "25", "small" to "5")
        val quickex = cexProvider("quickex")
        val small = cexProvider("small")
        val service = service(dex, cex, quickex, small)

        mapOf(
            "4" to setOf(dex),
            "9" to setOf(dex, small),
            "15" to setOf(dex, small, cex),
            "25" to setOf(dex, small, cex, quickex),
        ).forEach { (amount, asked) ->
            service.enter(BigDecimal(amount))
            advanceUntilIdle()

            listOf(dex, cex, quickex, small).forEach { provider ->
                coVerify(exactly = if (provider in asked) 1 else 0) {
                    provider.fetchQuote(any(), any(), BigDecimal(amount), any())
                }
            }
        }
    }

    @Test
    fun setAmount_severalCexBelowMinimum_showsTheSmallestOfThoseAbleToSwap() = runTest {
        cexMinimumIs("10", "cheap" to "5", "off" to "3", "noPair" to "2")
        disabledIds.value = setOf("off")
        val service = service(cex, cexProvider("cheap"), cexProvider("off"), cexWithoutPair("noPair"))
        service.enter(BigDecimal.ONE)
        advanceUntilIdle()

        assertEquals("5", service.cexMinimumError())
    }

    @Test
    fun setAmount_askedCexFails_showsMinimumOfTheSkippedOne() = runTest {
        cexMinimumIs("10", "quickex" to "25")
        coEvery { cex.fetchQuote(any(), any(), any(), any()) } throws RuntimeException("timeout")
        val service = service(cex, cexProvider("quickex"))
        service.enter(BigDecimal("15"))
        advanceUntilIdle()

        assertEquals("25", service.cexMinimumError())
    }

    @Test
    fun setAmount_cexArrivesWhileTheRateLoads_isLimitedToo() = runTest {
        cexMinimumIs("10")
        coEvery { fiatCurrencyRateService.usdtToCurrencyRate("USD") } coAnswers { delay(1_000); BigDecimal.ONE }
        val providers = mutableListOf(dex)
        val service = createService(providers, testScheduler, disabledIds, flags = flags)
        service.enter(BigDecimal.ONE)
        advanceTimeBy(500)

        providers += cex
        advanceUntilIdle()

        coVerify(exactly = 1) { dex.fetchQuote(any(), any(), any(), any()) }
        coVerify(exactly = 0) { cex.fetchQuote(any(), any(), any(), any()) }
    }

    @Test
    fun setAmount_belowCexMinimum_cexNotQuoted() = runTest {
        cexMinimumIs("10")
        val service = service(dex, cex)
        service.enter(BigDecimal.ONE)
        advanceUntilIdle()

        coVerify(exactly = 0) { cex.fetchQuote(any(), any(), any(), any()) }
        assertSame(dex, service.stateFlow.value.quote?.provider)
    }

    @Test
    fun setAmount_notBelowCexMinimum_cexQuoted() = runTest {
        cexMinimumIs("1")
        val service = service(dex, cex)
        service.enter(BigDecimal.ONE)
        advanceUntilIdle()

        coVerify(exactly = 1) { cex.fetchQuote(any(), any(), any(), any()) }
        assertSame(cex, service.stateFlow.value.quote?.provider)
    }

    @Test
    fun setAmount_amountDroppedBelowCexMinimumThenRequoted_noNewCexRequest() = runTest {
        cexMinimumIs("1")
        val service = service(dex, cex)
        service.enter(BigDecimal.ONE)
        advanceUntilIdle()

        service.setAmount(BigDecimal("0.99"), SwapAmountDirection.In)
        advanceUntilIdle()
        service.reQuote()
        advanceUntilIdle()

        coVerify(exactly = 1) { cex.fetchQuote(any(), any(), any(), any()) }
        coVerify(exactly = 2) { dex.fetchQuote(tokenIn, tokenOut, BigDecimal("0.99"), any()) }
    }

    @Test
    fun setAmount_belowCexMinimumNoDirectQuote_routeSearchedWithoutThatCex() = runTest {
        cexMinimumIs("10", "small" to "1")
        val small = cexWithoutPair("small")
        val dexWithoutPair = mockProvider("dex", supports = false)
        val routeResolver = mockk<MultiSwapRouteResolver> {
            coEvery { findRoute(any(), any(), any(), any(), any(), any()) } returns null
        }
        val service = service(dexWithoutPair, cex, small, routeResolver = routeResolver)
        service.enter(BigDecimal.ONE)
        advanceUntilIdle()

        coVerify {
            routeResolver.findRoute(listOf(dexWithoutPair, small), tokenIn, tokenOut, BigDecimal.ONE, any(), any())
        }
    }

    @Test
    fun setAmount_onlyCexSupportsPairBelowMinimum_showsCexMinimum() = runTest {
        cexMinimumIs("10")
        val service = service(mockProvider("dex", supports = false), cex)
        service.enter(BigDecimal.ONE)
        advanceUntilIdle()

        assertEquals("10", service.cexMinimumError())
    }

    @Test
    fun setAmount_supportingDexFailsBelowCexMinimum_showsCexMinimum() = runTest {
        cexMinimumIs("10")
        coEvery { dex.fetchQuote(any(), any(), any(), any()) } throws RuntimeException("timeout")
        val service = service(dex, cex)
        service.enter(BigDecimal.ONE)
        advanceUntilIdle()

        assertEquals("10", service.cexMinimumError())
    }

    @Test
    fun setAmount_belowCexMinimumNoCexSupportsPair_keepsNoProviderError() = runTest {
        cexMinimumIs("10")
        val service = service(mockProvider("dex", supports = false), cexWithoutPair("cex"))
        service.enter(BigDecimal.ONE)
        advanceUntilIdle()

        assertTrue(service.stateFlow.value.error is NoSupportedSwapProvider)
    }

    @Test
    fun setAmountOut_belowCexMinimum_measuresTokenOutAndShowsMinimum() = runTest {
        cexMinimumIs("10")
        priceIs(tokenIn, "100")
        val fetch = mockk<FetchSwapQuotesUseCase> {
            coEvery { this@mockk(any(), any(), any(), any(), any(), any(), any()) } returns emptyList()
        }
        supportsEveryPair(fetch)
        val service = service(dex, cex, fetch = fetch)
        service.enter(BigDecimal.ONE, SwapAmountDirection.Out)
        advanceUntilIdle()

        coVerify { fetch(listOf(dex), tokenIn, tokenOut, BigDecimal.ONE, SwapAmountDirection.Out, any(), any()) }
        assertEquals("10", service.cexMinimumError())
    }

    @Test
    fun setAmountOut_providerLimitAndCexMinimum_theSmallerInDollarsIsShown() = runTest {
        // The provider limit is in tokenIn, the CEX minimum of $25 is 12.5 tokenOut
        assertEquals("40 pay", exactOutLimitShown(priceIn = "0.5", providerLimit = "40"))
        assertEquals("12.5 receive", exactOutLimitShown(priceIn = "2", providerLimit = "15"))
        assertEquals("12.5 receive", exactOutLimitShown(priceIn = "0", providerLimit = "15"))
    }

    private fun TestScope.exactOutLimitShown(priceIn: String, providerLimit: String): String {
        cexMinimumIs("10", "quickex" to "25")
        priceIs(tokenIn, priceIn)
        priceIs(tokenOut, "2")
        val fetch = mockk<FetchSwapQuotesUseCase> {
            coEvery { this@mockk(any(), any(), any(), any(), any(), any(), any()) } coAnswers {
                arg<(IMultiSwapProvider, Throwable) -> Unit>(6)
                    .invoke(cex, SwapDepositTooSmall(BigDecimal(providerLimit)))
                emptyList()
            }
        }
        supportsEveryPair(fetch)
        val service = service(cex, cexProvider("quickex"), fetch = fetch)
        service.enter(BigDecimal("7"), SwapAmountDirection.Out)
        advanceUntilIdle()

        val error = service.stateFlow.value.error as SwapDepositTooSmall
        return "${error.minValue.toPlainString()} ${if (error.belowCexThreshold) "receive" else "pay"}"
    }

    @Test
    fun disabledIdsChange_exactOutOnlySkippedCexLeft_showsItsMinimum() = runTest {
        cexMinimumIs("10", "quickex" to "25")
        val quote = providerQuote(cex, BigDecimal("15"), BigDecimal("15"))
        val fetch = mockk<FetchSwapQuotesUseCase> {
            coEvery { this@mockk(any(), any(), any(), any(), any(), any(), any()) } coAnswers {
                listOf(quote).filter { it.provider in firstArg<List<IMultiSwapProvider>>() }
            }
        }
        supportsEveryPair(fetch)
        val service = service(cex, cexProvider("quickex"), fetch = fetch)
        service.enter(BigDecimal("15"), SwapAmountDirection.Out)
        advanceUntilIdle()
        assertSame(cex, service.stateFlow.value.quote?.provider)

        disabledIds.value = setOf("cex")
        advanceUntilIdle()

        assertEquals("25", service.cexMinimumError())
    }

    @Test
    fun disabledIdsChange_exactOutProviderTurnedOffAndBackOn_isAskedAgain() = runTest {
        cexMinimumIs("10", "quickex" to "25")
        val quote = providerQuote(cex, BigDecimal("15"), BigDecimal("15"))
        val searchWithoutCex = CompletableDeferred<Unit>()
        val fetch = mockk<FetchSwapQuotesUseCase> {
            coEvery { this@mockk(any(), any(), any(), any(), any(), any(), any()) } coAnswers {
                if (cex in firstArg<List<IMultiSwapProvider>>()) {
                    listOf(quote)
                } else {
                    searchWithoutCex.await()
                    emptyList()
                }
            }
        }
        supportsEveryPair(fetch)
        val service = service(cex, cexProvider("quickex"), fetch = fetch)
        service.enter(BigDecimal("15"), SwapAmountDirection.Out)
        advanceUntilIdle()

        disabledIds.value = setOf("cex")
        advanceUntilIdle()
        val quoteWhileOff = service.stateFlow.value.quote
        disabledIds.value = emptySet()
        advanceUntilIdle()
        searchWithoutCex.complete(Unit)
        advanceUntilIdle()

        assertNull(quoteWhileOff)
        assertSame(cex, service.stateFlow.value.quote?.provider)
        assertNull(service.stateFlow.value.error)
    }

    @Test
    fun disabledIdsChange_exactOutCexTurnedOffDuringItsPairLookup_isNotShown() = runTest {
        cexMinimumIs("10")
        val lookup = CompletableDeferred<Unit>()
        val fetch = mockk<FetchSwapQuotesUseCase> {
            coEvery { this@mockk(any(), any(), any(), any(), any(), any(), any()) } returns emptyList()
            coEvery { findSupportedProviders(any(), any(), any(), any()) } coAnswers {
                lookup.await()
                firstArg<List<IMultiSwapProvider>>().map { FetchSwapQuotesUseCase.SupportedProvider(it, false) }
            }
        }
        val service = service(dex, cex, fetch = fetch)
        service.enter(BigDecimal.ONE, SwapAmountDirection.Out)
        advanceUntilIdle()

        disabledIds.value = setOf("cex")
        advanceUntilIdle()
        lookup.complete(Unit)
        advanceUntilIdle()

        assertTrue(service.stateFlow.value.error is NoExactOutSwapProvider)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
abstract class SwapQuoteServiceTestFixture {

    private val mainDispatcher = UnconfinedTestDispatcher()

    protected val tokenIn = mockk<Token> {
        every { blockchainType } returns BlockchainType.Ethereum
        every { type } returns TokenType.Native
        every { tokenQuery } returns TokenQuery(BlockchainType.Ethereum, TokenType.Native)
        every { decimals } returns 18
    }
    protected val tokenOut = mockk<Token> {
        every { blockchainType } returns BlockchainType.Ethereum
        every { type } returns TokenType.Eip20("0x1")
        every { tokenQuery } returns TokenQuery(BlockchainType.Ethereum, TokenType.Eip20("0x1"))
        every { decimals } returns 6
    }

    protected fun SwapQuoteService.enter(amount: BigDecimal, direction: SwapAmountDirection = SwapAmountDirection.In) {
        setTokenIn(tokenIn)
        setTokenOut(tokenOut)
        setAmount(amount, direction)
    }

    protected fun <T> TestScope.record(flow: Flow<T>): List<T> {
        val values = mutableListOf<T>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { flow.toList(values) }
        return values
    }

    protected fun mockProvider(
        providerId: String,
        quoteAmountOut: BigDecimal = BigDecimal.ONE,
        supports: Boolean = true,
    ): IMultiSwapProvider {
        val expectedTokenIn = tokenIn
        val expectedTokenOut = tokenOut

        return mockk(relaxed = true) {
            every { id } returns providerId
            coEvery { supports(expectedTokenIn, expectedTokenOut) } returns supports
            coEvery {
                fetchQuote(expectedTokenIn, expectedTokenOut, BigDecimal.ONE, any())
            } returns mockk(relaxed = true) {
                every { amountOut } returns quoteAmountOut
                every { tokenIn } returns expectedTokenIn
                every { tokenOut } returns expectedTokenOut
                every { amountIn } returns BigDecimal.ONE
            }
        }
    }

    @Before
    fun setUp() {
        // Set Main dispatcher to absorb any leaked exceptions from other test classes
        Dispatchers.setMain(mainDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkAll()
    }

    protected fun providerQuote(
        provider: IMultiSwapProvider,
        amountIn: BigDecimal,
        amountOut: BigDecimal,
        amountInMax: BigDecimal? = null,
    ): SwapProviderQuote = SwapProviderQuote(
        provider = provider,
        swapQuote = mockk(relaxed = true) {
            every { this@mockk.tokenIn } returns this@SwapQuoteServiceTestFixture.tokenIn
            every { this@mockk.tokenOut } returns this@SwapQuoteServiceTestFixture.tokenOut
            every { this@mockk.amountIn } returns amountIn
            every { this@mockk.amountOut } returns amountOut
            every { this@mockk.amountInMax } returns amountInMax
        },
    )

    protected fun routeQuote(provider: IMultiSwapProvider): SwapProviderQuote = mockk(relaxed = true) {
        every { this@mockk.provider } returns provider
    }

    protected fun routeWithLeg2Quotes(
        leg1Quote: SwapProviderQuote,
        leg2Quote: SwapProviderQuote,
    ) = MultiSwapRoute(
        intermediateCoin = mockk(),
        leg1Quotes = listOf(leg1Quote),
        leg2Quotes = listOf(leg2Quote),
        commissionReserve = BigDecimal.ZERO,
        selectedLeg1Quote = leg1Quote,
        selectedLeg2Quote = leg2Quote,
    )

    protected fun createRouteService(
        route: MultiSwapRoute,
        scheduler: TestCoroutineScheduler,
    ): SwapQuoteService {
        val resolver = mockk<MultiSwapRouteResolver> {
            coEvery { findRoute(any(), any(), any(), any(), any(), any()) } returns route
        }
        return createService(listOf(unsupportedDirectProvider()), scheduler, routeResolver = resolver)
    }

    protected fun unsupportedDirectProvider(): IMultiSwapProvider = mockk(relaxed = true) {
        every { id } returns "direct"
        coEvery { supports(tokenIn, tokenOut) } returns false
    }

    protected val stellarTrustlineActionResolver = mockk<StellarTrustlineActionResolver> {
        coEvery { resolve(any(), any()) } returns null
    }

    protected val addressHintResolver = mockk<SwapAddressHintResolver> {
        coEvery { resolve(any(), any(), any(), any(), any(), any()) } returns null
    }

    protected val fetchFixedRateQuoteUseCase = mockk<FetchFixedRateQuoteUseCase>(relaxed = true)

    private val assetFiatRateService = mockk<AssetFiatRateService> { every { rate(any(), any()) } returns null }
    protected val fiatCurrencyRateService = mockk<FiatCurrencyRateService> {
        coEvery { usdtToCurrencyRate("USD") } returns BigDecimal.ONE
    }

    /** Without a price no CEX is limited. */
    protected fun priceIs(token: Token, usd: String) {
        every { assetFiatRateService.rate(token, any()) } returns BigDecimal(usd)
    }

    protected fun supportsEveryPair(fetch: FetchSwapQuotesUseCase) {
        coEvery { fetch.findSupportedProviders(any(), any(), any(), any()) } answers {
            firstArg<List<IMultiSwapProvider>>().map { FetchSwapQuotesUseCase.SupportedProvider(it, false) }
        }
    }

    protected fun flagsWithMinimums(common: String, vararg own: Pair<String, String>) = FeatureFlags(
        cex = CexFlags(BigDecimal(common)),
        cexProviders = own.toMap().mapValues { CexProviderFlags(minAmountUsd = BigDecimal(it.value)) },
    )

    protected fun cexProvider(providerId: String, quoteAmountOut: BigDecimal = BigDecimal.ONE): IMultiSwapProvider =
        mockProvider(providerId, quoteAmountOut).also { every { it.isCex } returns true }

    protected fun createService(
        providers: List<IMultiSwapProvider>,
        scheduler: TestCoroutineScheduler,
        disabledIds: Set<String> = emptySet(),
        fetchSwapQuotesUseCase: FetchSwapQuotesUseCase? = null,
        routeResolver: MultiSwapRouteResolver? = null,
    ): SwapQuoteService = createService(
        providers = providers,
        scheduler = scheduler,
        disabledIdsFlow = MutableStateFlow(disabledIds),
        fetchSwapQuotesUseCase = fetchSwapQuotesUseCase,
        routeResolver = routeResolver,
    )

    protected fun createService(
        providers: List<IMultiSwapProvider>,
        scheduler: TestCoroutineScheduler,
        disabledIdsFlow: MutableStateFlow<Set<String>>,
        fetchSwapQuotesUseCase: FetchSwapQuotesUseCase? = null,
        routeResolver: MultiSwapRouteResolver? = null,
        flags: StateFlow<FeatureFlags> = MutableStateFlow(FeatureFlags()),
    ): SwapQuoteService {
        val dispatcher = StandardTestDispatcher(scheduler)
        val resolvedRouteResolver = routeResolver ?: mockk<MultiSwapRouteResolver>(relaxed = true) {
            coEvery { findRoute(any(), any(), any(), any(), any(), any()) } returns null
        }
        val repository = mockk<SwapProvidersRepository>(relaxed = true) {
            every { this@mockk.disabledIds } returns disabledIdsFlow
            every { isDisabled(any()) } answers {
                firstArg<String>() in disabledIdsFlow.value
            }
        }
        val registry = mockk<SwapProvidersRegistry>(relaxed = true) {
            every { allProviders } returns providers
            every { offer() } answers { SwapProvidersOffer(this@mockk, flags.value) }
            every { findById(any()) } answers {
                val id = firstArg<String>()
                providers.firstOrNull { it.id == id }
            }
        }
        return SwapQuoteService(
            resolvedRouteResolver,
            SwapQuoteFetchers(
                floating = fetchSwapQuotesUseCase ?: FetchSwapQuotesUseCase(mockk(relaxed = true)),
                fixedRate = fetchFixedRateQuoteUseCase,
            ),
            repository,
            registry,
            mockk(relaxed = true),
            TestDispatcherProvider(dispatcher, CoroutineScope(dispatcher)),
            stellarTrustlineActionResolver,
            addressHintResolver,
            CexMinimumAmount(
                assetFiatRateService,
                mockk { every { baseCurrency } returns Currency("USD", "$", 2) },
                fiatCurrencyRateService,
            ),
        )
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class SwapQuoteServiceInputMatchTest : SwapQuoteServiceTestFixture() {
    private val provider = mockProvider("provider")
    private var fetchCount = 0
    private val fetch = mockk<FetchSwapQuotesUseCase>(relaxed = true) {
        coEvery { this@mockk(any(), any(), any(), any(), any(), any(), any()) } coAnswers {
            if (fetchCount++ > 0) delay(1_000)
            listOf(providerQuote(provider, BigDecimal.ONE, BigDecimal("1.23456789")))
        }
    }

    private fun TestScope.quotedService(): SwapQuoteService =
        createService(listOf(provider), testScheduler, fetchSwapQuotesUseCase = fetch).also {
            it.enter(BigDecimal.ONE)
            advanceUntilIdle()
            assertTrue(it.stateFlow.value.quoteMatchesInput)
        }

    @Test
    fun setAmount_changedAmount_doesNotMatchUntilAnswer() = runTest {
        val service = quotedService()

        service.setAmount(BigDecimal("2"), SwapAmountDirection.In)
        advanceTimeBy(500)
        assertTrue(service.stateFlow.value.quoting)
        assertFalse(service.stateFlow.value.quoteMatchesInput)

        advanceUntilIdle()
        assertTrue(service.stateFlow.value.quoteMatchesInput)
    }

    @Test
    fun setAmount_followsRate_keepsShownQuoteWhileQuoting() = runTest {
        val service = quotedService()

        service.setAmount(BigDecimal("2"), SwapAmountDirection.In, followsRate = true)
        advanceTimeBy(500)
        assertTrue(service.stateFlow.value.quoting)
        assertTrue(service.stateFlow.value.quoteMatchesInput)

        advanceUntilIdle()
        assertFalse(service.stateFlow.value.quoting)
        assertEquals(BigDecimal("2"), service.stateFlow.value.amountIn)
    }

    @Test
    fun setAmount_followsRateAfterPairChange_doesNotMatch() = runTest {
        val service = quotedService()
        service.setTokenOut(mockk(relaxed = true))

        service.setAmount(BigDecimal("2"), SwapAmountDirection.In, followsRate = true)

        assertFalse(service.stateFlow.value.quoteMatchesInput)
    }

    @Test
    fun reQuote_sameInput_matchesWhileQuoting() = runTest {
        val service = quotedService()

        service.reQuote()
        advanceTimeBy(500)

        assertTrue(service.stateFlow.value.quoting)
        assertTrue(service.stateFlow.value.quoteMatchesInput)
    }

    @Test
    fun setSwapSettings_sameAmount_doesNotMatchWhileQuoting() = runTest {
        val service = quotedService()

        service.setSwapSettings(mapOf("slippage" to BigDecimal.ONE))
        advanceTimeBy(500)

        assertTrue(service.stateFlow.value.quoting)
        assertFalse(service.stateFlow.value.quoteMatchesInput)
    }

    @Test
    fun setTokenOut_otherToken_doesNotMatch() = runTest {
        val service = quotedService()

        service.setTokenOut(mockk(relaxed = true))

        assertFalse(service.stateFlow.value.quoteMatchesInput)
    }

    @Test
    fun switchPairs_quoteForCurrentInput_movesAmountOutRoundedDownToNewDecimals() = runTest {
        val service = quotedService()

        assertEquals(BigDecimal("1.234567"), service.switchPairs())
        assertEquals(BigDecimal("1.234567"), service.stateFlow.value.amountIn)
    }

    @Test
    fun switchPairs_duringCalculationAfterEdit_movesNothing() = runTest {
        val service = quotedService()
        service.setAmount(BigDecimal("2"), SwapAmountDirection.In)

        assertNull(service.switchPairs())
        assertNull(service.stateFlow.value.amountIn)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class SwapQuoteServiceAmountLimitTest : SwapQuoteServiceTestFixture() {

    private fun failingProvider(providerId: String, error: Throwable) = mockk<IMultiSwapProvider>(relaxed = true) {
        every { id } returns providerId
        coEvery { supports(tokenIn, tokenOut) } returns true
        coEvery { fetchQuote(tokenIn, tokenOut, any(), any()) } throws error
    }

    @Test
    fun setAmount_twoEnabledProviderMaximums_keepsLargest() = runTest {
        val service = createService(
            listOf(
                failingProvider("large", SwapAmountOutOfRange(BigDecimal("8"))),
                failingProvider("small", SwapAmountOutOfRange(BigDecimal("5"))),
            ),
            testScheduler,
        )

        service.enter(BigDecimal.TEN)
        advanceUntilIdle()

        assertEquals(BigDecimal("8"), (service.stateFlow.value.error as? SwapAmountOutOfRange)?.maxValue)
    }

    @Test
    fun setAmount_disabledProviderMaximum_ignored() = runTest {
        val service = createService(
            providers = listOf(
                failingProvider("enabled", SwapAmountOutOfRange(BigDecimal("5"))),
                failingProvider("disabled", SwapAmountOutOfRange(BigDecimal("100"))),
            ),
            scheduler = testScheduler,
            disabledIds = setOf("disabled"),
        )

        service.enter(BigDecimal.TEN)
        advanceUntilIdle()

        assertEquals(BigDecimal("5"), (service.stateFlow.value.error as? SwapAmountOutOfRange)?.maxValue)
    }

    @Test
    fun setAmount_exactOutProviderMinimumWithoutQuotes_keepsMinimum() = runTest {
        val error = exactOutErrorAfter(SwapDepositTooSmall(BigDecimal.TEN))

        assertEquals(BigDecimal.TEN, (error as? SwapDepositTooSmall)?.minValue)
    }

    @Test
    fun setAmount_exactOutProviderMaximumWithoutQuotes_keepsMaximum() = runTest {
        val error = exactOutErrorAfter(SwapAmountOutOfRange(BigDecimal("3")))

        assertEquals(BigDecimal("3"), (error as? SwapAmountOutOfRange)?.maxValue)
    }

    @Test
    fun disabledIdsChange_exactOutUnrelatedProviderDisabled_keepsMinimum() = runTest {
        val disabledIds = MutableStateFlow(emptySet<String>())
        val service = exactOutServiceWithMinimum(disabledIds)

        disabledIds.value = setOf("other")
        advanceUntilIdle()

        assertEquals(BigDecimal.TEN, (service.stateFlow.value.error as? SwapDepositTooSmall)?.minValue)
    }

    @Test
    fun disabledIdsChange_exactOutProviderOfMinimumDisabled_dropsMinimum() = runTest {
        val disabledIds = MutableStateFlow(emptySet<String>())
        val service = exactOutServiceWithMinimum(disabledIds)

        disabledIds.value = setOf("provider")
        advanceUntilIdle()

        assertTrue(service.stateFlow.value.error is NoExactOutSwapProvider)
    }

    private fun TestScope.exactOutServiceWithMinimum(disabledIds: MutableStateFlow<Set<String>>): SwapQuoteService {
        val provider = mockProvider("provider")
        val service = createService(
            providers = listOf(provider, mockProvider("other")),
            scheduler = testScheduler,
            disabledIdsFlow = disabledIds,
            fetchSwapQuotesUseCase = failingFetch(provider, SwapDepositTooSmall(BigDecimal.TEN)),
        )
        service.enter(BigDecimal.ONE, SwapAmountDirection.Out)
        advanceUntilIdle()
        assertTrue(service.stateFlow.value.error is SwapDepositTooSmall)
        return service
    }

    private fun failingFetch(provider: IMultiSwapProvider, providerError: Throwable) =
        mockk<FetchSwapQuotesUseCase> {
            coEvery { this@mockk(any(), any(), any(), any(), any(), any(), any()) } coAnswers {
                arg<(IMultiSwapProvider, Throwable) -> Unit>(6).invoke(provider, providerError)
                emptyList()
            }
        }

    private fun TestScope.exactOutErrorAfter(providerError: Throwable): Throwable? {
        val provider = mockProvider("provider")
        val fetch = failingFetch(provider, providerError)
        val service = createService(listOf(provider), testScheduler, fetchSwapQuotesUseCase = fetch)
        service.enter(BigDecimal.ONE, SwapAmountDirection.Out)
        advanceUntilIdle()
        return service.stateFlow.value.error
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class SwapQuoteServiceProviderToggleTest : SwapQuoteServiceTestFixture() {
    private val provider = mockProvider("provider")
    private val disabledIds = MutableStateFlow(setOf("provider"))
    private val fetch = mockk<FetchSwapQuotesUseCase>(relaxed = true) {
        coEvery { this@mockk(any(), any(), any(), any(), any(), any(), any()) } returns
            listOf(providerQuote(provider, BigDecimal.ONE, BigDecimal.ONE))
    }

    @Test
    fun disabledIdsChange_exactOutProviderEnabledWhilePickResolves_keepsPick() = runTest {
        val first = mockProvider("first")
        val picked = mockProvider("picked")
        val gate = CompletableDeferred<Unit>()
        var lookupBlocks = false
        coEvery { stellarTrustlineActionResolver.resolve(any(), tokenOut) } coAnswers {
            // Models a blocking HTTP call that does not observe cancellation
            if (lookupBlocks) withContext(NonCancellable) { gate.await() }
            null
        }
        val fetchEnabled = mockk<FetchSwapQuotesUseCase> {
            coEvery { this@mockk(any(), any(), any(), any(), any(), any(), any()) } coAnswers {
                firstArg<List<IMultiSwapProvider>>().map { providerQuote(it, BigDecimal.ONE, BigDecimal.ONE) }
            }
        }
        disabledIds.value = setOf("provider")
        val service = createService(listOf(first, picked, provider), testScheduler, disabledIds, fetchEnabled)
        service.enter(BigDecimal.ONE, SwapAmountDirection.Out)
        advanceUntilIdle()
        lookupBlocks = true

        service.setAmount(BigDecimal.ONE, SwapAmountDirection.Out)
        advanceTimeBy(1_000)
        val pickedQuote = service.stateFlow.value.quotes.first { it.provider == picked }
        service.selectQuote(pickedQuote, SwapQuoteSelectionTarget.Primary)
        disabledIds.value = emptySet()
        advanceUntilIdle()
        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals("picked", service.stateFlow.value.quote?.provider?.id)
        assertFalse(service.stateFlow.value.quoting)
    }

    @Test
    fun disabledIdsChange_exactOutSecondProviderEnabledDuringRefetch_keepsPick() = runTest {
        val first = mockProvider("first")
        val picked = mockProvider("picked")
        val lookupGate = CompletableDeferred<Unit>()
        val fetchGate = CompletableDeferred<Unit>()
        var lookupBlocks = false
        var fetchBlocks = false
        coEvery { stellarTrustlineActionResolver.resolve(any(), tokenOut) } coAnswers {
            if (lookupBlocks) withContext(NonCancellable) { lookupGate.await() }
            null
        }
        val fetchEnabled = mockk<FetchSwapQuotesUseCase> {
            coEvery { this@mockk(any(), any(), any(), any(), any(), any(), any()) } coAnswers {
                if (fetchBlocks) fetchGate.await()
                firstArg<List<IMultiSwapProvider>>().map { providerQuote(it, BigDecimal.ONE, BigDecimal.ONE) }
            }
        }
        disabledIds.value = setOf("provider", "other")
        val providers = listOf(first, picked, provider, mockProvider("other"))
        val service = createService(providers, testScheduler, disabledIds, fetchEnabled)
        service.enter(BigDecimal.ONE, SwapAmountDirection.Out)
        advanceUntilIdle()
        lookupBlocks = true

        service.setAmount(BigDecimal.ONE, SwapAmountDirection.Out)
        advanceTimeBy(1_000)
        val pickedQuote = service.stateFlow.value.quotes.first { it.provider == picked }
        service.selectQuote(pickedQuote, SwapQuoteSelectionTarget.Primary)
        fetchBlocks = true
        disabledIds.value = setOf("other")
        advanceUntilIdle()
        disabledIds.value = emptySet()
        advanceUntilIdle()
        fetchGate.complete(Unit)
        lookupGate.complete(Unit)
        advanceUntilIdle()

        assertEquals("picked", service.stateFlow.value.quote?.provider?.id)
        assertFalse(service.stateFlow.value.quoting)
    }

    @Test
    fun disabledIdsChange_providerEnabledAfterError_resolvesTrustlineStep() = runTest {
        val action = mockk<ISwapProviderAction>()
        coEvery { stellarTrustlineActionResolver.resolve(provider, tokenOut) } returns action
        val service = createService(listOf(provider), testScheduler, disabledIds, fetch)
        service.enter(BigDecimal.ONE)
        advanceUntilIdle()
        assertNotNull(service.stateFlow.value.error)

        disabledIds.value = emptySet()
        advanceUntilIdle()

        val state = service.stateFlow.value
        assertEquals("provider", state.quote?.provider?.id)
        assertSame(action, state.tokenOutAction)
        assertFalse(state.quoting)
    }

    @Test
    fun disabledIdsChange_providerDisabledAgainDuringCachedTrustlineLookup_notPublished() = runTest {
        coEvery { stellarTrustlineActionResolver.resolve(provider, tokenOut) } coAnswers {
            delay(1_000)
            null
        }
        val service = createService(listOf(provider), testScheduler, disabledIds, fetch)
        service.enter(BigDecimal.ONE, SwapAmountDirection.Out)
        advanceUntilIdle()
        assertTrue(service.stateFlow.value.error is NoExactOutSwapProvider)

        disabledIds.value = emptySet()
        advanceTimeBy(500)
        disabledIds.value = setOf("provider")
        advanceUntilIdle()

        assertNotPublished(service.stateFlow.value)
    }

    @Test
    fun disabledIdsChange_providerDisabledDuringQuotationTrustlineLookup_notPublished() = runTest {
        coEvery { stellarTrustlineActionResolver.resolve(provider, tokenOut) } coAnswers {
            delay(1_000)
            null
        }
        disabledIds.value = emptySet()
        val service = createService(listOf(provider), testScheduler, disabledIds, fetch)
        service.enter(BigDecimal.ONE, SwapAmountDirection.Out)
        advanceTimeBy(1_000)
        assertTrue(service.stateFlow.value.quoting)

        disabledIds.value = setOf("provider")
        advanceUntilIdle()

        assertNotPublished(service.stateFlow.value)
    }

    private fun assertNotPublished(state: SwapQuoteService.State) {
        assertNull(state.quote)
        assertTrue(state.error is NoExactOutSwapProvider)
        assertFalse(state.quoting)
    }

    @Test
    fun disabledIdsChange_unselectedProviderDisabled_reportsDisabledProviders() = runTest {
        val other = mockProvider("other")
        disabledIds.value = emptySet()
        val service = createService(listOf(provider, other), testScheduler, disabledIds, fetch)
        service.enter(BigDecimal.ONE)
        advanceUntilIdle()
        assertFalse(service.stateFlow.value.hasDisabledProviders)

        disabledIds.value = setOf("other")
        advanceUntilIdle()

        assertTrue(service.stateFlow.value.hasDisabledProviders)
        assertEquals("provider", service.stateFlow.value.quote?.provider?.id)
    }
}
