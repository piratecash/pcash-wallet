package cash.p.terminal.modules.emergencytransfer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.modules.emergencytransfer.ManualAction
import cash.p.terminal.modules.emergencytransfer.SkipReason
import cash.p.terminal.resources.BackupRecoveryPhrase_ManualBackup
import cash.p.terminal.resources.Button_Done
import cash.p.terminal.resources.Button_Later
import cash.p.terminal.resources.FeeSettings_NetworkFee
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.emergency_transfer_backup_text
import cash.p.terminal.resources.emergency_transfer_backup_title
import cash.p.terminal.resources.emergency_transfer_dont_remind
import cash.p.terminal.resources.emergency_transfer_hint_avoid
import cash.p.terminal.resources.emergency_transfer_hint_manual
import cash.p.terminal.resources.emergency_transfer_hint_retry
import cash.p.terminal.resources.emergency_transfer_hint_transfer_rest
import cash.p.terminal.resources.emergency_transfer_keep_source_text
import cash.p.terminal.resources.emergency_transfer_keep_source_title
import cash.p.terminal.resources.emergency_transfer_manual_title
import cash.p.terminal.resources.emergency_transfer_report_title
import cash.p.terminal.resources.emergency_transfer_retry
import cash.p.terminal.resources.emergency_transfer_section_not_sent
import cash.p.terminal.resources.emergency_transfer_section_sent
import cash.p.terminal.resources.ic_attention_20
import cash.p.terminal.ui_compose.components.ButtonPrimaryTransparent
import cash.p.terminal.ui_compose.components.ButtonPrimaryWrapper
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.HeaderText
import cash.p.terminal.ui_compose.components.TextImportantWarning
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun EmergencyReportScreen(
    uiState: EmergencyReportUiState,
    onFeeInfo: () -> Unit,
    onBackup: () -> Unit,
    onRetry: () -> Unit,
    onLeave: () -> Unit,
    onHide: () -> Unit,
    onTransaction: (TransferAssetItem) -> Unit,
) {
    EmergencyStepScaffold(
        title = stringResource(Res.string.emergency_transfer_report_title),
        step = EmergencyTransferStep.Report,
        stepsTotal = uiState.stepsTotal,
        onBack = onLeave,
        buttons = { ReportButtons(uiState, onBackup, onRetry, onLeave, onHide) },
    ) {
        AssetSection(
            header = stringResource(Res.string.emergency_transfer_section_sent, uiState.sent.size),
            items = uiState.sent,
            currency = uiState.currency,
            recipient = uiState.destinationName,
            onTransaction = onTransaction,
        )
        AssetSection(
            header = stringResource(Res.string.emergency_transfer_section_not_sent, uiState.notSent.size),
            items = uiState.notSent,
            currency = uiState.currency,
        )
        if (uiState.fee.networks > 0) {
            HeaderText(stringResource(Res.string.FeeSettings_NetworkFee))
            FeeCard(fee = uiState.fee, currency = uiState.currency, loading = false, onInfoClick = onFeeInfo)
        }
        ReportCards(uiState)
    }
}

@Composable
private fun ReportCards(uiState: EmergencyReportUiState) {
    if (uiState.manualHints.isNotEmpty()) {
        ReportCard(
            title = stringResource(Res.string.emergency_transfer_manual_title),
            text = uiState.manualHints.map { hintText(it, uiState.destinationName) }.joinToString(" "),
        )
    }
    if (uiState.waiting) {
        ReportCard(
            title = stringResource(Res.string.emergency_transfer_keep_source_title, uiState.sourceName),
            text = stringResource(Res.string.emergency_transfer_keep_source_text, uiState.sourceName),
        )
    }
    if (uiState.backupRequired) {
        ReportCard(
            title = stringResource(Res.string.emergency_transfer_backup_title),
            text = stringResource(Res.string.emergency_transfer_backup_text, uiState.destinationName),
        )
    }
}

@Composable
private fun ReportCard(title: String, text: String) {
    VSpacer(12.dp)
    TextImportantWarning(
        modifier = Modifier.padding(horizontal = 16.dp),
        text = text,
        title = title,
        icon = Res.drawable.ic_attention_20,
    )
}

