package cash.p.terminal.modules.multiswap

import cash.p.terminal.core.AccountTokenSupport
import cash.p.terminal.core.nativeTokenQueries
import cash.p.terminal.core.usecase.FetchSwapQuotesUseCase
import cash.p.terminal.modules.multiswap.providers.IMultiSwapProvider
import cash.p.terminal.modules.multiswap.settings.SwapSettingRecipient
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.MarketKitWrapper
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.badge
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.entities.TokenType.AddressSpecType
import cash.p.terminal.wallet.zCashCoinType
import io.horizontalsystems.core.entities.BlockchainType
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.math.BigDecimal

/** [estimate] is what the user receives (exact-in) or pays (exact-out); null when the type has no swap. */
data class SwapAddressOption(
    val token: Token,
    val estimate: BigDecimal?,
)

/** Alternative receive address types within the same blockchain when the chosen one has no swap. */
data class SwapAddressHint(
    val options: List<SwapAddressOption>,
    val best: Token,
) {
    val availableCount: Int
        get() = options.count { it.estimate != null }
}

class SwapAddressHintResolver(
    private val marketKit: MarketKitWrapper,
    private val accountManager: IAccountManager,
    private val accountTokenSupport: AccountTokenSupport,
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
    ): SwapAddressHint? = coroutineScope {
        if (settings.hasCustomRecipient(tokenOut)) return@coroutineScope null
        val candidateQueries = tokenOut.tokenQuery.sameBlockchainAddressTypeQueries()
        if (candidateQueries.size <= 1) return@coroutineScope null
        val account = accountManager.activeAccount ?: return@coroutineScope null

        val orderByQuery = candidateQueries.withIndex().associate { (index, query) -> query to index }
        val tokens = marketKit.tokens(candidateQueries)
            .sortedBy { orderByQuery[it.tokenQuery] ?: Int.MAX_VALUE }
        if (tokens.size <= 1) return@coroutineScope null

        val options = tokens
            .map { token ->
                async {
                    val canReceive = token.tokenQuery != tokenOut.tokenQuery &&
                        token.tokenQuery != tokenIn.tokenQuery &&
                        accountTokenSupport.supportsAccount(token, account)
                    val estimate = if (canReceive) {
                        estimate(providers, tokenIn, token, amount, direction, settings)
                    } else {
                        null
                    }
                    // A provider that sent no payout is quoted as zero
                    SwapAddressOption(token, estimate?.takeIf { it > BigDecimal.ZERO })
                }
            }
            .awaitAll()

        options.best(direction)?.let { SwapAddressHint(options, it.token) }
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

    private fun List<SwapAddressOption>.best(direction: SwapAmountDirection): SwapAddressOption? {
        val available = filter { it.estimate != null }
        return when (direction) {
            SwapAmountDirection.In -> available.maxByOrNull { it.estimate ?: BigDecimal.ZERO }
            SwapAmountDirection.Out -> available.minByOrNull { it.estimate ?: BigDecimal.ZERO }
        }
    }
}

private val ZCASH_DISPLAY_ORDER = listOf(
    AddressSpecType.Transparent,
    AddressSpecType.Unified,
    AddressSpecType.Shielded,
    AddressSpecType.PostQuantum,
)

// TODO: add Dash, PirateCash, and Cosanta once they support multiple address types.
internal fun TokenQuery.sameBlockchainAddressTypeQueries(): List<TokenQuery> {
    val nativeQueries = blockchainType.nativeTokenQueries
    if (nativeQueries.size <= 1 || this !in nativeQueries) return emptyList()
    return if (blockchainType == BlockchainType.Zcash) {
        nativeQueries.sortedBy { ZCASH_DISPLAY_ORDER.indexOf((it.tokenType as? TokenType.AddressSpecTyped)?.type) }
    } else {
        nativeQueries
    }
}

internal val Token.hasAlternativeAddressTypes: Boolean
    get() = tokenQuery.sameBlockchainAddressTypeQueries().size > 1

internal val Token.addressTypeLabel: String
    get() = when (val tokenType = type) {
        is TokenType.AddressSpecTyped -> tokenType.type.zCashCoinType.title
        else -> badge.orEmpty()
    }

internal fun Map<String, Any?>.hasCustomRecipient(tokenOut: Token): Boolean =
    SwapSettingRecipient(this, tokenOut).value != null

internal fun Map<String, Any?>.withoutCustomRecipient(tokenOut: Token): Map<String, Any?> =
    this - SwapSettingRecipient(this, tokenOut).id
