package cash.p.terminal.modules.xtransaction.helpers

import androidx.compose.runtime.Composable
import cash.p.terminal.entities.TransactionValue
import cash.p.terminal.entities.unit
import cash.p.terminal.wallet.amount.CoinAmountFormatter
import io.horizontalsystems.core.IAppNumberFormatter
import org.koin.compose.koinInject
import java.math.BigDecimal

@Composable
fun coinAmountString(value: TransactionValue, sign: String): String {
    val amount = value.decimalValue?.abs() ?: return "---"
    val formatter = koinInject<CoinAmountFormatter>()

    return sign + formatter.full(amount, formatter.unit(value))
}

@Composable
fun fiatAmountString(value: BigDecimal?, fiatSymbol: String): String {
    if (value == null) return "---"

    return koinInject<IAppNumberFormatter>().formatFiatFull(value, fiatSymbol)
}
