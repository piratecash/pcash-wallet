package cash.p.terminal.modules.transactions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.ui.compose.components.ListEmptyView
import cash.p.terminal.ui.compose.components.ScreenMessageWithAction
import cash.p.terminal.ui_compose.components.ButtonSecondaryDefault
import cash.p.terminal.ui_compose.components.HSCircularProgressIndicator
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.subhead2_grey
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Balance_SearchingTransactions
import cash.p.terminal.resources.ic_not_found
import cash.p.terminal.resources.transactions_empty_search_results
import cash.p.terminal.resources.transactions_search_continue
import cash.p.terminal.resources.transactions_search_no_more_in_last
import cash.p.terminal.resources.transactions_search_no_more_in_period
import cash.p.terminal.resources.transactions_search_not_found_in_last
import cash.p.terminal.resources.transactions_search_not_found_in_period

@Composable
fun SearchEmptyResultsView() {
    ListEmptyView(
        text = stringResource(Res.string.transactions_empty_search_results),
        icon = Res.drawable.ic_not_found
    )
}


@Composable
fun SearchInProgressView(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        HSCircularProgressIndicator()
        VSpacer(16.dp)
        subhead2_grey(
            text = stringResource(Res.string.Balance_SearchingTransactions),
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * A search that stopped after [scannedCount] records without a new result. Without results it replaces
 * the list; with results it is the list footer. [inPeriod]: the records scanned are of the applied period.
 */
@Composable
fun SearchPausedView(
    scannedCount: String,
    hasResults: Boolean,
    inPeriod: Boolean,
    onSearchFurther: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val searchFurtherButton = @Composable {
        ButtonSecondaryDefault(
            title = stringResource(Res.string.transactions_search_continue),
            onClick = onSearchFurther,
        )
    }
    if (!hasResults) {
        ScreenMessageWithAction(
            text = stringResource(
                if (inPeriod) Res.string.transactions_search_not_found_in_period
                else Res.string.transactions_search_not_found_in_last,
                scannedCount,
            ),
            icon = Res.drawable.ic_not_found,
            modifier = modifier,
            actionsComposable = searchFurtherButton,
        )
        return
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        subhead2_grey(
            text = stringResource(
                if (inPeriod) Res.string.transactions_search_no_more_in_period
                else Res.string.transactions_search_no_more_in_last,
                scannedCount,
            ),
            textAlign = TextAlign.Center,
        )
        VSpacer(16.dp)
        searchFurtherButton()
    }
}

@Preview
@Composable
private fun SearchPausedViewNoResultsPreview() {
    ComposeAppTheme {
        SearchPausedView(scannedCount = "10,000", hasResults = false, inPeriod = false, onSearchFurther = {})
    }
}

@Preview
@Composable
private fun SearchPausedViewNoResultsInPeriodPreview() {
    ComposeAppTheme {
        SearchPausedView(scannedCount = "10,000", hasResults = false, inPeriod = true, onSearchFurther = {})
    }
}

@Preview
@Composable
private fun SearchPausedViewFooterPreview() {
    ComposeAppTheme {
        SearchPausedView(scannedCount = "20,000", hasResults = true, inPeriod = false, onSearchFurther = {})
    }
}

@Preview
@Composable
private fun SearchPausedViewFooterInPeriodPreview() {
    ComposeAppTheme {
        SearchPausedView(scannedCount = "20,000", hasResults = true, inPeriod = true, onSearchFurther = {})
    }
}
