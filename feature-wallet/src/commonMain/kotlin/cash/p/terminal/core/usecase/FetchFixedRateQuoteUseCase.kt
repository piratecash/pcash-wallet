package cash.p.terminal.core.usecase

import cash.p.terminal.modules.multiswap.SwapAmountDirection
import cash.p.terminal.modules.multiswap.SwapExecutionMode
import cash.p.terminal.modules.multiswap.SwapProviderQuote
import cash.p.terminal.modules.multiswap.SwapRouteNotFound
import cash.p.terminal.modules.multiswap.providers.IFixedRateSwapProvider
import cash.p.terminal.wallet.Token
import kotlinx.coroutines.withTimeoutOrNull
import java.math.BigDecimal

class FetchFixedRateQuoteUseCase(
    private val iterativeExactOutSearch: IterativeExactOutSearch,
) {
    /** Throws the reason when there is no quote, [SwapRouteNotFound] on a timeout. */
    suspend operator fun invoke(
        provider: IFixedRateSwapProvider,
        tokenIn: Token,
        tokenOut: Token,
        amount: BigDecimal,
        direction: SwapAmountDirection,
    ): SwapProviderQuote = withTimeoutOrNull(swapQuoteTimeoutMs(direction)) {
        when {
            direction == SwapAmountDirection.In ->
                quote(provider, tokenIn, tokenOut, amount, SwapExecutionMode.ExactIn)

            provider.fixedRateExactOut ->
                quote(provider, tokenIn, tokenOut, amount, SwapExecutionMode.NativeExactOut)

            else -> search(provider, tokenIn, tokenOut, amount)
        }
    } ?: throw SwapRouteNotFound()

    suspend fun invalidateSearchCache() {
        iterativeExactOutSearch.invalidate()
    }

    private suspend fun quote(
        provider: IFixedRateSwapProvider,
        tokenIn: Token,
        tokenOut: Token,
        amount: BigDecimal,
        mode: SwapExecutionMode,
    ) = SwapProviderQuote(
        provider = provider,
        swapQuote = provider.fetchFixedRateQuote(tokenIn, tokenOut, amount, mode),
        executionMode = mode,
    )

    private suspend fun search(
        provider: IFixedRateSwapProvider,
        tokenIn: Token,
        tokenOut: Token,
        amountOut: BigDecimal,
    ): SwapProviderQuote? {
        var reason: Throwable? = null
        val quote = iterativeExactOutSearch.search(
            provider = provider,
            tokenIn = tokenIn,
            tokenOut = tokenOut,
            target = amountOut,
            settings = emptyMap(),
            fixedRate = true,
        ) { _, error -> reason = error }
        if (quote == null) reason?.let { throw it }
        return quote
    }
}

class SwapQuoteFetchers(
    val floating: FetchSwapQuotesUseCase,
    val fixedRate: FetchFixedRateQuoteUseCase,
) {
    suspend fun invalidateSearchCache() {
        floating.invalidateSearchCache()
        fixedRate.invalidateSearchCache()
    }
}
