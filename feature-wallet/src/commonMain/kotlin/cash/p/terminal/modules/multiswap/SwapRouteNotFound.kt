package cash.p.terminal.modules.multiswap

import cash.p.terminal.resources.Res
import cash.p.terminal.resources.swap_fixed_rate_unavailable_error
import cash.p.terminal.resources.swap_no_providers_for_this_amount
import cash.p.terminal.resources.swap_out_of_min_amount
import cash.p.terminal.strings.helpers.TranslatableString
import java.math.BigDecimal

class SwapRouteNotFound : Throwable()
class NoSupportedSwapProvider : Throwable()
class NoEnabledSwapProvider : Throwable()
class NoExactOutSwapProvider : Throwable()

/** The provider has no fixed rate for this pair. */
class SwapFixedRateUnavailable : Throwable()
class SwapDepositTooSmall(val minValue: BigDecimal, val belowCexThreshold: Boolean = false) : Throwable()
class SwapAmountOutOfRange(val maxValue: BigDecimal? = null) : Throwable()

/** The provider would quote another amount: the error tells the user which. */
internal val Throwable?.isAmountLimit: Boolean
    get() = this is SwapDepositTooSmall || this is SwapAmountOutOfRange

/** Null when the error is not about the amount or the rate type. */
internal fun Throwable.swapLimitText(): TranslatableString? = when (this) {
    is SwapDepositTooSmall ->
        TranslatableString.ResString(Res.string.swap_out_of_min_amount, minValue.toPlainString())
    is SwapAmountOutOfRange -> TranslatableString.ResString(Res.string.swap_no_providers_for_this_amount)
    is SwapFixedRateUnavailable -> TranslatableString.ResString(Res.string.swap_fixed_rate_unavailable_error)
    else -> null
}
