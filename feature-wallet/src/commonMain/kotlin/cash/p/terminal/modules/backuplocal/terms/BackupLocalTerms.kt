package cash.p.terminal.modules.backuplocal.terms

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cash.p.terminal.resources.Button_Continue
import cash.p.terminal.resources.LocalBackup_Term1
import cash.p.terminal.resources.LocalBackup_TermsWarningText
import cash.p.terminal.resources.LocalBackup_Title
import cash.p.terminal.resources.Res
import cash.p.terminal.ui_compose.components.PageFooterButton
import org.jetbrains.compose.resources.stringResource
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.CellUniversalLawrenceSection
import cash.p.terminal.ui_compose.components.HsBackButton
import cash.p.terminal.ui_compose.components.HsCheckbox
import cash.p.terminal.ui_compose.components.LocalInWindow
import cash.p.terminal.ui_compose.components.PageScaffold
import cash.p.terminal.ui_compose.components.RowUniversal
import cash.p.terminal.ui_compose.components.TextImportantWarning
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.subhead2_leah
import cash.p.terminal.ui_compose.theme.ComposeAppTheme

@Composable
fun LocalBackupTermsScreen(
    onTermsAccepted: () -> Unit,
    onBackClick: () -> Unit,
) {
    var termChecked by rememberSaveable { mutableStateOf(false) }

    val inWindow = LocalInWindow.current
    val body: @Composable (Modifier) -> Unit = {
        Column(modifier = it) {
            val bodyScroll = if (inWindow) Modifier.verticalScroll(rememberScrollState()) else Modifier
            Column(modifier = Modifier.weight(1f, fill = !inWindow).then(bodyScroll)) {
                LocalBackupTermsContent(termChecked) { termChecked = it }
            }
            val continueButton = @Composable { buttonModifier: Modifier ->
                ButtonPrimaryYellow(
                    modifier = Modifier.fillMaxWidth().then(buttonModifier),
                    title = stringResource(Res.string.Button_Continue),
                    enabled = termChecked,
                    onClick = onTermsAccepted,
                )
            }
            PageFooterButton(16.dp, continueButton, windowTopPadding = 24.dp)
        }
    }
    PageScaffold(
        title = stringResource(Res.string.LocalBackup_Title),
        onClose = onBackClick,
        screen = {
            Scaffold(
                containerColor = ComposeAppTheme.colors.backgroundBase,
                topBar = {
                    AppBar(
                        title = stringResource(Res.string.LocalBackup_Title),
                        navigationIcon = {
                            HsBackButton(onClick = onBackClick)
                        },
                    )
                }
            ) {
                body(Modifier.padding(it))
            }
        },
    ) {
        body(Modifier)
    }
}

@Composable
private fun LocalBackupTermsContent(termChecked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    TextImportantWarning(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        text = stringResource(Res.string.LocalBackup_TermsWarningText)
    )
    VSpacer(24.dp)
    CellUniversalLawrenceSection(
        listOf {
            LocalBackupTerm(
                text = stringResource(Res.string.LocalBackup_Term1),
                checked = termChecked,
                onCheckedChange = onCheckedChange
            )
        }
    )
}

@Composable
private fun LocalBackupTerm(
    text: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit = {}
) {
    RowUniversal(
        modifier = Modifier.padding(horizontal = 16.dp),
        onClick = {
            onCheckedChange.invoke(checked.not())
        }
    ) {
        HsCheckbox(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
        Spacer(Modifier.width(16.dp))
        subhead2_leah(text = text)
    }
}