@Composable
private fun hintText(hint: ManualTransferHint, destinationName: String): String {
    val reason = reasonText(hint.reason, hint.detail)
    return when (hint.action) {
        ManualAction.RetryLater -> stringResource(Res.string.emergency_transfer_hint_retry, hint.token.label(), reason)
        ManualAction.TransferRest ->
            stringResource(Res.string.emergency_transfer_hint_transfer_rest, hint.token.label(), reason)

        ManualAction.SendManually ->
            stringResource(Res.string.emergency_transfer_hint_manual, hint.token.label(), reason, destinationName)

        ManualAction.AvoidDestination ->
            stringResource(Res.string.emergency_transfer_hint_avoid, hint.token.label(), reason, destinationName)
    }
}

@Composable
private fun ReportButtons(
    uiState: EmergencyReportUiState,
    onBackup: () -> Unit,
    onRetry: () -> Unit,
    onLeave: () -> Unit,
    onHide: () -> Unit,
) = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    if (uiState.backupRequired) {
        ButtonPrimaryYellow(
            modifier = Modifier.fillMaxWidth(),
            title = stringResource(Res.string.BackupRecoveryPhrase_ManualBackup),
            onClick = onBackup,
        )
    } else {
        ButtonPrimaryYellow(
            modifier = Modifier.fillMaxWidth(),
            title = stringResource(Res.string.Button_Done),
            onClick = onLeave,
        )
    }
    if (uiState.retry != null) {
        ButtonPrimaryTransparent(
            modifier = Modifier.fillMaxWidth(),
            title = stringResource(Res.string.emergency_transfer_retry),
            onClick = onRetry,
        )
    }
    if (uiState.backupRequired) {
        ButtonPrimaryTransparent(
            modifier = Modifier.fillMaxWidth(),
            title = stringResource(Res.string.Button_Later),
            onClick = onLeave,
        )
    }
    if (uiState.retry != null) {
        ButtonPrimaryWrapper(modifier = Modifier.fillMaxWidth(), onClick = onHide) {
            Text(
                text = stringResource(Res.string.emergency_transfer_dont_remind),
                color = ComposeAppTheme.colors.textSecondary,
            )
        }
    }
}

@Preview
@Composable
private fun EmergencyReportScreenPartialPreview() {
    val data = EmergencyPreviewData
    ComposeAppTheme {
        EmergencyReportScreen(
            uiState = EmergencyReportUiState(
                currency = data.currency,
                stepsTotal = 5,
                loading = false,
                sourceName = "Wallet 1",
                destinationName = "Wallet 5",
                sent = listOf(
                    data.item(data.usdt, "1250", "1250", AssetStatus.Confirmed),
                    data.item(data.bnb, "0.412", "248", AssetStatus.Waiting),
                    data.item(data.btc, "0.0381", "2480", AssetStatus.NotConfirmed),
                ),
                notSent = listOf(
                    data.item(data.usdtTron, "320", "320", AssetStatus.Skipped(SkipReason.NotEnoughForFee, "TRX")),
                ),
                fee = data.fee,
                manualHints = listOf(
                    ManualTransferHint(data.usdtTron, SkipReason.NotEnoughForFee, "TRX", ManualAction.RetryLater),
                ),
                waiting = true,
                backupRequired = true,
                retry = EmergencyTransferInput("1"),
            ),
            onFeeInfo = {},
            onBackup = {},
            onRetry = {},
            onLeave = {},
            onHide = {},
            onTransaction = {},
        )
    }
}

@Preview
@Composable
private fun EmergencyReportScreenDonePreview() {
    val data = EmergencyPreviewData
    ComposeAppTheme {
        EmergencyReportScreen(
            uiState = EmergencyReportUiState(
                currency = data.currency,
                stepsTotal = 4,
                loading = false,
                sourceName = "Wallet 1",
                destinationName = "Wallet 2",
                sent = listOf(
                    data.item(data.usdt, "1250", "1250", AssetStatus.Confirmed),
                    data.item(data.btc, "0.0381", "2480", AssetStatus.Confirmed),
                ),
                fee = data.fee,
            ),
            onFeeInfo = {},
            onBackup = {},
            onRetry = {},
            onLeave = {},
            onHide = {},
            onTransaction = {},
        )
    }
}
