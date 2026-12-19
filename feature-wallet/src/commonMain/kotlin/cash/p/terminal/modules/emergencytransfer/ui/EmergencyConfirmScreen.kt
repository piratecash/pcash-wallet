package cash.p.terminal.modules.emergencytransfer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.modules.emergencytransfer.SkipReason
import cash.p.terminal.modules.transactions.ToggleInfoRow
import cash.p.terminal.resources.Button_Cancel
import cash.p.terminal.resources.Button_Done
import cash.p.terminal.resources.FeeSettings_NetworkFee
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Send_Confirmation_Title
import cash.p.terminal.resources.emergency_transfer_high_fee
import cash.p.terminal.resources.emergency_transfer_premium_note
import cash.p.terminal.resources.emergency_transfer_prepare_failed
import cash.p.terminal.resources.emergency_transfer_quoting_warning
import cash.p.terminal.resources.emergency_transfer_reason_address_unavailable
import cash.p.terminal.resources.emergency_transfer_scope_note
import cash.p.terminal.resources.emergency_transfer_section_planned
import cash.p.terminal.resources.emergency_transfer_section_quoting
import cash.p.terminal.resources.emergency_transfer_section_skipped
import cash.p.terminal.resources.emergency_transfer_skipped_warning
import cash.p.terminal.resources.emergency_transfer_start
import cash.p.terminal.ui_compose.components.ButtonPrimaryTransparent
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.HeaderText
import cash.p.terminal.ui_compose.components.InfoText
import cash.p.terminal.ui_compose.components.TextImportantWarning
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun EmergencyConfirmScreen(
    uiState: EmergencyTransferUiState,
    onHighFeeChange: (Boolean) -> Unit,
    onHighFeeInfo: () -> Unit,
    onFeeInfo: () -> Unit,
    onStart: () -> Unit,
    onBack: () -> Unit,
    onClose: () -> Unit,
) {
    EmergencyStepScaffold(
        title = stringResource(Res.string.Send_Confirmation_Title),
        step = EmergencyTransferStep.Confirm,
        stepsTotal = uiState.stepsTotal,
        onBack = onBack,
        buttons = { ConfirmButtons(uiState, onStart, onClose) },
    ) {
        if (uiState.preparationFailed) {
            TextImportantWarning(
                modifier = Modifier.padding(horizontal = 16.dp),
                text = stringResource(Res.string.emergency_transfer_prepare_failed),
            )
        }
        if (uiState.destinationUnavailable) {
            TextImportantWarning(
                modifier = Modifier.padding(horizontal = 16.dp),
                text = stringResource(Res.string.emergency_transfer_reason_address_unavailable),
            )
        }
        AssetSection(
            header = stringResource(Res.string.emergency_transfer_section_quoting, uiState.quoting.size),
            items = uiState.quoting,
            currency = uiState.currency,
        )
        AssetSection(
            header = stringResource(Res.string.emergency_transfer_section_planned, uiState.planned.size),
            items = uiState.planned,
            currency = uiState.currency,
            recipient = uiState.destinationName,
        )
        AssetSection(
            header = stringResource(Res.string.emergency_transfer_section_skipped, uiState.skipped.size),
            items = uiState.skipped,
            currency = uiState.currency,
        )
        HeaderText(stringResource(Res.string.FeeSettings_NetworkFee))
        FeeCard(
            fee = uiState.fee,
            currency = uiState.currency,
            loading = uiState.waitingForQuotes,
            onInfoClick = onFeeInfo,
        )
        VSpacer(12.dp)
        ToggleInfoRow(
            title = stringResource(Res.string.emergency_transfer_high_fee),
            checked = uiState.highFee,
            onCheckedChange = onHighFeeChange,
            onInfoClick = onHighFeeInfo,
        )
        InfoText(text = notes(uiState))
        LeftOnSourceWarnings(uiState)
    }
}

@Composable
private fun LeftOnSourceWarnings(uiState: EmergencyTransferUiState) {
    Column(
        modifier = Modifier.padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (uiState.quoting.isNotEmpty() && uiState.planned.isNotEmpty()) {
            TextImportantWarning(text = stringResource(Res.string.emergency_transfer_quoting_warning))
        }
        if (uiState.skipped.isNotEmpty()) {
            TextImportantWarning(
                text = stringResource(Res.string.emergency_transfer_skipped_warning, uiState.sourceName),
            )
        }
    }
}

