package cash.p.terminal.modules.multiswap

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import cash.p.terminal.core.usecase.FetchFixedRateQuoteUseCase
import cash.p.terminal.core.usecase.SwapQuoteFetchers
import cash.p.terminal.modules.multiswap.action.ISwapProviderAction
import cash.p.terminal.modules.multiswap.providers.IFixedRateSwapProvider
import cash.p.terminal.modules.multiswap.providers.IMultiSwapProvider
import cash.p.terminal.modules.multiswap.providers.SwapProvidersOffer
import cash.p.terminal.modules.multiswap.providers.SwapProvidersRegistry
import cash.p.terminal.modules.multiswap.providers.SwapProvidersRepository
import cash.p.terminal.modules.multiswap.providers.backendswap.BackendSwapProvidersRepository
import cash.p.terminal.wallet.Token
import io.horizontalsystems.core.DispatcherProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.cancellation.CancellationException
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import co.touchlab.kermit.Logger

private val logger = Logger.withTag("SwapQuoteService")

enum class SwapQuoteSelectionTarget { Primary, RouteLeg2 }

/** Whether the shown floating quote could be swapped at a fixed rate. */
sealed interface FixedRateOffer {
    /** There is no floating quote to compare with, or the fixed rate is already on. */
    data object None : FixedRateOffer
    data class NotInProvider(val title: String) : FixedRateOffer
    data object NotForPair : FixedRateOffer
    data object NotForAmount : FixedRateOffer
    data object Checking : FixedRateOffer

    /** Positive [differencePercent]: the fixed rate gives less than the floating one. */
    data class Available(val differencePercent: BigDecimal) : FixedRateOffer
}

