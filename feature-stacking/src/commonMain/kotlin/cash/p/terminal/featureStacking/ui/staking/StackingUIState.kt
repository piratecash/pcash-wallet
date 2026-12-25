package cash.p.terminal.featureStacking.ui.staking

import cash.p.terminal.ui_compose.components.TabItem
import cash.p.terminal.wallet.StackingType

internal data class StackingUIState(
    val tabs: List<TabItem<StackingType>>
)
