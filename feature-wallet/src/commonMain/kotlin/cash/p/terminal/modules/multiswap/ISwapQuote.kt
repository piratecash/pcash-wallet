package cash.p.terminal.modules.multiswap

import cash.p.terminal.core.HSCaution
import cash.p.terminal.modules.multiswap.action.ISwapProviderAction
import cash.p.terminal.modules.multiswap.providers.minusSlippagePercent
import cash.p.terminal.modules.multiswap.settings.ISwapSetting
import cash.p.terminal.modules.multiswap.settings.SwapSettingRecipient
import cash.p.terminal.modules.multiswap.settings.SwapSettingSlippage
import cash.p.terminal.modules.multiswap.ui.DataField
import cash.p.terminal.wallet.Token
import io.horizontalsystems.uniswapkit.models.TradeData
import io.horizontalsystems.uniswapkit.models.TradeType
import io.horizontalsystems.uniswapkit.v3.TradeDataV3
import java.math.BigDecimal

interface ISwapQuote {
    val amountOut: BigDecimal
    val amountOutMin: BigDecimal? get() = null
    val amountInMax: BigDecimal? get() = null
    val priceImpact: BigDecimal?
    val fields: List<DataField>
    val settings: List<ISwapSetting>
    val tokenIn: Token
    val tokenOut: Token
    val amountIn: BigDecimal
    val actionRequired: ISwapProviderAction?
    val cautions: List<HSCaution>

    // Estimated execution time in seconds, or null when the provider exposes none (the UI then
    // hides the ETA badge). Abstract on purpose: every quote must state its ETA explicitly, so a
    // new provider can't silently inherit a default and forget to set it.
    val estimationTime: Long?

    val fixedRate: Boolean get() = false
}

internal fun ISwapQuote.activeRecipientHex(): String? =
    settings.firstNotNullOfOrNull { (it as? SwapSettingRecipient)?.value?.hex }

internal fun TradeData.exactAmountOutMin(direction: SwapAmountDirection): BigDecimal? = when (direction) {
    SwapAmountDirection.Out -> amountOut
    SwapAmountDirection.In -> amountOutMin
}

internal fun TradeDataV3.exactAmountOutMin(direction: SwapAmountDirection): BigDecimal? = when (direction) {
    SwapAmountDirection.Out -> tokenAmountOut.decimalAmount
    SwapAmountDirection.In -> tokenAmountOutMinimum.decimalAmount
}

private fun TradeType.swapDirection(): SwapAmountDirection = when (this) {
    TradeType.ExactIn -> SwapAmountDirection.In
    TradeType.ExactOut -> SwapAmountDirection.Out
}

class SwapQuoteUniswap(
    val tradeData: TradeData,
    override val fields: List<DataField>,
    override val settings: List<ISwapSetting>,
    override val tokenIn: Token,
    override val tokenOut: Token,
    override val amountIn: BigDecimal,
    override val actionRequired: ISwapProviderAction?,
    override val cautions: List<HSCaution> = listOf()
) : ISwapQuote {
    override val amountOut: BigDecimal = requireNotNull(tradeData.amountOut)
    override val amountOutMin: BigDecimal?
        get() = tradeData.exactAmountOutMin(tradeData.type.swapDirection())
    override val amountInMax: BigDecimal?
        get() = tradeData.amountInMax.takeIf { tradeData.type == TradeType.ExactOut }
    override val priceImpact: BigDecimal? = tradeData.priceImpact
    override val estimationTime: Long? = null
}

class SwapQuoteUniswapV3(
    val tradeDataV3: TradeDataV3,
    override val fields: List<DataField>,
    override val settings: List<ISwapSetting>,
    override val tokenIn: Token,
    override val tokenOut: Token,
    override val amountIn: BigDecimal,
    override val actionRequired: ISwapProviderAction?,
    override val cautions: List<HSCaution> = listOf()
) : ISwapQuote {
    override val amountOut = requireNotNull(tradeDataV3.tokenAmountOut.decimalAmount)
    override val amountOutMin: BigDecimal?
        get() = tradeDataV3.exactAmountOutMin(tradeDataV3.tradeType.swapDirection())
    override val amountInMax: BigDecimal?
        get() = tradeDataV3.tokenAmountInMaximum.decimalAmount
            ?.takeIf { tradeDataV3.tradeType == TradeType.ExactOut }
    override val priceImpact = tradeDataV3.priceImpact
    override val estimationTime: Long? = null
}

class SwapQuoteOneInch(
    override val amountOut: BigDecimal,
    override val priceImpact: BigDecimal?,
    override val fields: List<DataField>,
    override val settings: List<ISwapSetting>,
    override val tokenIn: Token,
    override val tokenOut: Token,
    override val amountIn: BigDecimal,
    override val actionRequired: ISwapProviderAction?,
    override val cautions: List<HSCaution> = listOf()
) : ISwapQuote {
    override val amountOutMin: BigDecimal?
        get() = settings.firstNotNullOfOrNull { it as? SwapSettingSlippage }
            ?.let { amountOut.minusSlippagePercent(it.valueOrDefault()) }
    override val estimationTime: Long? = null
}

class SwapQuoteOffChain(
    override val amountOut: BigDecimal,
    override val priceImpact: BigDecimal?,
    override val fields: List<DataField>,
    override val settings: List<ISwapSetting>,
    override val tokenIn: Token,
    override val tokenOut: Token,
    override val amountIn: BigDecimal,
    override val actionRequired: ISwapProviderAction?,
    override val cautions: List<HSCaution> = listOf(),
    override val estimationTime: Long? = null,
    override val fixedRate: Boolean = false,
) : ISwapQuote

class SwapQuoteThorChain(
    override val amountOut: BigDecimal,
    override val priceImpact: BigDecimal?,
    override val fields: List<DataField>,
    override val settings: List<ISwapSetting>,
    override val tokenIn: Token,
    override val tokenOut: Token,
    override val amountIn: BigDecimal,
    override val actionRequired: ISwapProviderAction?,
    override val cautions: List<HSCaution>,
    val slippageThreshold: BigDecimal,
    override val estimationTime: Long? = null,
) : ISwapQuote
