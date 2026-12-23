package cash.p.terminal.modules.coin.page

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.modules.market.converter.ConverterUnit
import cash.p.terminal.modules.market.home.GAP
import cash.p.terminal.modules.market.home.MarketIcon
import cash.p.terminal.modules.market.home.MarketSheetButton
import cash.p.terminal.modules.market.home.MarketSheetFrame
import cash.p.terminal.modules.market.home.MarketText
import cash.p.terminal.modules.market.home.SegmentedControl
import cash.p.terminal.modules.market.home.SheetOption
import cash.p.terminal.modules.market.home.SheetSectionTitle
import cash.p.terminal.resources.Button_Apply
import cash.p.terminal.resources.Button_Done
import cash.p.terminal.resources.Button_Reset
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.coin_ath_help
import cash.p.terminal.resources.coin_ath_help_text
import cash.p.terminal.resources.coin_atl_help
import cash.p.terminal.resources.coin_atl_help_text
import cash.p.terminal.resources.coin_cap_help
import cash.p.terminal.resources.coin_chart_rank
import cash.p.terminal.resources.coin_circulating_help
import cash.p.terminal.resources.coin_circulating_help_text
import cash.p.terminal.resources.coin_fdv
import cash.p.terminal.resources.coin_fdv_help
import cash.p.terminal.resources.coin_help_chart
import cash.p.terminal.resources.coin_help_chart_text
import cash.p.terminal.resources.coin_help_extremes
import cash.p.terminal.resources.coin_help_extremes_text
import cash.p.terminal.resources.coin_help_market_title
import cash.p.terminal.resources.coin_history_change
import cash.p.terminal.resources.coin_history_change_text
import cash.p.terminal.resources.coin_history_title
import cash.p.terminal.resources.coin_market_chart_button
import cash.p.terminal.resources.coin_market_converter_button
import cash.p.terminal.resources.coin_market_not_marked
import cash.p.terminal.resources.coin_market_rank
import cash.p.terminal.resources.coin_market_rate
import cash.p.terminal.resources.coin_market_share
import cash.p.terminal.resources.coin_market_verification
import cash.p.terminal.resources.coin_market_verified
import cash.p.terminal.resources.coin_markets_help_order
import cash.p.terminal.resources.coin_markets_help_order_text
import cash.p.terminal.resources.coin_markets_help_verified
import cash.p.terminal.resources.coin_markets_help_verified_text
import cash.p.terminal.resources.coin_markets_help_volume
import cash.p.terminal.resources.coin_markets_help_volume_text
import cash.p.terminal.resources.coin_markets_only_verified
import cash.p.terminal.resources.coin_markets_settings_metric
import cash.p.terminal.resources.coin_markets_settings_pairs
import cash.p.terminal.resources.coin_markets_title
import cash.p.terminal.resources.coin_markets_unit_percent
import cash.p.terminal.resources.coin_markets_unit_volume
import cash.p.terminal.resources.coin_max_help
import cash.p.terminal.resources.coin_max_supply
import cash.p.terminal.resources.coin_pair_compare_help
import cash.p.terminal.resources.coin_pair_compare_help_text
import cash.p.terminal.resources.coin_pair_rate_help
import cash.p.terminal.resources.coin_pair_rate_help_text
import cash.p.terminal.resources.coin_pairs_title
import cash.p.terminal.resources.coin_quote_all
import cash.p.terminal.resources.coin_quote_share_section
import cash.p.terminal.resources.coin_quote_title
import cash.p.terminal.resources.coin_range_title
import cash.p.terminal.resources.coin_rank_help_text
import cash.p.terminal.resources.coin_supply_title
import cash.p.terminal.resources.coin_total_help
import cash.p.terminal.resources.coin_total_supply
import cash.p.terminal.resources.coin_volume_help
import cash.p.terminal.resources.coin_volume_help_text
import cash.p.terminal.resources.ic_market_calculator
import cash.p.terminal.resources.ic_market_chart_line
import cash.p.terminal.resources.market_all
import cash.p.terminal.resources.market_settings_title
import cash.p.terminal.resources.market_sort_cap
import cash.p.terminal.resources.market_volume_caption
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private class HelpNote(val title: StringResource, val text: StringResource)

private fun AnalyticsHelp.title(): StringResource = when (this) {
    AnalyticsHelp.Price -> Res.string.coin_range_title
    AnalyticsHelp.Pairs -> Res.string.coin_pairs_title
    AnalyticsHelp.History -> Res.string.coin_history_title
    AnalyticsHelp.Market -> Res.string.coin_help_market_title
    AnalyticsHelp.Supply -> Res.string.coin_supply_title
}

