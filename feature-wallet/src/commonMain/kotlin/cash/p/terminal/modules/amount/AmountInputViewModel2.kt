package cash.p.terminal.modules.amount

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import cash.p.terminal.wallet.amount.AmountUnit
import cash.p.terminal.wallet.amount.CoinAmountFormatter
import io.horizontalsystems.core.AmountInputResult
import io.horizontalsystems.core.entities.CurrencyValue
import io.horizontalsystems.core.parseAmountInput
import java.math.BigDecimal
import java.math.RoundingMode
import cash.p.terminal.core.getKoinInstance
import io.horizontalsystems.core.IAppNumberFormatter

class AmountInputViewModel2(
    private val unit: AmountUnit,
    private val fiatDecimal: Int,
    private var inputType: AmountInputType
) : ViewModel() {

    private var availableBalance = BigDecimal.ZERO

    var isMaxEnabled by mutableStateOf(false)
        private set

    var inputPrefix by mutableStateOf<String?>(null)
        private set

    /** The unit of the number in the field; null while it is a fiat amount. */
    var inputUnit by mutableStateOf<AmountUnit?>(null)
        private set

    var hint by mutableStateOf<String?>(null)
        private set

    var coinAmount: BigDecimal? = null
        private set

    private var rate: CurrencyValue? = null
    private var currencyAmount: BigDecimal? = null

    init {
        refreshHint()
        refreshInputPrefix()
    }

    fun onEnterAmount(text: String) {
        val amount = (parse(text) as? AmountInputResult.Valid)?.value?.stripTrailingZeros()

        when (inputType) {
            AmountInputType.COIN -> setCoinAmount(amount)
            AmountInputType.CURRENCY -> setCurrencyAmount(amount)
        }

        refreshHint()
    }

    fun onClickMax() {
        setCoinAmount(availableBalance)
        refreshHint()
    }

    /** A payment link may carry more decimals than the coin has: the field shows what will really be sent. */
    fun setCoinAmountExternal(amount: BigDecimal) {
        val fits = amount.scale() <= unit.coinDecimals
        setCoinAmount(if (fits) amount else amount.setScale(unit.coinDecimals, RoundingMode.DOWN).stripTrailingZeros())
        refreshHint()
    }

    private fun setCurrencyAmount(amount: BigDecimal?) {
        currencyAmount = amount
        calculateCoinAmount()
    }

    private fun setCoinAmount(amount: BigDecimal?) {
        coinAmount = amount
        calculateCurrencyAmount()
    }

    private fun calculateCurrencyAmount() {
        currencyAmount = rate?.let { rate ->
            coinAmount?.times(rate.value)?.setScale(fiatDecimal, RoundingMode.DOWN)?.stripTrailingZeros()
        }
    }

    private fun calculateCoinAmount() {
        coinAmount = rate?.let { rate ->
            currencyAmount?.divide(rate.value, unit.coinDecimals, RoundingMode.CEILING)
                ?.stripTrailingZeros()
        }
    }

    fun getEnterAmount(): String {
        val amount = when (inputType) {
            AmountInputType.COIN -> coinAmount?.let(unit::fromCoin)
            AmountInputType.CURRENCY -> currencyAmount
        }
        return amount?.toPlainString() ?: ""
    }

    private fun refreshHint() {
        val tmpRate = rate

        hint = if (tmpRate == null) {
            null
        } else {
            when (inputType) {
                AmountInputType.COIN -> {
                    getKoinInstance<IAppNumberFormatter>().format(
                        currencyAmount ?: BigDecimal.ZERO, fiatDecimal, fiatDecimal, prefix = tmpRate.currency.symbol
                    )
                }

                AmountInputType.CURRENCY -> {
                    getKoinInstance<CoinAmountFormatter>().full(coinAmount ?: BigDecimal.ZERO, unit)
                }
            }
        }
    }

    fun setInputType(inputType: AmountInputType) {
        this.inputType = inputType

        refreshHint()
        refreshInputPrefix()
    }

    fun setAvailableBalance(availableBalance: BigDecimal) {
        this.availableBalance = availableBalance
        refreshIsMaxEnabled()
    }

    fun setRate(rate: CurrencyValue?) {
        this.rate = rate

        when (inputType) {
            AmountInputType.COIN -> calculateCurrencyAmount()
            AmountInputType.CURRENCY -> calculateCoinAmount()
        }

        refreshHint()
    }

    private fun refreshIsMaxEnabled() {
        isMaxEnabled = availableBalance > BigDecimal.ZERO
    }

    private fun refreshInputPrefix() {
        inputPrefix = when (inputType) {
            AmountInputType.COIN -> null
            AmountInputType.CURRENCY -> rate?.currency?.symbol
        }
        inputUnit = unit.takeIf { inputType == AmountInputType.COIN }
    }

    fun isValid(text: String): Boolean = parse(text) != AmountInputResult.Invalid

    private fun parse(text: String): AmountInputResult = when (inputType) {
        AmountInputType.COIN -> unit.parse(text)
        AmountInputType.CURRENCY -> parseAmountInput(text, null)
    }

}
