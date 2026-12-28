package cash.p.terminal.wallet.balance

import cash.p.terminal.core.getKoinInstance
import cash.p.terminal.wallet.AdapterState
import cash.p.terminal.wallet.amount.AmountUnit
import cash.p.terminal.wallet.amount.CoinAmountFormatter
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.entities.Currency
import cash.p.terminal.wallet.models.CoinPrice
import org.koin.java.KoinJavaComponent.inject
import java.math.BigDecimal

object BalanceViewHelper {

    fun getPrimaryAndSecondaryValues(
        item: BalanceItem,
        unit: AmountUnit,
        visible: Boolean,
        fullFormat: Boolean,
        currency: Currency,
        balanceViewType: BalanceViewType
    ): Pair<DeemedValue<String>, DeemedValue<String>> {
        val balance = item.balanceData.total
        val dimmed = item.state !is AdapterState.Synced
        val coinValueStr = coinValue(
            balance = balance,
            visible = visible,
            fullFormat = fullFormat,
            unit = unit,
            dimmed = dimmed
        )
        val currencyValueStr = currencyValue(
            balance = balance,
            coinPrice = item.coinPrice,
            visible = visible,
            fullFormat = fullFormat,
            currency = currency,
            dimmed = dimmed
        )

        val primaryValue: DeemedValue<String>
        val secondaryValue: DeemedValue<String>
        when (balanceViewType) {
            BalanceViewType.CoinThenFiat -> {
                primaryValue = coinValueStr
                secondaryValue = currencyValueStr
            }

            BalanceViewType.FiatThenCoin -> {
                primaryValue = currencyValueStr
                secondaryValue = coinValueStr
            }
        }
        return Pair(primaryValue, secondaryValue)
    }

    fun coinValue(
        balance: BigDecimal,
        visible: Boolean,
        fullFormat: Boolean,
        unit: AmountUnit,
        dimmed: Boolean
    ): DeemedValue<String> {
        val formatter = getKoinInstance<CoinAmountFormatter>()
        val formatted = if (fullFormat) {
            formatter.full(balance, unit, showCode = false)
        } else {
            formatter.short(balance, unit, showCode = false)
        }

        return DeemedValue(formatted, dimmed, visible)
    }

    fun currencyValue(
        balance: BigDecimal,
        coinPrice: CoinPrice?,
        visible: Boolean,
        fullFormat: Boolean,
        currency: Currency,
        dimmed: Boolean
    ): DeemedValue<String> {
        val dimmedOrExpired = dimmed || coinPrice?.expired ?: false
        val formatted = coinPrice?.value?.let { rate ->
            val balanceFiat = balance.multiply(rate)
            val numberFormatter: IAppNumberFormatter by inject(IAppNumberFormatter::class.java)
            if (fullFormat) {
                numberFormatter.formatFiatFull(balanceFiat, currency.symbol)
            } else {
                numberFormatter.formatFiatShort(balanceFiat, currency.symbol, 8)
            }
        } ?: ""

        return DeemedValue(formatted, dimmedOrExpired, visible)
    }

    fun rateValue(coinPrice: CoinPrice?, currency: Currency, visible: Boolean): DeemedValue<String> {
        val value = coinPrice?.let {
            val numberFormatter: IAppNumberFormatter by inject(IAppNumberFormatter::class.java)
            numberFormatter.formatFiatFull(coinPrice.value, currency.symbol)
        } ?: ""

        return DeemedValue(value, dimmed = coinPrice?.expired ?: false, visible = visible)
    }

}
