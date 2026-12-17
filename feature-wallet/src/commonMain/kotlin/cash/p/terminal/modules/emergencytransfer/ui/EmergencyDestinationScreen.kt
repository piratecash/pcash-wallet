package cash.p.terminal.modules.emergencytransfer.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.resources.Button_Cancel
import cash.p.terminal.resources.Button_Continue
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.emergency_transfer_destination_title
import cash.p.terminal.resources.emergency_transfer_destination_warning
import cash.p.terminal.resources.emergency_transfer_new_wallet
import cash.p.terminal.resources.emergency_transfer_new_wallet_words
import cash.p.terminal.resources.emergency_transfer_other_wallets
import cash.p.terminal.resources.ic_wallet_20
import cash.p.terminal.ui_compose.components.ButtonPrimaryTransparent
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.CellUniversalLawrenceSection
import cash.p.terminal.ui_compose.components.HSpacer
import cash.p.terminal.ui_compose.components.HsCheckbox
import cash.p.terminal.ui_compose.components.RowUniversal
import cash.p.terminal.ui_compose.components.SectionHeaderWithIcon
import cash.p.terminal.ui_compose.components.TextImportantWarning
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.body_leah
import cash.p.terminal.ui_compose.components.subhead2_grey
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun EmergencyDestinationScreen(
    uiState: EmergencyTransferUiState,
    onSelect: (String?) -> Unit,
    onContinue: () -> Unit,
    onCancel: () -> Unit,
) {
    EmergencyStepScaffold(
        title = stringResource(Res.string.emergency_transfer_destination_title),
        step = EmergencyTransferStep.Destination,
        stepsTotal = uiState.stepsTotal,
        onBack = onCancel,
        buttons = {
            ButtonPrimaryYellow(
                modifier = Modifier.fillMaxWidth(),
                title = stringResource(Res.string.Button_Continue),
                onClick = onContinue,
            )
            ButtonPrimaryTransparent(
                modifier = Modifier.fillMaxWidth(),
                title = stringResource(Res.string.Button_Cancel),
                onClick = onCancel,
            )
        },
    ) {
        VSpacer(4.dp)
        TextImportantWarning(
            modifier = Modifier.padding(horizontal = 16.dp),
            text = stringResource(Res.string.emergency_transfer_destination_warning),
        )
        VSpacer(16.dp)
        CellUniversalLawrenceSection(
            listOf {
                DestinationRow(
                    title = stringResource(Res.string.emergency_transfer_new_wallet),
                    subtitle = stringResource(Res.string.emergency_transfer_new_wallet_words),
                    selected = uiState.selectedDestinationId == null,
                    onClick = { onSelect(null) },
                )
            }
        )
        if (uiState.destinations.isNotEmpty()) {
            VSpacer(12.dp)
            SectionHeaderWithIcon(
                iconRes = Res.drawable.ic_wallet_20,
                text = stringResource(Res.string.emergency_transfer_other_wallets),
            )
            CellUniversalLawrenceSection(
                uiState.destinations.map { destination ->
                    {
                        DestinationRow(
                            title = destination.name,
                            subtitle = destination.description,
                            selected = uiState.selectedDestinationId == destination.id,
                            onClick = { onSelect(destination.id) },
                        )
                    }
                }
            )
        }
    }
}

@Composable
private fun DestinationRow(title: String, subtitle: String, selected: Boolean, onClick: () -> Unit) {
    RowUniversal(modifier = Modifier.padding(horizontal = 16.dp), onClick = onClick) {
        HsCheckbox(checked = selected, onCheckedChange = null)
        HSpacer(16.dp)
        Column {
            body_leah(text = title)
            subhead2_grey(text = subtitle)
        }
    }
}

@Preview
@Composable
private fun EmergencyDestinationScreenPreview() {
    ComposeAppTheme {
        EmergencyDestinationScreen(
            uiState = EmergencyTransferUiState(
                sourceName = "Wallet 1",
                destinations = listOf(
                    DestinationItem("2", "Wallet 2", "24 words"),
                    DestinationItem("3", "Wallet 3", "12 words"),
                ),
                selectedDestinationId = null,
                termsRequired = true,
                currency = EmergencyPreviewData.currency,
            ),
            onSelect = {},
            onContinue = {},
            onCancel = {},
        )
    }
}
