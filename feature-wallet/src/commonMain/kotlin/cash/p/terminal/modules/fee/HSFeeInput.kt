package cash.p.terminal.modules.fee

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import cash.p.terminal.wallet.amount.AmountUnit
import cash.p.terminal.wallet.amount.CoinAmountFormatter
import org.jetbrains.compose.resources.stringResource
import cash.p.terminal.navigation.HSNavigation
import io.horizontalsystems.core.entities.CurrencyValue
import cash.p.terminal.ui_compose.entities.ViewState
import cash.p.terminal.modules.amount.AmountInputType
import java.math.BigDecimal
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Send_Fee
import cash.p.terminal.resources.Send_Fee_Info
import cash.p.terminal.core.getKoinInstance

@Composable
fun HSFeeRaw(
    unit: AmountUnit,
    fee: BigDecimal?,
    amountInputType: AmountInputType,
    rate: CurrencyValue?,
    navigation: HSNavigation,
    title: String = stringResource(Res.string.Send_Fee),
    info: String = stringResource(Res.string.Send_Fee_Info),
    viewState: ViewState? = null
) {

    var formatted by remember { mutableStateOf<FeeItem?>(null) }

    LaunchedEffect(fee, amountInputType, rate, unit) {
        formatted = getFormatted(fee, rate, unit, amountInputType)
    }

    FeeCell(
        title = title,
        info = info,
        value = formatted,
        viewState = viewState,
    )
}

private fun getFormatted(
    fee: BigDecimal?,
    rate: CurrencyValue?,
    unit: AmountUnit,
    amountInputType: AmountInputType
): FeeItem? {

    if (fee == null) return null

    val coinAmount = getKoinInstance<CoinAmountFormatter>().full(fee, unit)
    val currencyAmount = rate?.let {
        it.copy(value = fee.times(it.value)).getFormattedFull()
    }

    return if (amountInputType == AmountInputType.CURRENCY && currencyAmount != null) {
        FeeItem(currencyAmount, coinAmount)
    } else {
        FeeItem(coinAmount, currencyAmount)
    }
}