class SwapQuoteService(
    private val routeResolver: MultiSwapRouteResolver,
    private val quoteFetchers: SwapQuoteFetchers,
    private val swapProvidersRepository: SwapProvidersRepository,
    private val swapProvidersRegistry: SwapProvidersRegistry,
    private val backendSwapProvidersRepository: BackendSwapProvidersRepository,
    private val dispatcherProvider: DispatcherProvider,
    private val stellarTrustlineActionResolver: StellarTrustlineActionResolver,
    private val addressHintResolver: SwapAddressHintResolver,
    private val cexMinimumAmount: CexMinimumAmount,
) {
    private companion object {
        const val DEBOUNCE_INPUT_IN_MSEC = 300L
        const val DEBOUNCE_INPUT_OUT_MSEC = 600L
        const val PROVIDER_START_TIMEOUT_MSEC = 15_000L
    }

    private var runQuotationJob: Job? = null

    private val providersOffer = swapProvidersRegistry.offer()

    private val allProviders: List<IMultiSwapProvider>
        get() = providersOffer.providers

    val providers: List<IMultiSwapProvider> get() = allProviders

    private val enabledProviders: List<IMultiSwapProvider>
        get() = allProviders.filterNot { swapProvidersRepository.isDisabled(it.id) }

    private val disabledByUserProviders: List<IMultiSwapProvider>
        get() = allProviders.filter { swapProvidersRepository.isDisabled(it.id) }

    fun findProviderById(id: String): IMultiSwapProvider? =
        swapProvidersRegistry.findById(id)

    private var amount: BigDecimal? = null
    private var direction = SwapAmountDirection.In
    private var tokenIn: Token? = null
    private var tokenOut: Token? = null
    private var quoting = false
    private var quotes: List<SwapProviderQuote> = listOf()
    private var preferredProvider: IMultiSwapProvider? = null

    /** Null: the rate is floating. */
    private var fixedRateProvider: IFixedRateSwapProvider? = null
    private var error by mutableStateOf<Throwable?>(null)
    private var quote: SwapProviderQuote? = null
    private var multiSwapRoute: MultiSwapRoute? = null
    private var tokenOutAction: ISwapProviderAction? = null
    private var addressHint: SwapAddressHint? = null
    private var addressLookup = false
    private var quotedInput: QuoteInput? = null

    private var lastCexCheck: CexAmountCheck? = null
    private val limitedByAmount: Boolean
        get() = error.isAmountLimit || enabledProviders.any { lastCexCheck?.unmetMinimum(it) != null }

    private val currentInput: QuoteInput?
        get() = quoteInput(tokenIn, tokenOut, amount, direction, fixedRateProvider)

    private val quoteMatchesInput: Boolean
        get() = quote != null && quotedInput == currentInput

    /**
     * Another address type on the same blockchain may still have a swap, so the error is not final while quoting.
     * The hint knows floating quotes only, so it would hide why there is no fixed rate.
     */
    private val otherAddressTypeMayFit: Boolean
        get() {
            val out = tokenOut ?: return false
            return fixedRateProvider == null &&
                noQuotes &&
                out.hasAlternativeAddressTypes &&
                !settings.hasCustomRecipient(out)
        }

    /** Exact out has no route fallback: any error there means that no provider quoted the amount. */
    private val noQuotes: Boolean
        get() = if (direction == SwapAmountDirection.Out) error != null else error.meansNoProviders

    private val _stateFlow = MutableStateFlow(
        State(
            amountIn = null,
            tokenIn = tokenIn,
            tokenOut = tokenOut,
            quoting = quoting,
            quotes = quotes,
            preferredProvider = preferredProvider,
            quote = quote,
            error = error,
            multiSwapRoute = multiSwapRoute,
            direction = direction,
            requestedAmountOut = null,
            amountInMax = null,
            tokenOutAction = tokenOutAction,
        )
    )
    val stateFlow = _stateFlow.asStateFlow()

    private val _searchingOtherOptions = MutableStateFlow(false)

    /** There is no direct swap and the search goes on. Not in [State]: each of those restarts the quote timer. */
    val searchingOtherOptions = _searchingOtherOptions.asStateFlow()

    private val coroutineScope = CoroutineScope(dispatcherProvider.io + SupervisorJob())
    private val fixedRateQuotes = FixedRateQuotes(quoteFetchers.fixedRate, providersOffer, coroutineScope)

    /** Not in [State]: each of those restarts the quote timer. */
    val fixedRateOffer = fixedRateQuotes.offer
    private var quotingJob: Job? = null

    /** The job whose chosen quote still resolves its token-out step; a newer user choice supersedes it. */
    private var publicationJob: Job? = null
    private val publicationInFlight: Boolean
        get() = publicationJob?.isActive == true
    private var settings: Map<String, Any?> = mapOf()
    val swapSettings: Map<String, Any?>
        get() = settings
    private var previousDisabledIds = swapProvidersRepository.disabledIds.value

    fun clear() {
        coroutineScope.cancel()
    }

    init {
        coroutineScope.launch {
            swapProvidersRepository.disabledIds
                .drop(1)
                .collect { disabledIds ->
                    onDisabledProvidersChanged(disabledIds)
                }
        }
    }

    private fun onDisabledProvidersChanged(disabledIds: Set<String>) {
        val newlyEnabledIds = previousDisabledIds - disabledIds
        previousDisabledIds = disabledIds
        val fixedProvider = fixedRateProvider
        if (fixedProvider != null) {
            // The cached quotes of the other providers are floating, none of them may replace the fixed one
            if (swapProvidersRepository.isDisabled(fixedProvider.id)) changeFixedRateProvider(null)
            recalculate()
            return
        }
        if (direction == SwapAmountDirection.Out &&
            newlyEnabledIds.any { id -> quotes.none { it.provider.id == id } }
        ) {
            // The shown quote may lag behind the user's pick, so it only fills a missing preference
            preferredProvider = preferredProvider ?: quote?.provider
            recalculate()
            return
        }
        if (multiSwapRoute != null) {
            // Quotes belong to leg 1 of the route, they cannot be reused as direct quotes
            recalculate()
            return
        }
        if (publicationInFlight) {
            // Its provider may be the one just turned off: the choice is made again
            recalculate()
            return
        }

        val enabledQuotes = quotes.filterNot {
            swapProvidersRepository.isDisabled(it.provider.id)
        }
        val currentProviderId = quote?.provider?.id
        val currentStillEnabled = enabledQuotes.any { it.provider.id == currentProviderId }

        when {
            currentStillEnabled -> emitState()
            enabledQuotes.isNotEmpty() -> publishCachedQuote(enabledQuotes.first())
            // The limit does not say which provider set it, so it is asked again from the enabled ones
            direction == SwapAmountDirection.Out && limitedByAmount -> recalculate(clearQuotes = true)
            direction == SwapAmountDirection.Out -> dropExactOutQuote()
            else -> recalculate()
        }
    }

    private fun dropExactOutQuote() {
        quote = null
        error = if (quoting) null else NoExactOutSwapProvider()
        multiSwapRoute = null
        addressHint = null
        addressLookup = !quoting && otherAddressTypeMayFit
        emitState()
        if (addressLookup) {
            quotingJob?.cancel()
            quotingJob = coroutineScope.launch { findAddressHint() }
        }
    }

    private fun publishCachedQuote(cached: SwapProviderQuote) {
        error = null
        multiSwapRoute = null
        if (quoting && !publicationInFlight) {
            // The quotation in flight resolves the token-out step when it lands
            quote = cached
            emitState()
            return
        }
        val input = currentInput ?: return
        quoting = true
        addressHint = null
        addressLookup = false
        emitState()
        quotingJob?.cancel()
        quotingJob = coroutineScope.launch {
            if (publishQuote(cached, input)) emitState()
        }
        // A pick made before the coroutine starts must already see this publication
        publicationJob = quotingJob
    }

    /**
     * False when the input changed or the provider was turned off meanwhile: the resolver may outlive
     * cancellation, its result must not land.
     */
    private suspend fun publishQuote(selected: SwapProviderQuote?, input: QuoteInput): Boolean {
        publicationJob = currentCoroutineContext()[Job]
        val action = selected?.let { stellarTrustlineActionResolver.resolve(it.provider, input.tokenOut) }
        currentCoroutineContext().ensureActive()
        publicationJob = null
        if (input != currentInput) return false
        if (selected != null && swapProvidersRepository.isDisabled(selected.provider.id)) {
            recalculate()
            return false
        }
        quote = selected
        tokenOutAction = action
        quotedInput = input
        quoting = false
        return true
    }

    /** A new quotation whose result must not be mistaken for a refresh of the shown quote. */
    private fun recalculate(clearQuotes: Boolean = false) {
        quotedInput = null
        runQuotation(clearQuotes)
    }

    private fun emitState() {
        _stateFlow.update {
            val errorMayBeReplaced = otherAddressTypeMayFit
            val quoting = quoting || (addressLookup && errorMayBeReplaced)
            State(
                amountIn = when (direction) {
                    SwapAmountDirection.In -> amount
                    SwapAmountDirection.Out -> quote?.amountIn
                },
                tokenIn = tokenIn,
                tokenOut = tokenOut,
                quoting = quoting,
                quotes = quotes,
                preferredProvider = preferredProvider,
                quote = quote,
                error = error.takeUnless { quoting && errorMayBeReplaced },
                multiSwapRoute = multiSwapRoute,
                direction = direction,
                requestedAmountOut = amount.takeIf { direction == SwapAmountDirection.Out },
                amountInMax = quote?.amountInMax,
                tokenOutAction = tokenOutAction,
                addressHint = addressHint.takeIf { errorMayBeReplaced },
                quoteMatchesInput = quoteMatchesInput,
                hasDisabledProviders = disabledByUserProviders.isNotEmpty(),
                fixedRateEnabled = fixedRateProvider != null,
            )
        }
        if (!_stateFlow.value.quoting) _searchingOtherOptions.value = false
        fixedRateQuotes.updateOffer(
            floatingQuote = quote.takeIf { fixedRateProvider == null },
            input = quotedInput.takeIf { quoteMatchesInput },
            twoStepRoute = multiSwapRoute != null,
        )
    }

    suspend fun start() = withContext(dispatcherProvider.io) {
        backendSwapProvidersRepository.refresh()
        coroutineScope {
            allProviders.forEach { launch { startProvider(it) } }
        }
    }

    // Same limit for every provider: a slow catalog must not hold back the others.
    private suspend fun startProvider(provider: IMultiSwapProvider) {
        try {
            withTimeoutOrNull(PROVIDER_START_TIMEOUT_MSEC) { provider.start() }
                ?: logger.d { "start of ${provider.id} exceeded $PROVIDER_START_TIMEOUT_MSEC ms" }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            logger.d(e) { "error on starting ${provider.id}" }
        }
    }

    private fun runQuotation(clearQuotes: Boolean = false) {
        // A pending debounced quotation would only ask for the same input again
        runQuotationJob?.cancel()
        quotingJob?.cancel()
        quoting = false
        if (clearQuotes) {
            dropQuotes()
        }
        error = null
        addressHint = null
        addressLookup = false
        _searchingOtherOptions.value = false

        if (clearQuotes) {
            emitState()
        }

        val tokenIn = tokenIn
        val tokenOut = tokenOut
        val amount = amount
        val direction = direction

        if (tokenIn != null && tokenOut != null) {
            quotingJob = coroutineScope.launch {
                if (amount != null && amount > BigDecimal.ZERO) {
                    quoting = true
                    emitState()

                    val fixedProvider = fixedRateProvider
                    val input = QuoteInput(tokenIn, tokenOut, amount, direction, fixedProvider?.id)
                    val cexCheck = checkCexMinimums(tokenIn, tokenOut, amount, direction)
                    lastCexCheck = cexCheck
                    val fixedRateRequest = fixedProvider?.let { async { fetchFixedRate(it, input, cexCheck) } }
                    val newQuotes = quoteFetchers.floating(
                        providers = cexCheck.quotable(
                            if (direction == SwapAmountDirection.Out) enabledProviders else allProviders
                        ),
                        tokenIn = tokenIn,
                        tokenOut = tokenOut,
                        amount = amount,
                        direction = direction,
                        settings = settings,
                        onProviderError = ::onProviderError,
                    )
                    val fixedRate = fixedRateRequest?.await()
                    if (input != currentInput) {
                        return@launch // ignore outdated quotes
                    }
                    quotes = newQuotes

                    val enabledQuotes = newQuotes.filterNot {
                        swapProvidersRepository.isDisabled(it.provider.id)
                    }

                    val selected = if (fixedProvider != null && fixedRate != null) {
                        selectFixedRate(fixedProvider, fixedRate)
                    } else if (enabledQuotes.isEmpty()) {
                        if (direction == SwapAmountDirection.In) {
                            tryFallbackToMultiSwapRoute(
                                tokenIn,
                                tokenOut,
                                amount,
                                noDirectProviders = true,
                                cexCheck = cexCheck,
                            )
                            multiSwapRoute?.let { route ->
                                // The picker switches the first leg of the route, so it must list leg 1 quotes
                                quotes = route.leg1Quotes
                            }
                            multiSwapRoute?.selectedLeg1Quote
                        } else {
                            multiSwapRoute = null
                            error = exactOutLimit(cexCheck, tokenIn, tokenOut) ?: NoExactOutSwapProvider()
                            null
                        }
                    } else {
                        error = null
                        multiSwapRoute = null
                        preferredProvider
                            ?.let { provider -> enabledQuotes.find { it.provider == provider } }
                            ?: enabledQuotes.firstOrNull()
                    }

                    val preferenceQuoted = fixedProvider != null || quotes.any { it.provider == preferredProvider }
                    if (preferredProvider != null && !preferenceQuoted) {
                        preferredProvider = null
                    }

                    if (!publishQuote(selected, input)) return@launch
                    if (otherAddressTypeMayFit) findAddressHint() else emitState()
                } else {
                    // Amount is null or zero - clear quotes, don't set error yet
                    dropQuotes()
                    emitState()
                }
            }
        } else {
            // Tokens are null - clear quotes
            dropQuotes()
            emitState()
        }
    }

    private fun dropQuotes() {
        quotes = listOf()
        quote = null
        multiSwapRoute = null
        tokenOutAction = null
    }

    private suspend fun fetchFixedRate(
        provider: IFixedRateSwapProvider,
        input: QuoteInput,
        cexCheck: CexAmountCheck,
    ): Result<SwapProviderQuote> {
        if (cexCheck.unmetMinimum(provider) == null) return fixedRateQuotes.fetch(provider, input)
        // Another CEX may have a smaller minimum, but only this one is asked for the fixed rate
        val cex = cheapestSkippedCex(listOf(provider), cexCheck, input.tokenIn, input.tokenOut, input.direction)
        return Result.failure(cexCheck.minimumError(cex) ?: SwapRouteNotFound())
    }

    private fun selectFixedRate(
        provider: IFixedRateSwapProvider,
        fixedRate: Result<SwapProviderQuote>,
    ): SwapProviderQuote? {
        val fixedQuote = fixedRate.getOrNull()
        quotes = (quotes.filterNot { it.provider.id == provider.id } + listOfNotNull(fixedQuote))
            .sortedByBest(direction)
        multiSwapRoute = null
        error = fixedRate.exceptionOrNull()
        return fixedQuote
    }

    private suspend fun findAddressHint() {
        addressLookup = true
        _searchingOtherOptions.value = true
        emitState()

        val hint = resolveAddressHint()
        currentCoroutineContext().ensureActive()

        addressHint = hint
        addressLookup = false
        emitState()
    }

    private suspend fun resolveAddressHint(): SwapAddressHint? {
        val tokenIn = tokenIn ?: return null
        val tokenOut = tokenOut ?: return null
        val amount = amount?.takeIf { it > BigDecimal.ZERO } ?: return null
        val providers = checkCexMinimums(tokenIn, tokenOut, amount, direction).quotable(enabledProviders)

        return addressHintResolver.resolve(providers, tokenIn, tokenOut, amount, direction, settings)
    }

    private suspend fun tryFallbackToMultiSwapRoute(
        tokenIn: Token,
        tokenOut: Token,
        amountIn: BigDecimal,
        noDirectProviders: Boolean,
        cexCheck: CexAmountCheck,
    ) {
        _searchingOtherOptions.value = true
        val route = routeResolver.findRoute(
            cexCheck.quotable(enabledProviders),
            tokenIn,
            tokenOut,
            amountIn,
            settings,
            preferredProvider,
        )
        if (route != null) {
            multiSwapRoute = route
            error = null
        } else {
            val cex = cheapestSkippedCex(enabledProviders, cexCheck, tokenIn, tokenOut, SwapAmountDirection.In)
            val emptyResultError = error.withCexMinimum(cexCheck.minimumError(cex))
                ?: resolveEmptyResultError(tokenIn, tokenOut, noDirectProviders)
            // Not before the lookup: the shown leg 1 quote is only readable together with its route
            multiSwapRoute = null
            error = emptyResultError
        }
    }

    /** Limits of providers the user turned off do not tell what amount would work. */
    private fun onProviderError(provider: IMultiSwapProvider, e: Throwable) {
        if (!e.isAmountLimit) {
            // The message may carry the request URL with the provider's API key
            logger.d { "fetchQuoteError ${provider.id}: ${e::class.simpleName}" }
            return
        }
        if (swapProvidersRepository.isDisabled(provider.id)) return
        error = mergeAmountLimits(error, e)
    }

    /** Measured in the token of the field the user types into. */
    private suspend fun checkCexMinimums(
        tokenIn: Token,
        tokenOut: Token,
        amount: BigDecimal,
        direction: SwapAmountDirection,
    ): CexAmountCheck = when (direction) {
        SwapAmountDirection.In -> cexMinimumAmount.check(tokenIn, amount, providersOffer)
        SwapAmountDirection.Out -> cexMinimumAmount.check(tokenOut, amount, providersOffer)
    }

    /** The one of [candidates] with the smallest minimum among those that serve the pair but were not asked. */
    private suspend fun cheapestSkippedCex(
        candidates: List<IMultiSwapProvider>,
        cexCheck: CexAmountCheck,
        tokenIn: Token,
        tokenOut: Token,
        direction: SwapAmountDirection,
    ): IMultiSwapProvider? {
        val skippedCex = candidates.filter { cexCheck.unmetMinimum(it) != null }
        if (skippedCex.isEmpty()) return null
        return quoteFetchers.floating.findSupportedProviders(skippedCex, tokenIn, tokenOut, direction)
            .map { it.provider }
            // May be turned off during the lookup
            .filterNot { swapProvidersRepository.isDisabled(it.id) }
            .minByOrNull { cexCheck.unmetMinimum(it) ?: BigDecimal.ZERO }
    }

    private fun CexAmountCheck.minimumError(provider: IMultiSwapProvider?): SwapDepositTooSmall? =
        provider?.let(::unmetMinimum)?.let { SwapDepositTooSmall(it, belowCexThreshold = true) }

    private suspend fun exactOutLimit(cexCheck: CexAmountCheck, tokenIn: Token, tokenOut: Token): Throwable? {
        val cex = cheapestSkippedCex(enabledProviders, cexCheck, tokenIn, tokenOut, SwapAmountDirection.Out)
        val cexError = cexCheck.minimumError(cex)
        val providerLimit = error as? SwapDepositTooSmall
        if (cex == null || providerLimit == null) return error.withCexMinimum(cexError)
        // The provider limit is in the pay coin and cexError in the receive coin: only their worth is comparable
        val limitCheck = cexMinimumAmount.check(tokenIn, providerLimit.minValue, providersOffer)
        return if (limitCheck.unmetMinimum(cex) != null) providerLimit else cexError
    }

    private suspend fun resolveEmptyResultError(
        tokenIn: Token,
        tokenOut: Token,
        noDirectProviders: Boolean,
    ): Throwable = when {
        !noDirectProviders -> SwapRouteNotFound()
        disabledByUserProviders.isEmpty() -> NoSupportedSwapProvider()
        quoteFetchers.floating
            .findSupportedProviders(disabledByUserProviders, tokenIn, tokenOut)
            .isNotEmpty() -> NoEnabledSwapProvider()
        else -> NoSupportedSwapProvider()
    }

    /** Drops the user's provider choice so the next quotation picks the best quote again. */
    fun clearPreferredProvider() {
        preferredProvider = null
    }

    /** [followsRate]: the amount moved with the coin rate, so the shown quote stays until the new one lands. */
    fun setAmount(value: BigDecimal?, direction: SwapAmountDirection, followsRate: Boolean = false) {
        if (amount == value && this.direction == direction) {
            runQuotationWithDebounce()
            return
        }

        val keepShownQuote = followsRate && quoteMatchesInput
        amount = value
        this.direction = direction
        if (keepShownQuote) quotedInput = currentInput

        runQuotationWithDebounce()
    }

    private fun runQuotationWithDebounce() {
        runQuotationJob?.cancel()

        quotingJob?.cancel()
        // A fresh quote is pending: mark quoting so the swap button stays disabled
        // until real quotes for the current input arrive (covers the debounce window).
        quoting = true
        // Keep previous quotes during requoting to prevent choose provider from closing
        error = null
        addressHint = null
        addressLookup = false
        _searchingOtherOptions.value = false
        emitState()

        runQuotationJob = coroutineScope.launch {
            delay(
                when (direction) {
                    SwapAmountDirection.In -> DEBOUNCE_INPUT_IN_MSEC
                    SwapAmountDirection.Out -> DEBOUNCE_INPUT_OUT_MSEC
                }
            )
            runQuotation()
        }
    }

    fun setTokenIn(token: Token) {
        if (tokenIn == token) return

        tokenIn = token
        preferredProvider = null
        changeFixedRateProvider(null)
        if (tokenOut == token) {
            tokenOut = null
        }

        runQuotation(clearQuotes = true)
    }

    fun setTokenOut(token: Token) {
        if (tokenOut == token) return

        tokenOut = token
        preferredProvider = null
        changeFixedRateProvider(null)
        settings = settings.withoutCustomRecipient(token)
        if (tokenIn == token) {
            tokenIn = null
        }

        runQuotation(clearQuotes = true)
    }

    /** Returns the amount moved to the pay side. */
    fun switchPairs(): BigDecimal? {
        val tmpTokenIn = tokenIn
        val movedAmount = when (direction) {
            SwapAmountDirection.In -> shownAmountOut()
            SwapAmountDirection.Out -> amount
        }

        tokenIn = tokenOut
        tokenOut = tmpTokenIn
        tokenOut?.let { settings = settings.withoutCustomRecipient(it) }

        amount = movedAmount
        direction = SwapAmountDirection.In
        changeFixedRateProvider(null)

        runQuotation(clearQuotes = true)
        return movedAmount
    }

    /** A quote for an older input is hidden behind a placeholder, so it is not carried over either. */
    private fun shownAmountOut(): BigDecimal? {
        if (!quoteMatchesInput) return null
        val amountOut = multiSwapRoute?.selectedLeg2Quote?.amountOut ?: quote?.amountOut ?: return null
        val decimals = tokenOut?.decimals ?: return null
        return amountOut.setScale(decimals, RoundingMode.DOWN).stripTrailingZeros()
    }

    fun selectQuote(
        quote: SwapProviderQuote,
        target: SwapQuoteSelectionTarget,
    ): Boolean {
        if (target == SwapQuoteSelectionTarget.RouteLeg2) {
            val route = multiSwapRoute ?: return false
            val currentQuote = route.leg2Quotes.firstOrNull { it == quote } ?: return false
            multiSwapRoute = route.copy(selectedLeg2Quote = currentQuote)
            emitState()
            return true
        }

        val fixedProvider = fixedRateProvider
        if (fixedProvider != null) {
            if (quote.provider.id == fixedProvider.id) return true
            preferredProvider = quote.provider
            changeFixedRateProvider(null)
            requoteForNewChoice()
            return true
        }

        preferredProvider = quote.provider
        val currentQuote = quotes.find { it.provider == quote.provider }

        // A route quotes leg 2 for the output of leg 1, so switching leg 1 requires a new route.
        // A quote missing from the current list comes from an outdated picker snapshot and must
        // never be published as is - it may be a leg 1 quote whose amountOut is the intermediate token.
        if (multiSwapRoute != null || currentQuote == null) {
            requoteForNewChoice()
        } else if (publicationInFlight) {
            // The older choice must not land over this one, and this provider needs its own token-out step
            publishCachedQuote(currentQuote)
        } else {
            this.quote = currentQuote
            emitState()
        }
        return true
    }

    /** Turning on takes the provider of the shown quote and does nothing when it has no fixed rate. */
    fun setFixedRateEnabled(enabled: Boolean) {
        if (enabled == (fixedRateProvider != null)) return
        val provider = if (enabled) {
            quote?.provider?.let(providersOffer::fixedRateProvider)?.takeIf { multiSwapRoute == null } ?: return
        } else {
            null
        }
        if (provider != null) preferredProvider = provider
        changeFixedRateProvider(provider)
        requoteForNewChoice()
    }

    /** The listed quote of the provider gets the wrong rate type, so it must not stay selectable. */
    private fun changeFixedRateProvider(provider: IFixedRateSwapProvider?) {
        val affected = provider ?: fixedRateProvider ?: return
        fixedRateProvider = provider
        quotes = quotes.filterNot { it.provider.id == affected.id }
    }

    private fun requoteForNewChoice() {
        // Mark quoting synchronously so the swap button cannot act on the superseded quote
        quoting = true
        quotedInput = null
        emitState()
        runQuotation()
    }

    fun reQuote() {
        runQuotation()
    }

    fun invalidateAndReQuote() {
        runQuotationJob?.cancel()
        quotedInput = null
        coroutineScope.launch {
            quotingJob?.cancelAndJoin()
            quoteFetchers.invalidateSearchCache()
            reQuote()
        }
    }

    fun setSwapSettings(settings: Map<String, Any?>) {
        this.settings = settings

        recalculate()
    }

    fun onActionStarted() {
        preferredProvider = quote?.provider
    }

    data class State(
        val amountIn: BigDecimal?,
        val tokenIn: Token?,
        val tokenOut: Token?,
        val quoting: Boolean,
        val quotes: List<SwapProviderQuote>,
        val preferredProvider: IMultiSwapProvider?,
        val quote: SwapProviderQuote?,
        val error: Throwable?,
        val multiSwapRoute: MultiSwapRoute?,
        val direction: SwapAmountDirection,
        val requestedAmountOut: BigDecimal?,
        val amountInMax: BigDecimal?,
        val tokenOutAction: ISwapProviderAction? = null,
        val addressHint: SwapAddressHint? = null,
        val quoteMatchesInput: Boolean = false,
        val hasDisabledProviders: Boolean = false,
        val fixedRateEnabled: Boolean = false,
    ) {
        /** An incomplete pair or an empty, zero or invalid amount sends no request, even while the debounce runs. */
        val requestsQuote: Boolean
            get() = tokenIn != null && tokenOut != null &&
                (if (direction == SwapAmountDirection.In) amountIn else requestedAmountOut)?.signum() == 1
    }
}

