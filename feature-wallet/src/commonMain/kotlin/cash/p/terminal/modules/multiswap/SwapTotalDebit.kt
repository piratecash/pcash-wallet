package cash.p.terminal.modules.multiswap

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.core.orHide
import cash.p.terminal.entities.CoinValue
import cash.p.terminal.modules.multiswap.providers.requiredInput
import cash.p.terminal.modules.send.SendModule
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.swap_total_debit
import cash.p.terminal.ui_compose.components.SectionUniversalLawrence
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.Token
import io.horizontalsystems.core.entities.Currency
import io.horizontalsystems.core.entities.CurrencyValue
import org.jetbrains.compose.resources.stringResource
import java.math.BigDecimal

/** Amounts of different coins are listed, never summed. */
data class SwapTotalDebit(val parts: List<CoinValue>, val fiat: BigDecimal?)

/**
 * [totalNativeDebit] replaces [networkFee] when the service knows the whole native debit;
 * then it already includes the swapped amount if [tokenIn] is the native coin.
 */
fun swapTotalDebit(
    tokenIn: Token,
    amountIn: BigDecimal,
    amountInMax: BigDecimal?,
    tokenInRate: BigDecimal?,
    networkFee: SendModule.AmountData?,
    totalNativeDebit: SendModule.AmountData?,
): SwapTotalDebit? {
    val native = totalNativeDebit ?: networkFee ?: return null
    val debitIn = requiredInput(amountIn, amountInMax)
    val nativeValue = native.primary.coinValue
    // A missing price comes as 0 and would turn a real native debit into zero fiat
    val nativeFiat = native.secondary?.value?.takeIf { it.signum() > 0 || nativeValue.value.signum() == 0 }
    val sameCoin = nativeValue.coin.uid == tokenIn.coin.uid
    if (sameCoin && totalNativeDebit != null) return SwapTotalDebit(listOf(nativeValue), nativeFiat)

    val parts = if (sameCoin) {
        listOf(CoinValue(tokenIn, debitIn + nativeValue.value))
    } else {
        listOf(CoinValue(tokenIn, debitIn), nativeValue)
    }
    val debitInFiat = tokenInRate?.takeIf { it.signum() > 0 }?.let(debitIn::multiply)
    val fiat = if (debitInFiat != null && nativeFiat != null) debitInFiat + nativeFiat else null
    return SwapTotalDebit(parts, fiat)
}

@Composable
internal fun SwapTotalDebitSection(totalDebit: SwapTotalDebit, currency: Currency, balanceHidden: Boolean) {
    SwapTotalDebitRow(
        value = totalDebit.parts.joinToString(" + ") { it.formattedExact() }.orHide(balanceHidden),
        fiat = totalDebit.fiat?.let { CurrencyValue(currency, it).getFormattedFull().orHide(balanceHidden) },
    )
}

@Composable
private fun SwapTotalDebitRow(value: String, fiat: String?) {
    VSpacer(height = 16.dp)
    SectionUniversalLawrence {
        SwapInfoRow(
            borderTop = false,
            title = stringResource(Res.string.swap_total_debit),
            value = value,
            subvalue = fiat,
            emphasized = true,
        )
    }
}

@Preview
@Composable
private fun SwapTotalDebitRowPreview() {
    ComposeAppTheme {
        SwapTotalDebitRow(value = "120 USDT + 0.0004 ETH", fiat = "$120.52")
    }
}
