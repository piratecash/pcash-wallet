package cash.p.terminal.modules.coin.page

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.modules.market.converter.ConverterUnit
import cash.p.terminal.modules.market.home.LoadStatus
import cash.p.terminal.modules.market.home.LoadingBox
import cash.p.terminal.modules.market.home.MarketIcon
import cash.p.terminal.modules.market.home.MarketSheetFrame
import cash.p.terminal.modules.market.home.MarketText
import cash.p.terminal.modules.market.home.MessageBox
import cash.p.terminal.modules.market.home.PickRow
import cash.p.terminal.modules.market.home.SheetSectionTitle
import cash.p.terminal.modules.market.picker.CoinPickerState
import cash.p.terminal.resources.Button_Retry
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.SyncError
import cash.p.terminal.resources.coin_picker_currencies
import cash.p.terminal.resources.ic_market_check
import cash.p.terminal.resources.ic_search
import cash.p.terminal.resources.ic_sync_error
import cash.p.terminal.resources.market_not_found
import cash.p.terminal.resources.market_search_hint
import cash.p.terminal.ui_compose.components.ButtonSecondaryDefault
import cash.p.terminal.ui_compose.components.SearchField
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.stringResource

class PickerTitles(val popular: String, val crypto: String, val hasPrices: Boolean)

/** A list of coins (and for the converter currencies) to choose one from; without [titles] it has no search either. */
@Composable
fun CoinPickerSheetContent(
    title: String,
    state: CoinPickerState,
    titles: PickerTitles?,
    onQueryChange: (String) -> Unit,
    onPick: (ConverterUnit) -> Unit,
    onRetry: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    MarketSheetFrame(title = title, onClose = onClose, modifier = modifier, isFull = true) {
        if (titles != null) {
            SearchField(
                query = state.query,
                onQueryChange = onQueryChange,
                modifier = Modifier.testTag("peerSearch"),
                placeholder = stringResource(Res.string.market_search_hint),
                plateColor = ComposeAppTheme.colors.backgroundBase,
            )
        }
        when {
            state.status == LoadStatus.Error && state.coins.isEmpty() -> MessageBox(
                stringResource(Res.string.SyncError), Res.drawable.ic_sync_error,
            ) { ButtonSecondaryDefault(stringResource(Res.string.Button_Retry), onRetry) }

            state.status == LoadStatus.Loading && state.coins.isEmpty() -> LoadingBox()
            state.coins.isEmpty() && state.currencies.isEmpty() -> MessageBox(
                stringResource(Res.string.market_not_found), Res.drawable.ic_search,
            ) {}

            else -> PickerLists(state, titles, onPick)
        }
    }
}

@Composable
private fun PickerLists(state: CoinPickerState, titles: PickerTitles?, onPick: (ConverterUnit) -> Unit) = Column {
    if (titles != null && state.popular.isNotEmpty()) {
        SheetSectionTitle(titles.popular)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            state.popular.forEach { PopularChip(it.unit, it.isSelected) { onPick(it.unit) } }
        }
    }
    if (state.currencies.isNotEmpty()) {
        SheetSectionTitle(stringResource(Res.string.coin_picker_currencies))
        state.currencies.forEach { UnitRow(it.unit, it.name, it.isSelected) { onPick(it.unit) } }
    }
    if (state.coins.isNotEmpty()) {
        titles?.let { SheetSectionTitle(it.crypto) }
        state.coins.forEach {
            val onClick = { onPick(it.unit) }
            when {
                titles == null -> PickRow(it.item, onClick, it.isSelected)
                titles.hasPrices -> PickRow(it.item.copy(rank = null), onClick, it.isSelected, hasCheck = it.isSelected)
                else -> UnitRow(it.unit, it.item.name.orEmpty(), it.isSelected, onClick)
            }
        }
    }
}

@Composable
private fun PopularChip(unit: ConverterUnit, isSelected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier.testTag("peer").height(44.dp).clip(RoundedCornerShape(16.dp))
            .background(with(ComposeAppTheme.colors) { if (isSelected) brandDefault15 else backgroundBase })
            .clickable(onClick = onClick).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        UnitToken(unit, 23)
        MarketText(
            unit.symbol, ComposeAppTheme.typography.subhead1,
            if (isSelected) ComposeAppTheme.colors.brandDefault else ComposeAppTheme.colors.textPrimary, 18,
        )
    }
}

@Composable
private fun UnitRow(unit: ConverterUnit, name: String, isSelected: Boolean, onClick: () -> Unit) {
    Box(Modifier.testTag("pickRow").fillMaxWidth().height(62.dp).clickable(onClick = onClick)) {
        Row(
            Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            UnitToken(unit, 32)
            Column(Modifier.weight(1f)) {
                MarketText(
                    unit.symbol, ComposeAppTheme.typography.headline2,
                    with(ComposeAppTheme.colors) { if (isSelected) brandDefault else textPrimary }, 21,
                )
                MarketText(name, ComposeAppTheme.typography.subhead2, ComposeAppTheme.colors.textSecondary, 18)
            }
            if (isSelected) MarketIcon(Res.drawable.ic_market_check, ComposeAppTheme.colors.brandDefault, 19.dp)
        }
        HorizontalDivider(Modifier.align(Alignment.BottomStart), color = ComposeAppTheme.colors.borderDivider)
    }
}

@Preview
@Composable
private fun CoinPickerSheetPreview() {
    ComposeAppTheme {
        CoinPickerSheetContent(
            title = "Из какой валюты", state = CoinPageSamples.picker,
            titles = PickerTitles("Популярные", "Криптовалюты", hasPrices = false),
            onQueryChange = {}, onPick = {}, onRetry = {}, onClose = {},
        )
    }
}
