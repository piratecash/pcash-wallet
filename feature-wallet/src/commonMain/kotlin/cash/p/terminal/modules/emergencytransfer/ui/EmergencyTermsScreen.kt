package cash.p.terminal.modules.emergencytransfer.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import cash.p.terminal.resources.Button_Cancel
import cash.p.terminal.resources.Button_IAgree
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.emergency_transfer_term_1
import cash.p.terminal.resources.emergency_transfer_term_2
import cash.p.terminal.resources.emergency_transfer_term_3
import cash.p.terminal.resources.emergency_transfer_term_4
import cash.p.terminal.resources.emergency_transfer_term_5
import cash.p.terminal.resources.emergency_transfer_term_6
import cash.p.terminal.resources.emergency_transfer_term_7
import cash.p.terminal.resources.emergency_transfer_terms_title
import cash.p.terminal.ui_compose.components.ButtonPrimaryTransparent
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.TermsList
import cash.p.terminal.ui_compose.entities.TermItem
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.stringResource

private val TERMS = listOf(
    Res.string.emergency_transfer_term_1,
    Res.string.emergency_transfer_term_2,
    Res.string.emergency_transfer_term_3,
    Res.string.emergency_transfer_term_4,
    Res.string.emergency_transfer_term_5,
    Res.string.emergency_transfer_term_6,
    Res.string.emergency_transfer_term_7,
)

@Composable
internal fun EmergencyTermsScreen(
    uiState: EmergencyTransferUiState,
    onToggle: (Int) -> Unit,
    onAgree: () -> Unit,
    onBack: () -> Unit,
    onCancel: () -> Unit,
) {
    EmergencyStepScaffold(
        title = stringResource(Res.string.emergency_transfer_terms_title),
        step = EmergencyTransferStep.Terms,
        stepsTotal = uiState.stepsTotal,
        onBack = onBack,
        buttons = {
            ButtonPrimaryYellow(
                modifier = Modifier.fillMaxWidth(),
                title = stringResource(Res.string.Button_IAgree),
                onClick = onAgree,
                enabled = uiState.termsAccepted,
            )
            ButtonPrimaryTransparent(
                modifier = Modifier.fillMaxWidth(),
                title = stringResource(Res.string.Button_Cancel),
                onClick = onCancel,
            )
        },
    ) {
        TermsList(
            terms = TERMS.mapIndexed { index, term ->
                TermItem(id = index, title = stringResource(term), checked = index in uiState.checkedTerms)
            },
            onItemClicked = onToggle,
        )
    }
}

@Preview
@Composable
private fun EmergencyTermsScreenPreview() {
    ComposeAppTheme {
        EmergencyTermsScreen(
            uiState = EmergencyTransferUiState(
                sourceName = "Wallet 1",
                destinations = emptyList(),
                selectedDestinationId = null,
                termsRequired = true,
                currency = EmergencyPreviewData.currency,
                checkedTerms = setOf(0, 1, 2, 3, 4),
            ),
            onToggle = {},
            onAgree = {},
            onBack = {},
            onCancel = {},
        )
    }
}
