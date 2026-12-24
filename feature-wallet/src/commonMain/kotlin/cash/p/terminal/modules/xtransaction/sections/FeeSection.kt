package cash.p.terminal.modules.xtransaction.sections

import androidx.compose.runtime.Composable
import cash.p.terminal.entities.TransactionValue
import cash.p.terminal.modules.amount.AmountInputType
import cash.p.terminal.modules.fee.HSFeeRaw
import cash.p.terminal.modules.xtransaction.helpers.TransactionInfoHelper
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.ui_compose.components.SectionUniversalLawrence
import cash.p.terminal.wallet.amount.CoinAmountFormatter
import io.horizontalsystems.core.entities.CurrencyValue
import org.koin.compose.koinInject

@Composable
fun FeeSection(
    transactionInfoHelper: TransactionInfoHelper,
    fee: TransactionValue.CoinValue,
    navigation: HSNavigation,
) {
    SectionUniversalLawrence {
        val rateCurrencyValue = transactionInfoHelper.getXRate(fee.coinUid)?.let {
            CurrencyValue(
                currency = transactionInfoHelper.getCurrency(),
                value = it
            )
        }
        HSFeeRaw(
            unit = koinInject<CoinAmountFormatter>().unit(fee.token),
            fee = fee.value,
            amountInputType = AmountInputType.COIN,
            rate = rateCurrencyValue,
            navigation = navigation
        )
    }
}
