package cash.p.terminal.modules.multiswap

import java.math.BigDecimal

class SwapRouteNotFound : Throwable()
class NoSupportedSwapProvider : Throwable()
class NoEnabledSwapProvider : Throwable()
class NoExactOutSwapProvider : Throwable()
class SwapDepositTooSmall(val minValue: BigDecimal, val belowCexThreshold: Boolean = false) : Throwable()
class SwapAmountOutOfRange(val maxValue: BigDecimal? = null) : Throwable()

/** The provider would quote another amount: the error tells the user which. */
internal val Throwable?.isAmountLimit: Boolean
    get() = this is SwapDepositTooSmall || this is SwapAmountOutOfRange
