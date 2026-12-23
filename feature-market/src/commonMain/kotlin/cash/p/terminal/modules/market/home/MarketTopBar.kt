package cash.p.terminal.modules.market.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import cash.p.terminal.modules.market.MarketModule.Tab
import cash.p.terminal.resources.Button_Search
import cash.p.terminal.resources.Market_Title
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ic_manage_2_24
import cash.p.terminal.resources.ic_market_coins
import cash.p.terminal.resources.ic_search
import cash.p.terminal.resources.market_finance
import cash.p.terminal.resources.market_search_hint
import cash.p.terminal.resources.market_settings_title
import cash.p.terminal.ui_compose.components.SearchBarRow
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.stringResource

private const val SEARCH_ICON_SIZE = 24

@Composable
fun MarketTopBar(
    onFinance: () -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth().height(62.dp).testTag("top"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MarketText(
            text = stringResource(Res.string.Market_Title),
            style = ComposeAppTheme.typography.title3,
            color = ComposeAppTheme.colors.textPrimary,
            lineHeight = 32,
            modifier = Modifier.padding(start = 12.dp).testTag("title"),
        )
        Spacer(Modifier.weight(1f))
        Row(
            modifier = Modifier.testTag("finance").height(44.dp)
                .textActionClickable(onClick = onFinance).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            MarketIcon(Res.drawable.ic_market_coins, ComposeAppTheme.colors.brandDefault, 18.dp)
            MarketText(
                text = stringResource(Res.string.market_finance),
                style = ComposeAppTheme.typography.subhead1,
                color = ComposeAppTheme.colors.brandDefault,
                lineHeight = 17,
            )
        }
        MarketIconButton(
            Res.drawable.ic_search, stringResource(Res.string.Button_Search),
            ComposeAppTheme.colors.brandDefault, 48.dp, SEARCH_ICON_SIZE.dp, onSearch,
            Modifier.testTag("search"),
        )
        MarketIconButton(
            Res.drawable.ic_manage_2_24, stringResource(Res.string.market_settings_title),
            ComposeAppTheme.colors.textSecondary, 48.dp, 24.dp, onSettings,
            Modifier.testTag("settings"),
        )
        Spacer(Modifier.width(6.dp))
    }
}

@Composable
fun MarketSearchBar(
    query: String,
    resetCount: Int,
    tab: Tab,
    onQueryChange: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val focus = remember { FocusRequester() }
    // A mouse click on a tab takes the focus; the open search gets it back.
    LaunchedEffect(tab) { focus.requestFocus() }
    SearchBarRow(
        query = query,
        onQueryChange = onQueryChange,
        onBack = onClose,
        modifier = modifier.testTag("top"),
        placeholder = stringResource(Res.string.market_search_hint),
        endPadding = 12.dp,
        windowInsets = WindowInsets(0),
        resetKey = resetCount,
        focusRequester = focus,
    )
}
