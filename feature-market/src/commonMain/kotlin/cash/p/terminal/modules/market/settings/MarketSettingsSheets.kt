package cash.p.terminal.modules.market.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import cash.p.terminal.modules.market.home.ConfigureOption
import cash.p.terminal.modules.market.home.MarketIcon
import cash.p.terminal.modules.market.home.MarketIconButton
import cash.p.terminal.modules.market.home.MarketSheetButton
import cash.p.terminal.modules.market.home.MarketSheetFrame
import cash.p.terminal.modules.market.home.MarketText
import cash.p.terminal.modules.market.home.SegmentedControl
import cash.p.terminal.modules.market.home.SheetOption
import cash.p.terminal.modules.market.home.SheetSectionTitle
import cash.p.terminal.modules.market.home.titleRes
import cash.p.terminal.resources.Button_Apply
import cash.p.terminal.resources.Button_Done
import cash.p.terminal.resources.Button_Remove
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ic_market_chevron_down
import cash.p.terminal.resources.ic_market_chevron_up
import cash.p.terminal.resources.ic_market_circle_plus
import cash.p.terminal.resources.ic_market_circle_x
import cash.p.terminal.resources.market_metrics_add
import cash.p.terminal.resources.market_metrics_order
import cash.p.terminal.resources.market_metrics_page_size
import cash.p.terminal.resources.market_metrics_preset
import cash.p.terminal.resources.market_metrics_reset
import cash.p.terminal.resources.market_metrics_title
import cash.p.terminal.resources.market_move_down
import cash.p.terminal.resources.market_move_up
import cash.p.terminal.resources.market_settings_collections
import cash.p.terminal.resources.market_settings_list_section
import cash.p.terminal.resources.market_settings_sparklines
import cash.p.terminal.resources.market_settings_title
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun MarketSettingsSheetContent(
    settings: MarketListSettings,
    onCollectionsChange: (Boolean) -> Unit,
    onSparklinesChange: (Boolean) -> Unit,
    onConfigure: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    MarketSheetFrame(
        title = stringResource(Res.string.market_settings_title),
        onClose = onClose,
        modifier = modifier,
        footer = { MarketSheetButton(stringResource(Res.string.Button_Done), onClose) },
    ) {
        SheetSectionTitle(stringResource(Res.string.market_settings_list_section))
        SheetOption(
            stringResource(Res.string.market_settings_collections), settings.collectionsEnabled,
            { onCollectionsChange(!settings.collectionsEnabled) },
        )
        SheetOption(
            stringResource(Res.string.market_settings_sparklines), settings.sparklinesEnabled,
            { onSparklinesChange(!settings.sparklinesEnabled) },
        )
        ConfigureOption(onConfigure)
    }
}

class MetricsDraftActions(
    val onPageSize: (Int) -> Unit = {},
    val onPreset: (MetricsPreset) -> Unit = {},
    val onReset: () -> Unit = {},
    val onMoveUp: (MarketMetric) -> Unit = {},
    val onMoveDown: (MarketMetric) -> Unit = {},
    val onRemove: (MarketMetric) -> Unit = {},
    val onAdd: (MarketMetric) -> Unit = {},
    val onApply: () -> Unit = {},
    val onClose: () -> Unit = {},
)

@Composable
fun MetricsSheetContent(draft: MetricsDraft, actions: MetricsDraftActions, modifier: Modifier = Modifier) {
    MarketSheetFrame(
        title = stringResource(Res.string.market_metrics_title),
        onClose = actions.onClose,
        modifier = modifier,
        isFull = true,
        footer = { MarketSheetButton(stringResource(Res.string.Button_Apply), actions.onApply) },
    ) {
        SheetSectionTitle(stringResource(Res.string.market_metrics_page_size))
        SegmentedControl(
            options = PAGE_SIZES, selected = draft.pageSize, label = { it.toString() }, onSelect = actions.onPageSize,
        )
        SheetSectionTitle(stringResource(Res.string.market_metrics_preset))
        PresetSelect(draft.preset, actions.onPreset)
        OrderHeader(actions.onReset)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            draft.metrics.forEach { metric -> MetricEntry(metric, draft, actions) }
        }
        SheetSectionTitle(stringResource(Res.string.market_metrics_add))
        draft.available.forEach { metric -> AddRow(metric) { actions.onAdd(metric) } }
    }
}

