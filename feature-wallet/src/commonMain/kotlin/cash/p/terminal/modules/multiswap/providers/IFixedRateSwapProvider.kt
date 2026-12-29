package cash.p.terminal.modules.multiswap.providers

import cash.p.terminal.core.cache.accountScoped
import cash.p.terminal.modules.multiswap.ISwapFinalQuote
import cash.p.terminal.modules.multiswap.ISwapQuote
import cash.p.terminal.modules.multiswap.SwapExecutionMode
import cash.p.terminal.network.changenow.domain.entity.FixedRateOrder
import cash.p.terminal.wallet.IAccountManager
import cash.p.terminal.wallet.Token
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.time.Clock

/** The rate is locked by the order, so a form quote is only an estimate of it. */
interface IFixedRateSwapProvider : OffChainSwapProvider {
    /** False: a requested output is searched with ExactIn quotes. */
    val fixedRateExactOut: Boolean

    /** [amount] is the input for ExactIn and the requested output for NativeExactOut. */
    suspend fun fetchFixedRateQuote(
        tokenIn: Token,
        tokenOut: Token,
        amount: BigDecimal,
        mode: SwapExecutionMode,
    ): ISwapQuote

    suspend fun fetchFixedRateFinalQuote(
        tokenIn: Token,
        tokenOut: Token,
        amount: BigDecimal,
        mode: SwapExecutionMode,
    ): ISwapFinalQuote
}

/** The providers drop the digits after the eighth when they create an order. */
internal fun BigDecimal.toFixedRateOrderAmount(): BigDecimal =
    if (scale() > 8) setScale(8, RoundingMode.DOWN) else this

/** The provider no longer honours the rate the order was asked with. */
internal class FixedRateExpired(cause: Throwable) : Exception(cause)

/** [K] is everything the order depends on except the rate id. */
internal class FixedRateOrderCache<K : Any>(accountManager: IAccountManager) {
    internal var clock: Clock = Clock.System

    private var cached: CachedOrder<K>? by accountManager.accountScoped()
    private val mutex = Mutex()

    /** [createOrder] throws for an order that must not be paid; such an order is not kept. */
    suspend fun <R> getOrCreate(
        request: K,
        fetchRate: suspend () -> R,
        createOrder: suspend (R) -> FixedRateOrder,
    ): FixedRateOrder = mutex.withLock {
        cached?.takeIf { it.request == request && it.validUntilMillis - now() > MIN_REMAINING_MS }?.order
            ?: try {
                create(request, fetchRate(), createOrder)
            } catch (_: FixedRateExpired) {
                create(request, fetchRate(), createOrder)
            }
    }

    fun drop(orderId: String) {
        if (cached?.order?.id == orderId) cached = null
    }

    // A cancelled caller must not lose an order the provider has already created.
    private suspend fun <R> create(
        request: K,
        rate: R,
        createOrder: suspend (R) -> FixedRateOrder,
    ): FixedRateOrder = withContext(NonCancellable) {
        val defaultDeadline = now() + DEFAULT_LIFETIME_MS
        val order = createOrder(rate)
        val validUntil = order.validUntilMillis ?: defaultDeadline
        order.copy(validUntilMillis = validUntil).also { cached = CachedOrder(request, it, validUntil) }
    }

    private fun now() = clock.now().toEpochMilliseconds()

    private class CachedOrder<K>(val request: K, val order: FixedRateOrder, val validUntilMillis: Long)

    private companion object {
        // The countdown truncates to seconds, so an order with less than that already looks expired.
        const val MIN_REMAINING_MS = 1_000L
        const val DEFAULT_LIFETIME_MS = 2 * 60 * 1_000L
    }
}
