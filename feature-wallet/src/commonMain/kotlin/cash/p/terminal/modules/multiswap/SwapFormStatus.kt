package cash.p.terminal.modules.multiswap

import cash.p.terminal.core.getKoinInstance
import cash.p.terminal.entities.CoinValue
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.amount.CoinAmountFormatter
import java.math.BigDecimal

/** The line under the amount fields; [SwapUiState.currentStep] alone decides what the button does. */
sealed interface SwapFormStatus {
    data object None : SwapFormStatus
    data object Calculating : SwapFormStatus
    data class Hint(val text: SwapStatusText, val progress: Boolean = false) : SwapFormStatus
    data class Error(
        val text: SwapStatusText,
        val actions: List<SwapFormStatusAction> = emptyList(),
    ) : SwapFormStatus
}

enum class SwapFormStatusAction { ConfigureProviders }

sealed interface SwapStatusText {
    data object SelectTokenIn : SwapStatusText
    data object SelectTokenOut : SwapStatusText
    data object EnterAmount : SwapStatusText
    data object Zero : SwapStatusText
    data object CheckingOtherOptions : SwapStatusText
    data class InvalidAmount(val decimals: Int, val wholeSats: Boolean = false) : SwapStatusText
    data class NoCoin(val code: String) : SwapStatusText
    data class InsufficientHidden(val code: String) : SwapStatusText
    data class Insufficient(val available: CoinValue) : SwapStatusText
    data class MinAmount(val value: CoinValue) : SwapStatusText
    data class MaxAmount(val value: CoinValue) : SwapStatusText
    data class FeeShort(val code: String?) : SwapStatusText
    data class FromError(val error: Throwable) : SwapStatusText
}

/** Boundaries and debits are shown unrounded: a rounded minimum fails the same check again. */
fun CoinValue.formattedExact(): String {
    val formatter = getKoinInstance<CoinAmountFormatter>()
    return formatter.exact(value, formatter.unit(blockchainType, coin.code, decimal))
}

fun SwapUiState.formStatus(): SwapFormStatus {
    val tokenIn = tokenIn
    val amount = requestedAmount
    val error = error
    return when {
        tokenIn == null -> SwapFormStatus.Hint(SwapStatusText.SelectTokenIn)
        tokenOut == null -> SwapFormStatus.Hint(SwapStatusText.SelectTokenOut)
        formatError != null ->
            SwapFormStatus.Error(SwapStatusText.InvalidAmount(formatError.decimals, formatError.wholeSats))
        amount == null -> SwapFormStatus.Hint(SwapStatusText.EnterAmount)
        amount.signum() == 0 -> SwapFormStatus.Error(SwapStatusText.Zero)
        error != null -> errorStatus(error, tokenIn)
        searchingOtherOptions -> SwapFormStatus.Hint(SwapStatusText.CheckingOtherOptions, progress = true)
        // Shown text stays for its minimum time even after the quote arrived
        calculatingVisible -> SwapFormStatus.Calculating
        calculating || quote == null -> SwapFormStatus.None
        insufficientFeeBalance -> SwapFormStatus.Error(SwapStatusText.FeeShort(feeToken?.coin?.code))
        else -> SwapFormStatus.None
    }
}

/** The amount field to mark red together with the status line. */
fun SwapUiState.amountHighlighted(side: SwapAmountDirection): Boolean {
    val amountRejected = error is SwapError.InsufficientBalanceFrom || error.isAmountLimit ||
        requestedAmount?.signum() == 0
    return (side == direction && amountRejected) ||
        (side == SwapAmountDirection.In && premiumHint?.amountExceedsFree == true)
}

private fun SwapUiState.errorStatus(error: Throwable, tokenIn: Token): SwapFormStatus = when {
    addressHint != null -> SwapFormStatus.None
    error is SwapDepositTooSmall ->
        SwapFormStatus.Error(SwapStatusText.MinAmount(CoinValue(minToken(error, tokenIn), error.minValue)))
    !networkAvailable -> SwapFormStatus.Error(SwapStatusText.FromError(error))
    error is SwapError.InsufficientBalanceFrom -> SwapFormStatus.Error(insufficientText(tokenIn))
    error is SwapAmountOutOfRange -> SwapFormStatus.Error(
        error.maxValue?.let { SwapStatusText.MaxAmount(CoinValue(tokenIn, it)) } ?: SwapStatusText.FromError(error)
    )
    error is NoEnabledSwapProvider -> SwapFormStatus.Error(
        SwapStatusText.FromError(error),
        listOf(SwapFormStatusAction.ConfigureProviders),
    )
    error is NoSupportedSwapProvider || error is SwapRouteNotFound || error is NoExactOutSwapProvider ->
        SwapFormStatus.Error(SwapStatusText.FromError(error), noQuoteActions())
    error is WalletSyncing -> SwapFormStatus.Hint(SwapStatusText.FromError(error), progress = true)
    else -> SwapFormStatus.Error(SwapStatusText.FromError(error))
}

/** The CEX minimum is in the coin of the field the user types into; provider minimums are in the pay coin. */
private fun SwapUiState.minToken(error: SwapDepositTooSmall, tokenIn: Token): Token =
    tokenOut.takeIf { error.belowCexThreshold && direction == SwapAmountDirection.Out } ?: tokenIn

/** A hidden balance must not leak through the status, not even as "no coins". */
private fun SwapUiState.insufficientText(tokenIn: Token): SwapStatusText {
    val available = maxSpendAmount
    val walletBalance = moneroAwaiting?.total ?: displayBalance ?: availableBalance ?: BigDecimal.ZERO
    return when {
        balanceHidden || available == null -> SwapStatusText.InsufficientHidden(tokenIn.coin.code)
        // A reserve or fee can leave nothing spendable in a wallet that still holds the coin
        walletBalance.signum() <= 0 -> SwapStatusText.NoCoin(tokenIn.coin.code)
        else -> SwapStatusText.Insufficient(CoinValue(tokenIn, available))
    }
}

/** Providers turned off may be the reason. */
private fun SwapUiState.noQuoteActions(): List<SwapFormStatusAction> =
    listOfNotNull(SwapFormStatusAction.ConfigureProviders.takeIf { hasDisabledProviders })