@Composable
private fun PresetSelect(selected: MetricsPreset, onSelect: (MetricsPreset) -> Unit) {
    var isOpen by remember { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .testTag("select")
                .fillMaxWidth()
                .height(42.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(ComposeAppTheme.colors.backgroundBase)
                .clickable { isOpen = true }
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MarketText(
                stringResource(selected.titleRes()), ComposeAppTheme.typography.body,
                ComposeAppTheme.colors.textPrimary, lineHeight = 22, modifier = Modifier.weight(1f),
            )
            MarketIcon(Res.drawable.ic_market_chevron_down, ComposeAppTheme.colors.textPrimary, 16.dp)
        }
        // As wide as the field, like a platform select.
        DropdownMenu(expanded = isOpen, onDismissRequest = { isOpen = false }, modifier = Modifier.width(maxWidth)) {
            MetricsPreset.entries.forEach { preset ->
                DropdownMenuItem(
                    text = { Text(stringResource(preset.titleRes())) },
                    onClick = {
                        isOpen = false
                        onSelect(preset)
                    },
                )
            }
        }
    }
}

@Composable
private fun OrderHeader(onReset: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
        MarketText(
            stringResource(Res.string.market_metrics_order), ComposeAppTheme.typography.subhead1,
            ComposeAppTheme.colors.textSecondary, lineHeight = 18, modifier = Modifier.weight(1f),
        )
        Box(Modifier.testTag("clear").height(40.dp).clickable(onClick = onReset), contentAlignment = Alignment.Center) {
            MarketText(
                stringResource(Res.string.market_metrics_reset),
                ComposeAppTheme.typography.subhead2.copy(textDecoration = TextDecoration.Underline),
                ComposeAppTheme.colors.brandDefault, lineHeight = 18,
            )
        }
    }
}

@Composable
private fun MetricEntry(metric: MarketMetric, draft: MetricsDraft, actions: MetricsDraftActions) {
    Row(
        modifier = Modifier
            .testTag("entry")
            .fillMaxWidth()
            .height(48.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(ComposeAppTheme.colors.backgroundBase)
            .padding(start = 12.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MarketText(
            stringResource(metric.titleRes()), ComposeAppTheme.typography.subhead2,
            ComposeAppTheme.colors.textPrimary, lineHeight = 18, modifier = Modifier.weight(1f),
        )
        EntryButton(
            Res.drawable.ic_market_chevron_up, Res.string.market_move_up, draft.canMoveUp(metric), "up",
        ) { actions.onMoveUp(metric) }
        EntryButton(
            Res.drawable.ic_market_chevron_down, Res.string.market_move_down, draft.canMoveDown(metric), "down",
        ) { actions.onMoveDown(metric) }
        EntryButton(Res.drawable.ic_market_circle_x, Res.string.Button_Remove, draft.canRemove, "del") {
            actions.onRemove(metric)
        }
    }
}

@Composable
private fun EntryButton(
    icon: DrawableResource,
    label: StringResource,
    isEnabled: Boolean,
    tag: String,
    onClick: () -> Unit,
) {
    MarketIconButton(
        icon = icon,
        label = stringResource(label),
        tint = ComposeAppTheme.colors.iconSecondary,
        size = 36.dp, iconSize = 17.dp, height = 44.dp,
        onClick = onClick,
        modifier = Modifier.testTag(tag),
        enabled = isEnabled,
    )
}

@Composable
private fun AddRow(metric: MarketMetric, onClick: () -> Unit) {
    Box(Modifier.testTag("add").fillMaxWidth().height(62.dp).clickable(onClick = onClick)) {
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            MarketIcon(Res.drawable.ic_market_circle_plus, ComposeAppTheme.colors.textPrimary, 19.dp)
            Spacer(Modifier.width(10.dp))
            MarketText(
                stringResource(metric.titleRes()), ComposeAppTheme.typography.body,
                ComposeAppTheme.colors.textPrimary, lineHeight = 22,
            )
        }
        HorizontalDivider(Modifier.align(Alignment.BottomStart), color = ComposeAppTheme.colors.borderDivider)
    }
}
