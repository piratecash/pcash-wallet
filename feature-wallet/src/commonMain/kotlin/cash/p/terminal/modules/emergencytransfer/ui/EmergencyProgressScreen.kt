package cash.p.terminal.modules.emergencytransfer.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import cash.p.terminal.resources.FeeSettings_NetworkFee
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Send_Sending
import cash.p.terminal.resources.emergency_transfer_do_not_close
import cash.p.terminal.resources.emergency_transfer_progress_title
import cash.p.terminal.resources.emergency_transfer_section_progress
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.HeaderText
import cash.p.terminal.ui_compose.components.InfoText
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun EmergencyProgressScreen(
    uiState: EmergencyTransferUiState,
    onFeeInfo: () -> Unit,
    onBack: () -> Unit,
) {
    EmergencyStepScaffold(
        title = stringResource(Res.string.emergency_transfer_progress_title),
        step = EmergencyTransferStep.Progress,
        stepsTotal = uiState.stepsTotal,
        onBack = onBack,
        buttons = {
            ButtonPrimaryYellow(
                modifier = Modifier.fillMaxWidth(),
                title = stringResource(Res.string.Send_Sending),
                onClick = {},
                enabled = false,
            )
        },
    ) {
        AssetSection(
            header = stringResource(Res.string.emergency_transfer_section_progress, uiState.progress.size),
            items = uiState.progress,
            currency = uiState.currency,
            recipient = uiState.destinationName,
        )
        HeaderText(stringResource(Res.string.FeeSettings_NetworkFee))
        FeeCard(fee = uiState.fee, currency = uiState.currency, loading = false, onInfoClick = onFeeInfo)
        InfoText(text = stringResource(Res.string.emergency_transfer_do_not_close))
    }
}

@Preview
@Composable
private fun EmergencyProgressScreenPreview() {
    val data = EmergencyPreviewData
    ComposeAppTheme {
        EmergencyProgressScreen(
            uiState = EmergencyTransferUiState(
                sourceName = "Wallet 1",
                destinations = emptyList(),
                selectedDestinationId = null,
                termsRequired = true,
                currency = data.currency,
                destinationName = "Wallet 5",
                started = true,
                sending = true,
                progress = listOf(
                    data.item(data.usdt, "1250", "1250", AssetStatus.Sent),
                    data.item(data.bnb, "0.412", "248", AssetStatus.Unacknowledged),
                    data.item(data.btc, "0.0381", "2480", AssetStatus.Sending),
                    data.item(data.usdtTron, "320", "320", AssetStatus.Pending),
                ),
                fee = data.fee,
            ),
            onFeeInfo = {},
            onBack = {},
        )
    }
}
