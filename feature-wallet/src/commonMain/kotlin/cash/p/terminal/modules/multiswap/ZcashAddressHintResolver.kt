package cash.p.terminal.modules.multiswap

import cash.p.terminal.core.supports
import cash.p.terminal.core.usecase.FetchSwapQuotesUseCase
import cash.p.terminal.modules.multiswap.providers.IMultiSwapProvider
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.entities.TokenType.AddressSpecType
import cash.p.terminal.wallet.isZcashAddressSpec
import cash.p.terminal.wallet.zcashAddressSpecTokenQueries
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.math.BigDecimal

/** [estimate] is what the user receives (exact-in) or pays (exact-out); null when the type has no swap. */
data class ZcashAddressOption(
    val token: Token,
    val estimate: BigDecimal?,
)

/** ZEC address types to offer when the chosen one has no swap. */
data class ZcashAddressHint(
    val options: List<ZcashAddressOption>,
    val best: Token,
) {
    val availableCount: Int
        get() = options.count { it.estimate != null }
}

class ZcashAddressHintResolver(
    private val marketKit: MarketKitWrapper,
    private val accountManager: IAccountManager,
    private val fetchSwapQuotesUseCase: FetchSwapQuotesUseCase,
    private val routeResolver: MultiSwapRouteResolver,
) {
    suspend fun resolve(
        providers: List<IMultiSwapProvider>,
        tokenIn: Token,
        tokenOut: Token,
        amount: BigDecimal,
        direction: SwapAmountDirection,
        settings: Map<String, Any?>,
    ): ZcashAddressHint? = coroutineScope {
        if (!tokenOut.isZcashAddressSpec) return@coroutineScope null
        val accountType = accountManager.activeAccount?.type ?: return@coroutineScope null

        val options = marketKit.tokens(zcashAddressSpecTokenQueries)
            .sortedBy { DISPLAY_ORDER.indexOf(it.zcashAddressType) }
            .map { token ->
                async {
                    val canReceive = token.tokenQuery != tokenOut.tokenQuery &&
                        token.tokenQuery != tokenIn.tokenQuery &&
                        token.supports(accountType)
                    val estimate = if (canReceive) {
                        estimate(providers, tokenIn, token, amount, direction, settings)
                    } else {
                        null
                    }
                    // A provider that sent no payout is quoted as zero
                    ZcashAddressOption(token, estimate?.takeIf { it > BigDecimal.ZERO })
                }
            }
            .awaitAll()

        options.best(direction)?.let { ZcashAddressHint(options, it.token) }
    }

    private suspend fun estimate(
        providers: List<IMultiSwapProvider>,
        tokenIn: Token,
        tokenOut: Token,
        amount: BigDecimal,
        direction: SwapAmountDirection,
        settings: Map<String, Any?>,
    ): BigDecimal? {
        val quote = fetchSwapQuotesUseCase(providers, tokenIn, tokenOut, amount, direction, settings).firstOrNull()
        return when (direction) {
            SwapAmountDirection.In -> quote?.amountOut
                ?: routeResolver.findRoute(providers, tokenIn, tokenOut, amount, settings)?.selectedLeg2Quote?.amountOut
            SwapAmountDirection.Out -> quote?.amountIn
        }
    }

    private fun List<ZcashAddressOption>.best(direction: SwapAmountDirection): ZcashAddressOption? {
        val available = filter { it.estimate != null }
        return when (direction) {
            SwapAmountDirection.In -> available.maxByOrNull { it.estimate ?: BigDecimal.ZERO }
            SwapAmountDirection.Out -> available.minByOrNull { it.estimate ?: BigDecimal.ZERO }
        }
    }

    private companion object {
        val DISPLAY_ORDER = listOf(AddressSpecType.Transparent, AddressSpecType.Unified, AddressSpecType.Shielded)
    }
}

internal val Token.zcashAddressType: AddressSpecType?
    get() = (type as? TokenType.AddressSpecTyped)?.type
