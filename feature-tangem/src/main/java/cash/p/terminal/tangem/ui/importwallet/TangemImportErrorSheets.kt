package cash.p.terminal.tangem.ui.importwallet

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.resources.Button_Cancel
import cash.p.terminal.resources.Button_Ok
import cash.p.terminal.resources.Button_Retry
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ic_close_24
import cash.p.terminal.resources.ic_warning_24
import cash.p.terminal.resources.tangem_import_error_address_mismatch_body
import cash.p.terminal.resources.tangem_import_error_address_mismatch_title
import cash.p.terminal.resources.tangem_import_error_backup_already_has_backup_body
import cash.p.terminal.resources.tangem_import_error_backup_already_has_backup_title
import cash.p.terminal.resources.tangem_import_error_backup_key_mismatch_body
import cash.p.terminal.resources.tangem_import_error_backup_key_mismatch_title
import cash.p.terminal.resources.tangem_import_error_backup_not_empty_body
import cash.p.terminal.resources.tangem_import_error_backup_not_empty_title
import cash.p.terminal.resources.tangem_import_error_card_not_empty_body
import cash.p.terminal.resources.tangem_import_error_card_not_empty_title
import cash.p.terminal.resources.tangem_import_error_external_backup_changed_body
import cash.p.terminal.resources.tangem_import_error_external_backup_changed_title
import cash.p.terminal.resources.tangem_import_error_incompatible_card_title
import cash.p.terminal.resources.tangem_import_error_nfc_body
import cash.p.terminal.resources.tangem_import_error_nfc_cta
import cash.p.terminal.resources.tangem_import_error_nfc_title
import cash.p.terminal.resources.tangem_import_error_no_internet_body
import cash.p.terminal.resources.tangem_import_error_no_internet_step1_body
import cash.p.terminal.resources.tangem_import_error_no_internet_title
import cash.p.terminal.resources.tangem_import_error_reset_card
import cash.p.terminal.resources.tangem_import_error_scan_another_card
import cash.p.terminal.resources.tangem_import_error_twins_body
import cash.p.terminal.resources.tangem_import_error_wallet1_body
import cash.p.terminal.resources.tangem_import_error_wallet1_create_new
import cash.p.terminal.resources.tangem_import_pending_backup_completed_body
import cash.p.terminal.resources.tangem_import_pending_body
import cash.p.terminal.resources.tangem_import_pending_cancel
import cash.p.terminal.resources.tangem_import_pending_continue
import cash.p.terminal.resources.tangem_import_pending_title
import cash.p.terminal.tangem.domain.usecase.TangemImportStage
import cash.p.terminal.ui_compose.TransparentModalBottomSheet
import cash.p.terminal.ui_compose.components.BottomSheetSurface
import cash.p.terminal.ui_compose.components.ButtonPrimaryDefaults
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.HSpacer
import cash.p.terminal.ui_compose.components.HsIconButton
import cash.p.terminal.ui_compose.components.SheetButtons
import cash.p.terminal.ui_compose.components.TextImportantWarning
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

internal data class TangemImportSheetCallbacks(
    val onDismiss: () -> Unit,
    val onOpenNfcSettings: () -> Unit,
    val onCreateNewWallet: () -> Unit,
    val onResetPrimaryCard: (String) -> Unit,
    val onResetBackupCard: (String) -> Unit,
    val onRetryNoInternet: (PendingRetryAction) -> Unit,
    val onContinueIncompleteTransfer: () -> Unit,
    val onCancelIncompleteTransfer: () -> Unit,
)

private data class TangemSheetSpec(
    val title: String,
    val body: String,
    val primaryTitle: String,
    val onPrimary: () -> Unit,
    val secondaryTitle: String? = null,
    val onSecondary: () -> Unit = {},
)

@Composable
fun TangemImportPendingTransferSheet(
    accountName: String,
    stage: TangemImportStage,
    onContinue: () -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
) {
    TangemImportModalDialogSheet(
        spec = pendingTransferSpec(
            accountName = accountName,
            stage = stage,
            onContinue = onContinue,
            onCancel = onCancel,
        ),
        onDismiss = onDismiss,
    )
}

@Composable
private fun pendingTransferSpec(
    accountName: String,
    stage: TangemImportStage,
    onContinue: () -> Unit,
    onCancel: () -> Unit,
): TangemSheetSpec {
    val bodyRes = if (stage == TangemImportStage.BACKUP_COMPLETED) {
        Res.string.tangem_import_pending_backup_completed_body
    } else {
        Res.string.tangem_import_pending_body
    }
    return TangemSheetSpec(
        title = stringResource(Res.string.tangem_import_pending_title),
        body = stringResource(bodyRes, accountName),
        primaryTitle = stringResource(Res.string.tangem_import_pending_continue),
        onPrimary = onContinue,
        secondaryTitle = stringResource(Res.string.tangem_import_pending_cancel),
        onSecondary = onCancel,
    )
}

