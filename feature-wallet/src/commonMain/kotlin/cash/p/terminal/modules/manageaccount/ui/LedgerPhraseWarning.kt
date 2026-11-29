package cash.p.terminal.modules.manageaccount.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ic_attention_20
import cash.p.terminal.resources.recovery_phrase_ledger_warning
import cash.p.terminal.resources.restore_ledger_recovery_phrase
import cash.p.terminal.ui_compose.components.TextImportantWarning
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.stringResource

@Composable
fun LedgerPhraseWarning(modifier: Modifier = Modifier) {
    TextImportantWarning(
        modifier = modifier,
        title = stringResource(Res.string.restore_ledger_recovery_phrase),
        text = stringResource(Res.string.recovery_phrase_ledger_warning),
        icon = Res.drawable.ic_attention_20,
    )
}

@Preview
@Composable
private fun LedgerPhraseWarningPreview() {
    ComposeAppTheme {
        LedgerPhraseWarning()
    }
}
