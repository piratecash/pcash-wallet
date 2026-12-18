package cash.p.terminal.modules.balance.token.addresspoisoning

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.modules.transactions.TransactionCell
import cash.p.terminal.modules.transactions.TransactionViewItem
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.address_poisoning_view
import cash.p.terminal.resources.address_poisoning_view_compact
import cash.p.terminal.resources.address_poisoning_view_select_style
import cash.p.terminal.resources.address_poisoning_view_standard
import cash.p.terminal.resources.smart_middle_toggle_description
import cash.p.terminal.resources.smart_middle_toggle_title
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.CellUniversalLawrenceSection
import cash.p.terminal.ui_compose.components.HSpacer
import cash.p.terminal.ui_compose.components.HsBackButton
import cash.p.terminal.ui_compose.components.HsCheckbox
import cash.p.terminal.ui_compose.components.HsSwitch
import cash.p.terminal.ui_compose.components.RowUniversal
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.body_leah
import cash.p.terminal.ui_compose.components.subhead2_grey
import cash.p.terminal.ui_compose.components.subhead2_leah
import cash.p.terminal.ui_compose.entities.SectionItemPosition
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun AddressPoisoningViewScreen(
    uiState: AddressPoisoningViewUiState,
    onSelect: (AddressPoisoningViewMode) -> Unit,
    onToggleSmartMiddle: (Boolean) -> Unit,
    onClose: () -> Unit,
) {
    Scaffold(
        topBar = {
            AppBar(
                title = stringResource(Res.string.address_poisoning_view),
                navigationIcon = { HsBackButton(onClick = onClose) },
            )
        },
        containerColor = ComposeAppTheme.colors.backgroundBase,
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState()),
        ) {
            VSpacer(23.dp)
            subhead2_grey(
                text = stringResource(Res.string.address_poisoning_view_select_style),
                modifier = Modifier.padding(horizontal = 42.dp),
            )
            VSpacer(20.dp)
            ModeOptionPreviewCard(
                label = stringResource(Res.string.address_poisoning_view_standard),
                item = uiState.standardItem,
                selected = uiState.selectedMode == AddressPoisoningViewMode.STANDARD,
                onClick = { onSelect(AddressPoisoningViewMode.STANDARD) },
            )
            VSpacer(12.dp)
            ModeOptionPreviewCard(
                label = stringResource(Res.string.address_poisoning_view_compact),
                item = uiState.compactItem,
                selected = uiState.selectedMode == AddressPoisoningViewMode.COMPACT,
                onClick = { onSelect(AddressPoisoningViewMode.COMPACT) },
            )
            VSpacer(12.dp)
            SmartMiddleToggleSection(
                enabled = uiState.smartMiddleEnabled,
                onToggle = onToggleSmartMiddle,
            )
            VSpacer(32.dp)
        }
    }
}

@Composable
private fun ModeOptionPreviewCard(
    label: String,
    item: TransactionViewItem,
    selected: Boolean,
    onClick: () -> Unit,
) {
    ModeOptionCard(
        label = label,
        selected = selected,
        onClick = onClick,
        modifier = Modifier.padding(horizontal = 16.dp),
    ) {
        TransactionCell(
            item = item,
            position = SectionItemPosition.Single,
            onValueClick = onClick,
            onClick = onClick,
            previewMode = true,
        )
    }
}

@Composable
private fun SmartMiddleToggleSection(
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    CellUniversalLawrenceSection {
        RowUniversal(
            modifier = Modifier.padding(horizontal = 16.dp),
            minHeight = 48.dp,
            onClick = { onToggle(!enabled) },
        ) {
            body_leah(
                text = stringResource(Res.string.smart_middle_toggle_title),
                modifier = Modifier.weight(1f),
            )
            HSpacer(16.dp)
            HsSwitch(
                checked = enabled,
                onCheckedChange = onToggle,
            )
        }
    }
    VSpacer(12.dp)
    subhead2_grey(
        text = stringResource(Res.string.smart_middle_toggle_description),
        modifier = Modifier.padding(horizontal = 32.dp),
    )
}

@Composable
private fun ModeOptionCard(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    preview: @Composable () -> Unit,
) {
    val borderColor = if (selected) {
        ComposeAppTheme.colors.brandDefault
    } else {
        ComposeAppTheme.colors.borderDefault
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, borderColor, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            HsCheckbox(checked = selected, onCheckedChange = { onClick() })
            HSpacer(16.dp)
            subhead2_leah(text = label)
        }
        VSpacer(26.dp)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .border(1.dp, ComposeAppTheme.colors.borderDefault, RoundedCornerShape(12.dp))
        ) {
            preview()
        }
    }
}

@Preview
@Composable
private fun AddressPoisoningViewScreenCommonPreview() {
    ComposeAppTheme {
        AddressPoisoningViewScreen(
            uiState = previewAddressPoisoningUiState(),
            onSelect = {},
            onToggleSmartMiddle = {},
            onClose = {},
        )
    }
}