@Composable
internal fun TangemImportErrorSheet(
    sheet: TangemImportSheet,
    callbacks: TangemImportSheetCallbacks,
) {
    TangemImportModalDialogSheet(
        spec = sheet.toSpec(callbacks),
        onDismiss = callbacks.onDismiss,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TangemImportModalDialogSheet(
    spec: TangemSheetSpec,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val hideAndRun: (() -> Unit) -> Unit = { action ->
        scope.launch { sheetState.hide() }.invokeOnCompletion { cause ->
            if (cause == null) action()
        }
    }

    TransparentModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        TangemImportDialogSheetContent(
            spec = spec.copy(
                onPrimary = { hideAndRun(spec.onPrimary) },
                onSecondary = { hideAndRun(spec.onSecondary) },
            ),
            onCloseClick = { hideAndRun(onDismiss) },
        )
    }
}

@Composable
private fun TangemImportDialogSheetContent(
    spec: TangemSheetSpec,
    onCloseClick: () -> Unit,
) {
    BottomSheetSurface {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
        ) {
            TangemImportSheetHeader(title = spec.title, onCloseClick = onCloseClick)
            TextImportantWarning(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                text = spec.body,
            )
            VSpacer(8.dp)
            val buttonModifier = Modifier
                .fillMaxWidth()
                .padding(start = 24.dp, top = 12.dp, end = 24.dp)
            if (spec.secondaryTitle != null) {
                SheetButtons(
                    primaryModifier = buttonModifier,
                    secondaryModifier = buttonModifier,
                    primary = {
                        ButtonPrimaryYellow(modifier = it, title = spec.primaryTitle, onClick = spec.onPrimary)
                    },
                    secondary = {
                        TangemImportOutlineButton(
                            modifier = it,
                            title = spec.secondaryTitle,
                            onClick = spec.onSecondary,
                        )
                    },
                )
            } else {
                ButtonPrimaryYellow(modifier = buttonModifier, title = spec.primaryTitle, onClick = spec.onPrimary)
            }
            VSpacer(32.dp)
        }
    }
}

@Composable
private fun TangemImportSheetHeader(
    title: String,
    onCloseClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 32.dp, top = 24.dp, end = 32.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(Res.drawable.ic_warning_24),
            contentDescription = null,
            tint = ComposeAppTheme.colors.iconSecondary,
            modifier = Modifier.size(24.dp),
        )
        HSpacer(16.dp)
        Text(
            text = title,
            style = ComposeAppTheme.typography.headline2,
            color = ComposeAppTheme.colors.textPrimary,
            modifier = Modifier.weight(1f),
        )
        HSpacer(8.dp)
        HsIconButton(
            modifier = Modifier.size(24.dp),
            onClick = onCloseClick,
        ) {
            Icon(
                painter = painterResource(Res.drawable.ic_close_24),
                contentDescription = null,
                tint = ComposeAppTheme.colors.iconSecondary,
            )
        }
    }
}