private data class QuoteInput(
    val tokenIn: Token,
    val tokenOut: Token,
    val amount: BigDecimal,
    val direction: SwapAmountDirection,
    val fixedRateProviderId: String?,
)

private fun quoteInput(
    tokenIn: Token?,
    tokenOut: Token?,
    amount: BigDecimal?,
    direction: SwapAmountDirection,
    fixedRateProvider: IFixedRateSwapProvider?,
): QuoteInput? =
    if (tokenIn == null || tokenOut == null || amount == null) {
        null
    } else {
        QuoteInput(tokenIn, tokenOut, amount, direction, fixedRateProvider?.id)
    }

/** Fixed-rate quotes, and the check whether the shown floating quote has a fixed-rate counterpart. */
private class FixedRateQuotes(
    private val fetchFixedRateQuoteUseCase: FetchFixedRateQuoteUseCase,
    private val providersOffer: SwapProvidersOffer,
    private val coroutineScope: CoroutineScope,
) {
    private val _offer = MutableStateFlow<FixedRateOffer>(FixedRateOffer.None)
    val offer = _offer.asStateFlow()

    private var checkJob: Job? = null
    private var checkedQuote: SwapProviderQuote? = null
    private var checkedInput: QuoteInput? = null

    /** The quote, or the reason to show instead of it: there is no way back to a floating rate from here. */
    suspend fun fetch(provider: IFixedRateSwapProvider, input: QuoteInput): Result<SwapProviderQuote> = try {
        val quote = fetchFixedRateQuoteUseCase(
            provider = provider,
            tokenIn = input.tokenIn,
            tokenOut = input.tokenOut,
            amount = input.amount,
            direction = input.direction,
        )
        Result.success(quote)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Result.failure(e.takeIf { it.isAmountLimit || it is SwapFixedRateUnavailable } ?: SwapRouteNotFound())
    }

    /** Null [input]: the quote answers an older one. A refresh of the same input keeps the offer until the new answer. */
    fun updateOffer(floatingQuote: SwapProviderQuote?, input: QuoteInput?, twoStepRoute: Boolean) {
        val provider = floatingQuote?.provider
        val fixedRateProvider = provider?.let(providersOffer::fixedRateProvider)
        when {
            provider == null -> reset(FixedRateOffer.None)
            twoStepRoute -> reset(FixedRateOffer.NotForPair)
            fixedRateProvider == null -> reset(FixedRateOffer.NotInProvider(provider.title))
            input == null -> reset(FixedRateOffer.Checking)
            floatingQuote !== checkedQuote -> check(floatingQuote, input, fixedRateProvider)
            input != checkedInput -> checkJob?.cancel()
        }
    }

    private fun reset(offer: FixedRateOffer) {
        checkJob?.cancel()
        checkedQuote = null
        _offer.value = offer
    }

    private fun check(floatingQuote: SwapProviderQuote, input: QuoteInput, provider: IFixedRateSwapProvider) {
        checkJob?.cancel()
        if (input != checkedInput || checkedQuote?.provider?.id != provider.id) {
            _offer.value = FixedRateOffer.Checking
        }
        checkedQuote = floatingQuote
        checkedInput = input
        checkJob = coroutineScope.launch {
            val offer = fetchOffer(floatingQuote, provider)
            currentCoroutineContext().ensureActive()
            if (floatingQuote === checkedQuote) _offer.value = offer
        }
    }

    private suspend fun fetchOffer(
        floatingQuote: SwapProviderQuote,
        provider: IFixedRateSwapProvider,
    ): FixedRateOffer = try {
        val fixedQuote = fetchFixedRateQuoteUseCase(
            provider = provider,
            tokenIn = floatingQuote.tokenIn,
            tokenOut = floatingQuote.tokenOut,
            amount = floatingQuote.amountIn,
            direction = SwapAmountDirection.In,
        )
        FixedRateOffer.Available(fixedRateDifferencePercent(fixedQuote.amountOut, floatingQuote.amountOut))
    } catch (e: CancellationException) {
        throw e
    } catch (_: SwapFixedRateUnavailable) {
        FixedRateOffer.NotForPair
    } catch (e: Throwable) {
        if (e.isAmountLimit) FixedRateOffer.NotForAmount else FixedRateOffer.Checking
    }
}

