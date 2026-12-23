package cash.p.terminal.modules.coin.page

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable

/** What the common scroll of the coin page shows under the identity and the price on the tabs but "Overview". */
@Composable
fun ColumnScope.CoinTabContent(tab: CoinPageTab, state: CoinPageState, actions: CoinPageActions) {
    when (tab) {
        CoinPageTab.Analytics -> AnalyticsTab(state, actions)
        CoinPageTab.Markets -> MarketsTab(state, actions)
        CoinPageTab.Overview -> Unit
    }
}
