package cash.p.terminal.featureStacking.ui.calculatorScreen

import cash.p.terminal.featureStacking.ui.staking.StackingType

internal class CalculatorActions(
    val onOpen: (StackingType, String) -> Unit,
    val onValueChange: (String) -> Unit,
)