private fun AnalyticsHelp.notes(): List<HelpNote> = when (this) {
    AnalyticsHelp.Price -> listOf(
        HelpNote(Res.string.coin_help_extremes, Res.string.coin_help_extremes_text),
        HelpNote(Res.string.coin_help_chart, Res.string.coin_help_chart_text),
    )

    AnalyticsHelp.Pairs -> listOf(
        HelpNote(Res.string.coin_pair_rate_help, Res.string.coin_pair_rate_help_text),
        HelpNote(Res.string.coin_pair_compare_help, Res.string.coin_pair_compare_help_text),
    )

    AnalyticsHelp.History -> listOf(
        HelpNote(Res.string.coin_ath_help, Res.string.coin_ath_help_text),
        HelpNote(Res.string.coin_atl_help, Res.string.coin_atl_help_text),
        HelpNote(Res.string.coin_history_change, Res.string.coin_history_change_text),
    )

    AnalyticsHelp.Market -> listOf(
        HelpNote(Res.string.market_sort_cap, Res.string.coin_cap_help),
        HelpNote(Res.string.coin_chart_rank, Res.string.coin_rank_help_text),
        HelpNote(Res.string.coin_volume_help, Res.string.coin_volume_help_text),
        HelpNote(Res.string.coin_fdv, Res.string.coin_fdv_help),
    )

    AnalyticsHelp.Supply -> listOf(
        HelpNote(Res.string.coin_circulating_help, Res.string.coin_circulating_help_text),
        HelpNote(Res.string.coin_total_supply, Res.string.coin_total_help),
        HelpNote(Res.string.coin_max_supply, Res.string.coin_max_help),
    )
}

@Composable
fun AnalyticsHelpSheetContent(
    section: AnalyticsHelp,
    symbol: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val title = stringResource(section.title(), symbol)
    HelpSheet(title, symbol, section.notes(), onClose, modifier)
}

@Composable
fun MarketsHelpSheetContent(symbol: String, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val notes = listOf(
        HelpNote(Res.string.coin_markets_help_volume, Res.string.coin_markets_help_volume_text),
        HelpNote(Res.string.coin_markets_help_order, Res.string.coin_markets_help_order_text),
        HelpNote(Res.string.coin_markets_help_verified, Res.string.coin_markets_help_verified_text),
    )
    HelpSheet(stringResource(Res.string.coin_markets_title), symbol, notes, onClose, modifier)
}

@Composable
private fun HelpSheet(
    title: String,
    symbol: String,
    notes: List<HelpNote>,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    MarketSheetFrame(
        title = title,
        onClose = onClose,
        modifier = modifier,
        footer = { MarketSheetButton(stringResource(Res.string.Button_Done), onClose) },
    ) {
        notes.forEach { note ->
            Column(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 16.dp).testTag("helpNote")) {
                MarketText(
                    stringResource(note.title, symbol), ComposeAppTheme.typography.headline2,
                    ComposeAppTheme.colors.textPrimary, 20, maxLines = 3,
                )
                Spacer(Modifier.height(4.dp))
                MarketText(
                    stringResource(note.text, symbol), ComposeAppTheme.typography.subhead2,
                    ComposeAppTheme.colors.textSecondary, 22, maxLines = 12,
                )
            }
        }
    }
}

@Composable
fun MarketsSettingsSheetContent(
    settings: MarketsSettings,
    canFilterVerified: Boolean,
    currencyCode: String,
    symbol: String,
    onApply: (MarketsSettings) -> Unit,
    onReset: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    MarketSheetFrame(
        title = stringResource(Res.string.market_settings_title),
        onClose = onClose,
        modifier = modifier,
        footer = {
            Column {
                MarketSheetButton(stringResource(Res.string.Button_Apply), { onApply(draft) })
                SheetLinkButton("sreset", stringResource(Res.string.Button_Reset), null, onReset)
            }
        },
    ) {
        if (canFilterVerified) {
            SheetSectionTitle(stringResource(Res.string.coin_markets_settings_pairs))
            SegmentedControl(
                options = listOf(false, true),
                selected = draft.verifiedOnly,
                label = {
                    stringResource(if (it) Res.string.coin_markets_only_verified else Res.string.market_all)
                },
                onSelect = { draft = draft.copy(verifiedOnly = it) },
            )
        }
        SheetSectionTitle(stringResource(Res.string.coin_markets_settings_metric))
        VolumeUnit.entries.forEach { unit ->
            SheetOption(unit.label(currencyCode, symbol), unit == draft.unit, { draft = draft.copy(unit = unit) },
                dense = true)
        }
    }
}

@Composable
private fun VolumeUnit.label(currencyCode: String, symbol: String): String = when (this) {
    VolumeUnit.Fiat -> stringResource(Res.string.coin_markets_unit_volume, currencyCode)
    VolumeUnit.Coins -> stringResource(Res.string.coin_markets_unit_volume, symbol)
    VolumeUnit.Percent -> stringResource(Res.string.coin_markets_unit_percent)
}

