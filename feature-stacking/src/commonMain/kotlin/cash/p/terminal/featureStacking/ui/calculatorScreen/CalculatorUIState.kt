package cash.p.terminal.featureStacking.ui.calculatorScreen

import cash.p.terminal.featureStacking.ui.staking.StackingType

/** [input] tells the empty field from an invalid amount; [error] means the request itself failed. */
internal data class CalculatorUIState(
    val amount: String = "",
    val stackingType: StackingType = StackingType.PCASH,
    val input: CalculatorInput = CalculatorInput.Empty,
    val error: Boolean = false,
    val coinSecondary: String = "",
    val coinExchange: String = "",
    val calculateResult: List<CalculatorItem> = emptyList(),
)