@Composable
internal fun TangemImportOutlineButton(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = ButtonPrimaryDefaults.Shape,
        color = ComposeAppTheme.colors.transparent,
        contentColor = ComposeAppTheme.colors.buttonPrimaryOutlineContent,
        border = BorderStroke(1.dp, ComposeAppTheme.colors.buttonPrimaryOutlineBorder),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = ButtonPrimaryDefaults.MinHeight)
                .clickable(onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = ComposeAppTheme.typography.headline2,
                color = ComposeAppTheme.colors.buttonPrimaryOutlineContent,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun TangemImportSheet.toSpec(callbacks: TangemImportSheetCallbacks): TangemSheetSpec = when (this) {
    TangemImportSheet.NfcOff,
    is TangemImportSheet.NoInternet,
    is TangemImportSheet.IncompleteTransfer,
    -> toConnectivityOrResumeSpec(callbacks)

    is TangemImportSheet.IncompatibleCard,
    is TangemImportSheet.CardNotEmpty,
    is TangemImportSheet.BackupCardNotEmpty,
    TangemImportSheet.BackupCardAlreadyHasBackup,
    -> toCardValidationSpec(callbacks)

    TangemImportSheet.AddressMismatch,
    is TangemImportSheet.ExternalBackupChanged,
    TangemImportSheet.BackupCardPublicKeyMismatch,
    -> toParityMismatchSpec(callbacks.onDismiss)
}

@Composable
private fun TangemImportSheet.toConnectivityOrResumeSpec(
    callbacks: TangemImportSheetCallbacks,
): TangemSheetSpec = when (this) {
    TangemImportSheet.NfcOff -> TangemSheetSpec(
        title = stringResource(Res.string.tangem_import_error_nfc_title),
        body = stringResource(Res.string.tangem_import_error_nfc_body),
        primaryTitle = stringResource(Res.string.tangem_import_error_nfc_cta),
        onPrimary = callbacks.onOpenNfcSettings,
        secondaryTitle = stringResource(Res.string.Button_Cancel),
        onSecondary = callbacks.onDismiss,
    )

    is TangemImportSheet.NoInternet -> TangemSheetSpec(
        title = stringResource(Res.string.tangem_import_error_no_internet_title),
        body = if (isStep1) {
            stringResource(Res.string.tangem_import_error_no_internet_step1_body)
        } else {
            stringResource(Res.string.tangem_import_error_no_internet_body)
        },
        primaryTitle = stringResource(Res.string.Button_Retry),
        onPrimary = { callbacks.onRetryNoInternet(retryAction) },
        secondaryTitle = stringResource(Res.string.Button_Cancel),
        onSecondary = callbacks.onDismiss,
    )

    is TangemImportSheet.IncompleteTransfer -> pendingTransferSpec(
        accountName = accountName,
        stage = stage,
        onContinue = callbacks.onContinueIncompleteTransfer,
        onCancel = callbacks.onCancelIncompleteTransfer,
    )

    else -> error("Unexpected sheet $this")
}

@Composable
private fun TangemImportSheet.toCardValidationSpec(
    callbacks: TangemImportSheetCallbacks,
): TangemSheetSpec = when (this) {
    is TangemImportSheet.IncompatibleCard -> TangemSheetSpec(
        title = stringResource(Res.string.tangem_import_error_incompatible_card_title),
        body = if (isWallet1) {
            stringResource(Res.string.tangem_import_error_wallet1_body)
        } else {
            stringResource(Res.string.tangem_import_error_twins_body)
        },
        primaryTitle = stringResource(Res.string.tangem_import_error_scan_another_card),
        onPrimary = callbacks.onDismiss,
        secondaryTitle = if (isWallet1) {
            stringResource(Res.string.tangem_import_error_wallet1_create_new)
        } else {
            null
        },
        onSecondary = callbacks.onCreateNewWallet,
    )

    is TangemImportSheet.CardNotEmpty -> TangemSheetSpec(
        title = stringResource(Res.string.tangem_import_error_card_not_empty_title),
        body = stringResource(Res.string.tangem_import_error_card_not_empty_body),
        primaryTitle = stringResource(Res.string.tangem_import_error_scan_another_card),
        onPrimary = callbacks.onDismiss,
        secondaryTitle = stringResource(Res.string.tangem_import_error_reset_card),
        onSecondary = { callbacks.onResetPrimaryCard(cardId) },
    )

    is TangemImportSheet.BackupCardNotEmpty -> TangemSheetSpec(
        title = stringResource(Res.string.tangem_import_error_backup_not_empty_title),
        body = stringResource(Res.string.tangem_import_error_backup_not_empty_body),
        primaryTitle = stringResource(Res.string.tangem_import_error_scan_another_card),
        onPrimary = callbacks.onDismiss,
        secondaryTitle = stringResource(Res.string.tangem_import_error_reset_card),
        onSecondary = { callbacks.onResetBackupCard(cardId) },
    )

    TangemImportSheet.BackupCardAlreadyHasBackup -> TangemSheetSpec(
        title = stringResource(Res.string.tangem_import_error_backup_already_has_backup_title),
        body = stringResource(Res.string.tangem_import_error_backup_already_has_backup_body),
        primaryTitle = stringResource(Res.string.tangem_import_error_scan_another_card),
        onPrimary = callbacks.onDismiss,
    )

    else -> error("Unexpected sheet $this")
}

@Composable
private fun TangemImportSheet.toParityMismatchSpec(
    onDismiss: () -> Unit,
): TangemSheetSpec = when (this) {
    TangemImportSheet.AddressMismatch -> TangemSheetSpec(
        title = stringResource(Res.string.tangem_import_error_address_mismatch_title),
        body = stringResource(Res.string.tangem_import_error_address_mismatch_body),
        primaryTitle = stringResource(Res.string.Button_Ok),
        onPrimary = onDismiss,
    )

    is TangemImportSheet.ExternalBackupChanged -> TangemSheetSpec(
        title = stringResource(Res.string.tangem_import_error_external_backup_changed_title),
        body = stringResource(Res.string.tangem_import_error_external_backup_changed_body, cardId.takeLast(4)),
        primaryTitle = stringResource(Res.string.Button_Ok),
        onPrimary = onDismiss,
    )

    TangemImportSheet.BackupCardPublicKeyMismatch -> TangemSheetSpec(
        title = stringResource(Res.string.tangem_import_error_backup_key_mismatch_title),
        body = stringResource(Res.string.tangem_import_error_backup_key_mismatch_body),
        primaryTitle = stringResource(Res.string.Button_Ok),
        onPrimary = onDismiss,
    )

    else -> error("Unexpected sheet $this")
}

@Preview(showBackground = true)
@Composable
private fun TangemImportErrorSheetPreview() {
    ComposeAppTheme(darkTheme = true) {
        TangemImportDialogSheetContent(
            spec = TangemImportSheet.NfcOff.toSpec(
                TangemImportSheetCallbacks(
                    onDismiss = {},
                    onOpenNfcSettings = {},
                    onCreateNewWallet = {},
                    onResetPrimaryCard = {},
                    onResetBackupCard = {},
                    onRetryNoInternet = {},
                    onContinueIncompleteTransfer = {},
                    onCancelIncompleteTransfer = {},
                ),
            ),
            onCloseClick = {},
        )
    }
}
