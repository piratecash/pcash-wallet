package cash.p.terminal.modules.multiswap

import cash.p.terminal.core.getKoinInstance
import cash.p.terminal.wallet.Token
import io.horizontalsystems.core.IAppNumberFormatter
import java.math.BigDecimal
import java.math.RoundingMode

class SwapPriceUIHelper(tokenIn: Token, tokenOut: Token, amountIn: BigDecimal, amountOut: BigDecimal) {
    private val price = amountOut.divide(amountIn, tokenOut.decimals, RoundingMode.HALF_EVEN).stripTrailingZeros()
    private val priceInv = try {
        amountIn.divide(amountOut, tokenIn.decimals, RoundingMode.HALF_EVEN).stripTrailingZeros()
    } catch (e: ArithmeticException) {
        BigDecimal.ZERO
    }

    val priceStr =
        "${formatRateAmount(tokenIn, BigDecimal.ONE)} ≈ ${formatRateAmount(tokenOut, price)}"
    val priceInvStr =
        "${formatRateAmount(tokenOut, BigDecimal.ONE)} ≈ ${formatRateAmount(tokenIn, priceInv)}"
}

/** Rates stay in BTC whatever unit is chosen for amounts. */
internal fun formatRateAmount(token: Token, value: BigDecimal): String =
    getKoinInstance<IAppNumberFormatter>().formatCoinFull(value, token.coin.code, 8)
