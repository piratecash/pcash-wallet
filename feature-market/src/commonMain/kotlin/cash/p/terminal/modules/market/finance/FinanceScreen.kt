package cash.p.terminal.modules.market.finance

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cash.p.terminal.modules.market.home.MarketSheetFrame
import cash.p.terminal.modules.market.home.MarketText
import cash.p.terminal.modules.market.home.SegmentedControl
import cash.p.terminal.resources.Button_Retry
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.SyncError
import cash.p.terminal.resources.market_finance
import cash.p.terminal.resources.market_finance_portfolio
import cash.p.terminal.resources.market_finance_staking
import cash.p.terminal.resources.market_pick_pcash
import cash.p.terminal.ui_compose.components.ButtonSecondaryDefault
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.StackingType
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

class FinanceActions(
    val onSelectTab: (FinanceTab) -> Unit = {},
    val onSelectStakingCoin: (StackingType) -> Unit = {},
    val onStakeInput: (String) -> Unit = {},
    val onInsertBalance: () -> Unit = {},
    val onCalculateStaking: (StackingType) -> Unit = {},
    /** Null while the staking page has to stay closed: no button. */
    val onOpenStaking: ((StackingType) -> Unit)? = {},
    val onOpenCoin: (String) -> Unit = {},
    val onCompare: (coinId: String, withId: String) -> Unit = { _, _ -> },
    val onShowWallet: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onClose: () -> Unit = {},
)

/** The finance sheet. Tabs follow the order of [FinanceTab]. */
@Composable
fun FinanceScreen(state: FinanceState, actions: FinanceActions, modifier: Modifier = Modifier) {
    MarketSheetFrame(
        title = stringResource(Res.string.market_finance),
        onClose = actions.onClose,
        modifier = modifier,
    ) {
        SegmentedControl(
            options = FinanceTab.entries,
            selected = state.tab,
            label = { stringResource(it.labelRes()) },
            onSelect = actions.onSelectTab,
            cornerRadius = 16.dp,
        )
        Spacer(Modifier.height(12.dp))
        when (state.tab) {
            FinanceTab.Staking -> StakingTab(state.staking, actions)
            FinanceTab.Portfolio -> PortfolioTab(state, actions)
            FinanceTab.PCash -> EcosystemTab(state, actions)
        }
    }
}

private fun FinanceTab.labelRes(): StringResource = when (this) {
    FinanceTab.Staking -> Res.string.market_finance_staking
    FinanceTab.Portfolio -> Res.string.market_finance_portfolio
    FinanceTab.PCash -> Res.string.market_pick_pcash
}

/** Market data failed while the balances are still there. */
@Composable
internal fun RetryNotice(onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MarketText(
            stringResource(Res.string.SyncError), ComposeAppTheme.typography.caption,
            ComposeAppTheme.colors.textSecondary, lineHeight = 16, modifier = Modifier.weight(1f), maxLines = 2,
        )
        ButtonSecondaryDefault(stringResource(Res.string.Button_Retry), onRetry)
    }
}
