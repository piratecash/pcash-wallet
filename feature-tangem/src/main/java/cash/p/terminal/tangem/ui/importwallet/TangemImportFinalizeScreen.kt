package cash.p.terminal.tangem.ui.importwallet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.common_backup_card
import cash.p.terminal.resources.common_origin_card
import cash.p.terminal.resources.scan_tangem_card
import cash.p.terminal.resources.tangem_import_finalize_backup_subtitle
import cash.p.terminal.resources.tangem_import_finalize_primary_subtitle
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.ButtonsGroupWithShade
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.headline1_leah
import cash.p.terminal.ui_compose.components.subhead2_grey
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import com.tangem.operations.backup.BackupService
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun TangemImportFinalizeScreen(
    finalizeState: BackupService.State,
    isBusy: Boolean,
    onScanClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isPrimary = finalizeState is BackupService.State.FinalizingPrimaryCard
    val title = if (isPrimary) {
        stringResource(Res.string.common_origin_card)
    } else {
        stringResource(Res.string.common_backup_card)
    }
    val subtitle = when (finalizeState) {
        is BackupService.State.FinalizingPrimaryCard -> {
            stringResource(Res.string.tangem_import_finalize_primary_subtitle)
        }

        is BackupService.State.FinalizingBackupCard -> {
            stringResource(Res.string.tangem_import_finalize_backup_subtitle, finalizeState.index)
        }

        else -> stringResource(Res.string.tangem_import_finalize_primary_subtitle)
    }

    Column(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            headline1_leah(
                text = title,
                textAlign = TextAlign.Center,
            )
            VSpacer(12.dp)
            subhead2_grey(
                text = subtitle,
                textAlign = TextAlign.Center,
            )
        }

        ButtonsGroupWithShade {
            ButtonPrimaryYellow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                title = stringResource(Res.string.scan_tangem_card),
                enabled = !isBusy,
                loadingIndicator = isBusy,
                onClick = onScanClick,
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun TangemImportFinalizeScreenPreview() {
    ComposeAppTheme(darkTheme = true) {
        Box(modifier = Modifier.background(ComposeAppTheme.colors.backgroundBase)) {
            TangemImportFinalizeScreen(
                finalizeState = BackupService.State.FinalizingBackupCard(1),
                isBusy = false,
                onScanClick = {},
            )
        }
    }
}