private fun fixedRateDifferencePercent(fixedOut: BigDecimal, floatingOut: BigDecimal): BigDecimal =
    (floatingOut - fixedOut).multiply(BigDecimal(100)).divide(floatingOut, MathContext.DECIMAL64)

/** The smallest minimum wins over any maximum; of maximums the largest known one. */
private fun mergeAmountLimits(current: Throwable?, new: Throwable): Throwable = when {
    current is SwapDepositTooSmall ->
        if (new is SwapDepositTooSmall && new.minValue < current.minValue) new else current
    current is SwapAmountOutOfRange && new is SwapAmountOutOfRange -> current.largerMax(new)
    else -> new
}

private fun SwapAmountOutOfRange.largerMax(other: SwapAmountOutOfRange): SwapAmountOutOfRange {
    val max = maxValue ?: return other
    val otherMax = other.maxValue ?: return this
    return if (otherMax > max) other else this
}

/** A provider limit and the CEX minimum compete by the same rule as limits of two providers. */
private fun Throwable?.withCexMinimum(cexError: SwapDepositTooSmall?): Throwable? {
    val providerLimit = takeIf { it.isAmountLimit }
    return if (cexError == null) providerLimit else mergeAmountLimits(providerLimit, cexError)
}

/** A provider's [SwapDepositTooSmall] is not here: that error tells the user how much is enough. */
private val Throwable?.meansNoProviders: Boolean
    get() = this is NoSupportedSwapProvider || this is NoEnabledSwapProvider ||
        this is NoExactOutSwapProvider || this is SwapAmountOutOfRange ||
        this is SwapDepositTooSmall && belowCexThreshold