@Composable
private fun ColumnScope.ConfirmButtons(uiState: EmergencyTransferUiState, onStart: () -> Unit, onClose: () -> Unit) {
    if (!uiState.planning && uiState.planned.isEmpty()) {
        ButtonPrimaryYellow(
            modifier = Modifier.fillMaxWidth(),
            title = stringResource(Res.string.Button_Done),
            onClick = onClose,
        )
    } else {
        ButtonPrimaryYellow(
            modifier = Modifier.fillMaxWidth(),
            title = stringResource(Res.string.emergency_transfer_start),
            onClick = onStart,
            enabled = uiState.canStart,
            loadingIndicator = uiState.waitingForQuotes,
        )
        ButtonPrimaryTransparent(
            modifier = Modifier.fillMaxWidth(),
            title = stringResource(Res.string.Button_Cancel),
            onClick = onClose,
        )
    }
}

@Composable
private fun notes(uiState: EmergencyTransferUiState): String {
    val scope = stringResource(Res.string.emergency_transfer_scope_note)
    if (uiState.premiumCoins.isEmpty()) return scope
    val premium = stringResource(
        Res.string.emergency_transfer_premium_note,
        uiState.destinationName,
        uiState.premiumCoins.joinToString(),
    )
    return "$scope $premium"
}

@Preview
@Composable
private fun EmergencyConfirmScreenPreview() {
    val data = EmergencyPreviewData
    ComposeAppTheme {
        EmergencyConfirmScreen(
            uiState = EmergencyTransferUiState(
                sourceName = "Wallet 1",
                destinations = emptyList(),
                selectedDestinationId = null,
                termsRequired = true,
                currency = data.currency,
                destinationName = "Wallet 5",
                planned = listOf(
                    data.item(data.usdt, "1250", "1250", AssetStatus.Network),
                    data.item(data.bnb, "0.412", "248", AssetStatus.Network),
                    data.item(data.btc, "0.0381", "2480", AssetStatus.Network),
                ),
                skipped = listOf(
                    data.item(data.usdtTron, "320", "320", AssetStatus.Skipped(SkipReason.NotEnoughForFee, "TRX")),
                    data.item(data.btc, "0", "0", AssetStatus.Skipped(SkipReason.Syncing, "88.5K blocks left")),
                ),
                fee = data.fee,
                premiumCoins = listOf("PIRATE"),
            ),
            onHighFeeChange = {},
            onHighFeeInfo = {},
            onFeeInfo = {},
            onStart = {},
            onBack = {},
            onClose = {},
        )
    }
}

@Preview
@Composable
private fun EmergencyConfirmScreenPlanningPreview() {
    ComposeAppTheme {
        EmergencyConfirmScreen(
            uiState = EmergencyTransferUiState(
                sourceName = "Wallet 1",
                destinations = emptyList(),
                selectedDestinationId = "2",
                termsRequired = false,
                currency = EmergencyPreviewData.currency,
                planning = true,
                highFee = true,
                destinationName = "Wallet 5",
                quoting = listOf(
                    EmergencyPreviewData.item(EmergencyPreviewData.usdtTron, "320", "320", AssetStatus.Quoting(false)),
                    EmergencyPreviewData.item(EmergencyPreviewData.usdt, "1250", "1250", AssetStatus.Quoting(true)),
                ),
                planned = listOf(
                    EmergencyPreviewData.item(EmergencyPreviewData.btc, "0.0381", "2480", AssetStatus.Network),
                ),
                fee = EmergencyPreviewData.fee,
            ),
            onHighFeeChange = {},
            onHighFeeInfo = {},
            onFeeInfo = {},
            onStart = {},
            onBack = {},
            onClose = {},
        )
    }
}

@Preview
@Composable
private fun EmergencyConfirmScreenDestinationUnavailablePreview() {
    ComposeAppTheme {
        EmergencyConfirmScreen(
            uiState = EmergencyTransferUiState(
                sourceName = "Wallet 1",
                destinations = emptyList(),
                selectedDestinationId = "2",
                termsRequired = false,
                currency = EmergencyPreviewData.currency,
                destinationUnavailable = true,
            ),
            onHighFeeChange = {},
            onHighFeeInfo = {},
            onFeeInfo = {},
            onStart = {},
            onBack = {},
            onClose = {},
        )
    }
}
