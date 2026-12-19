package cash.p.terminal.featureStacking.ui.calculatorScreen

import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.p.terminal.featureStacking.ui.stackingCoinScreen.StakingPriceProvider
import cash.p.terminal.featureStacking.ui.stackingCoinScreen.attempt
import cash.p.terminal.featureStacking.ui.stackingCoinScreen.stakingFiat
import cash.p.terminal.featureStacking.ui.staking.StackingType
import cash.p.terminal.network.pirate.domain.enity.CalculatorItemData
import cash.p.terminal.network.pirate.domain.repository.PiratePlaceRepository
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.CurrencyManager
import io.horizontalsystems.core.IAppNumberFormatter
import java.math.BigDecimal
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val DEBOUNCE_MS = 300L
private const val COIN_FRACTION_DIGITS = 5
private const val WDASH_FRACTION_DIGITS = 8

internal class CalculatorViewModel(
    private val piratePlaceRepository: PiratePlaceRepository,
    private val priceProvider: StakingPriceProvider,
    private val currencyManager: CurrencyManager,
    private val numberFormatter: IAppNumberFormatter,
) : ViewModel() {

    private val logger = Logger.withTag("CalculatorViewModel")
    private val _uiState = mutableStateOf(CalculatorUIState())
    val uiState: State<CalculatorUIState> get() = _uiState

    private var calculatorJob: Job? = null

    /** Each opening starts from a cleared state, so nothing computed earlier can reappear. */
    fun open(type: StackingType, amount: String) {
        calculatorJob?.cancel()
        _uiState.value = CalculatorUIState(stackingType = type)
        setCalculatorValue(amount)
    }

    /** Every change drops the old result and cancels the older request. */
    fun setCalculatorValue(value: String) {
        calculatorJob?.cancel()
        val input = parseCalculatorInput(value)
        val type = _uiState.value.stackingType
        _uiState.value = CalculatorUIState(amount = value, stackingType = type, input = input)
        val amount = (input as? CalculatorInput.Valid)?.amount ?: return
        calculatorJob = viewModelScope.launch {
            delay(DEBOUNCE_MS)
            calculate(type, amount)
        }
    }

    private suspend fun calculate(type: StackingType, amount: BigDecimal) {
        val currency = currencyManager.baseCurrency
        val result = attempt {
            piratePlaceRepository.getCalculatorData(type.apiCode, amount).items to
                priceProvider.price(type, currency.code)
        }
        val (items, price) = result.getOrElse {
            logger.d { "Calculator request failed: ${it::class.simpleName}" }
            _uiState.value = _uiState.value.copy(error = true)
            return
        }
        fun fiat(value: BigDecimal) = price?.let {
            numberFormatter.stakingFiat(value * it, currency.symbol)
        }
        _uiState.value = _uiState.value.copy(
            calculateResult = items.map { it.toItem(type, ::fiat) },
            coinSecondary = currency.code,
            coinExchange = fiat(amount)?.let { "${amount.toPlainString()} ${type.ticker} = $it" }.orEmpty(),
        )
    }

    private fun CalculatorItemData.toItem(type: StackingType, fiat: (BigDecimal) -> String?) = CalculatorItem(
        period = periodType,
        amount = "+" + numberFormatter.format(
            amount, 0, if (type == StackingType.WDASH) WDASH_FRACTION_DIGITS else COIN_FRACTION_DIGITS
        ),
        amountSecondary = fiat(amount)?.let { "+$it" }.orEmpty(),
    )
}