@Composable
fun QuoteSheetContent(
    markets: CoinMarkets,
    symbol: String,
    onPick: (String?) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    MarketSheetFrame(stringResource(Res.string.coin_quote_title), onClose, modifier) {
        SheetOption(stringResource(Res.string.coin_quote_all), markets.settings.quote == null, { onPick(null) },
            dense = true)
        SheetSectionTitle(stringResource(Res.string.coin_quote_share_section))
        markets.quotes.forEach { group ->
            val isSelected = group.quote == markets.settings.quote
            SheetOption(
                text = "$symbol/${group.quote ?: GAP}",
                selected = isSelected,
                onClick = { group.quote?.let(onPick) },
                dense = true,
            ) {
                MarketText(
                    group.share, ComposeAppTheme.typography.caption,
                    if (isSelected) ComposeAppTheme.colors.brandDefault else ComposeAppTheme.colors.textSecondary, 16,
                    textAlign = TextAlign.End,
                )
                Spacer(Modifier.width(16.dp))
            }
        }
    }
}

@Composable
fun MarketSheetContent(
    row: CoinMarketRow,
    onCompare: (String) -> Unit,
    onConvert: (ConverterUnit) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val pair = "${row.base}/${row.quote}"
    val compareId = row.compareCoinId
    val converterUnit = row.converterUnit
    MarketSheetFrame(
        title = pair,
        onClose = onClose,
        modifier = modifier,
        footer = {
            MarketActions(
                pair = pair,
                onCompare = compareId?.let { { onCompare(it) } },
                onConvert = converterUnit?.let { { onConvert(it) } },
            )
        },
    ) {
        MarketIntro(row)
        MarketFact(stringResource(Res.string.coin_market_rate, row.base), row.rate, "mrate")
        MarketFact(stringResource(Res.string.market_volume_caption), row.volumeFiat, "mvolume", row.volumeCoins)
        MarketFact(stringResource(Res.string.coin_market_share), row.share, "mshare")
        row.isVerified?.let {
            val text = stringResource(if (it) Res.string.coin_market_verified else Res.string.coin_market_not_marked)
            MarketFact(stringResource(Res.string.coin_market_verification), text, "mcheck")
        }
    }
}

@Composable
private fun MarketIntro(row: CoinMarketRow) {
    Row(
        Modifier.fillMaxWidth().testTag("mintro").padding(top = 6.dp, bottom = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ExchangeLogo(row.exchangeImageUrl, 40)
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                MarketText(row.exchange, ComposeAppTheme.typography.headline2, ComposeAppTheme.colors.textPrimary, 22)
                if (row.isVerified == true) VerifiedBadge()
            }
            MarketText(
                stringResource(Res.string.coin_market_rank, row.number), ComposeAppTheme.typography.subhead2,
                ComposeAppTheme.colors.textSecondary, 18,
            )
        }
    }
}

@Composable
private fun MarketFact(label: String, value: String, tag: String, secondary: String? = null) {
    Column(Modifier.fillMaxWidth().testTag(tag)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MarketText(label, ComposeAppTheme.typography.subhead2, ComposeAppTheme.colors.textSecondary, 18,
                Modifier.weight(1f))
            Column(horizontalAlignment = Alignment.End) {
                MarketText(value, ComposeAppTheme.typography.subhead2, ComposeAppTheme.colors.textPrimary, 18,
                    textAlign = TextAlign.End)
                secondary?.let {
                    MarketText(it, ComposeAppTheme.typography.caption, ComposeAppTheme.colors.textSecondary, 16,
                        textAlign = TextAlign.End)
                }
            }
        }
        HorizontalDivider(color = ComposeAppTheme.colors.borderDivider)
    }
}

@Composable
private fun MarketActions(pair: String, onCompare: (() -> Unit)?, onConvert: (() -> Unit)?) {
    Column(Modifier.padding(top = 4.dp)) {
        if (onCompare != null) {
            MarketSheetButton(
                stringResource(Res.string.coin_market_chart_button, pair), onCompare,
                    icon = Res.drawable.ic_market_chart_line,
            )
        }
        if (onConvert != null) {
            val text = stringResource(Res.string.coin_market_converter_button, pair)
            if (onCompare == null) {
                MarketSheetButton(text, onConvert, icon = Res.drawable.ic_market_calculator)
            } else {
                SheetLinkButton("mconvert", text, Res.drawable.ic_market_calculator, onConvert)
            }
        }
    }
}

/** The quiet action under the primary button of a sheet. */
@Composable
internal fun SheetLinkButton(
    tag: String,
    text: String,
    icon: DrawableResource?,
    onClick: () -> Unit,
    trailingIcon: DrawableResource? = null,
) {
    Row(
        Modifier.fillMaxWidth().height(48.dp).clickable(onClick = onClick).testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        icon?.let { MarketIcon(it, ComposeAppTheme.colors.brandDefault, 17.dp) }
        MarketText(text, ComposeAppTheme.typography.subhead1, ComposeAppTheme.colors.brandDefault, 17)
        trailingIcon?.let { MarketIcon(it, ComposeAppTheme.colors.brandDefault, 17.dp) }
    }
}

@Preview
@Composable
private fun CoinTabSheetsPreview() {
    ComposeAppTheme {
        Column(Modifier.height(640.dp)) {
            MarketSheetContent(CoinTabSamples.marketRows.first(), {}, {}, {})
        }
    }
}
