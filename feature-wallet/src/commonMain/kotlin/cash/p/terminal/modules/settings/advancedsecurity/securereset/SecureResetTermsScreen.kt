package cash.p.terminal.modules.settings.advancedsecurity.securereset

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.modules.settings.advancedsecurity.terms.ChecklistTermsScreen
import cash.p.terminal.resources.Button_IAgree
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.SecureReset_Terms_Checkboxes
import cash.p.terminal.resources.SecureReset_Terms_Title
import cash.p.terminal.resources.SecureReset_Terms_Warning
import cash.p.terminal.resources.SecureReset_Terms_Warning_NoBackup
import cash.p.terminal.ui_compose.components.TextImportantError
import cash.p.terminal.ui_compose.components.TextImportantWarning
import cash.p.terminal.ui_compose.entities.TermItem
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.stringArrayResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun SecureResetTermsScreen(
    uiState: SecureResetTermsUiState,
    onCheckboxToggle: (Int) -> Unit,
    onAgreeClick: () -> Unit,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ChecklistTermsScreen(
        title = stringResource(Res.string.SecureReset_Terms_Title),
        terms = uiState.terms,
        buttonTitle = stringResource(Res.string.Button_IAgree),
        buttonEnabled = uiState.agreeEnabled && uiState.allBackedUp,
        onCheckboxToggle = onCheckboxToggle,
        onAgreeClick = onAgreeClick,
        onNavigateBack = onNavigateBack,
        modifier = modifier,
        checkboxesEnabled = uiState.allBackedUp,
        warningContent = {
            if (uiState.allBackedUp) {
                TextImportantWarning(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    text = stringResource(Res.string.SecureReset_Terms_Warning)
                )
            } else {
                TextImportantError(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    text = stringResource(Res.string.SecureReset_Terms_Warning_NoBackup)
                )
            }
        }
    )
}

@Composable
private fun SecureResetTermsScreenPreview(allBackedUp: Boolean) {
    val terms = stringArrayResource(Res.array.SecureReset_Terms_Checkboxes).mapIndexed { index, title ->
        TermItem(
            id = index,
            title = title,
            checked = allBackedUp
        )
    }
    ComposeAppTheme {
        SecureResetTermsScreen(
            uiState = SecureResetTermsUiState(
                terms = terms,
                agreeEnabled = allBackedUp,
                allBackedUp = allBackedUp
            ),
            onCheckboxToggle = {},
            onAgreeClick = {},
            onNavigateBack = {}
        )
    }
}

@Preview
@Composable
private fun SecureResetTermsScreenBackedUpPreview() = SecureResetTermsScreenPreview(allBackedUp = true)

@Preview
@Composable
private fun SecureResetTermsScreenNotBackedUpPreview() = SecureResetTermsScreenPreview(allBackedUp = false)
