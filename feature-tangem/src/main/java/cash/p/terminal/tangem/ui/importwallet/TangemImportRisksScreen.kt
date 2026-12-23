package cash.p.terminal.tangem.ui.importwallet

import androidx.compose.foundation.background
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
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.tangem_import_risk_1
import cash.p.terminal.resources.tangem_import_risk_2
import cash.p.terminal.resources.tangem_import_risk_3
import cash.p.terminal.resources.tangem_import_risk_4
import cash.p.terminal.resources.tangem_import_risk_5
import cash.p.terminal.resources.tangem_import_risk_6
import cash.p.terminal.resources.tangem_import_risks_confirm
import cash.p.terminal.resources.tangem_import_risks_header
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.ButtonsGroupWithShade
import cash.p.terminal.ui_compose.components.CellUniversalLawrenceSection
import cash.p.terminal.ui_compose.components.HSpacer
import cash.p.terminal.ui_compose.components.HsCheckbox
import cash.p.terminal.ui_compose.components.RowUniversal
import cash.p.terminal.ui_compose.components.TextImportantWarning
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.subhead2_leah
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun TangemImportRisksScreen(
    acknowledgements: List<Boolean>,
    confirmEnabled: Boolean,
    onRiskToggle: (Int) -> Unit,
    onConfirmClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val riskStrings = listOf(
        stringResource(Res.string.tangem_import_risk_1),
        stringResource(Res.string.tangem_import_risk_2),
        stringResource(Res.string.tangem_import_risk_3),
        stringResource(Res.string.tangem_import_risk_4),
        stringResource(Res.string.tangem_import_risk_5),
        stringResource(Res.string.tangem_import_risk_6),
    )

    Column(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
        ) {
            VSpacer(12.dp)
            TextImportantWarning(
                modifier = Modifier.padding(horizontal = 16.dp),
                text = stringResource(Res.string.tangem_import_risks_header),
            )
            VSpacer(12.dp)
            CellUniversalLawrenceSection(items = riskStrings.withIndex().toList()) { (index, riskText) ->
                RowUniversal(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    onClick = { onRiskToggle(index) },
                ) {
                    HsCheckbox(
                        checked = acknowledgements.getOrElse(index) { false },
                        onCheckedChange = { onRiskToggle(index) },
                    )
                    HSpacer(16.dp)
                    subhead2_leah(text = riskText)
                }
            }
            VSpacer(36.dp)
        }

        ButtonsGroupWithShade {
            ButtonPrimaryYellow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                title = stringResource(Res.string.tangem_import_risks_confirm),
                enabled = confirmEnabled,
                onClick = onConfirmClick,
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun TangemImportRisksScreenPreview() {
    ComposeAppTheme(darkTheme = true) {
        Box(modifier = Modifier.background(ComposeAppTheme.colors.backgroundBase)) {
            TangemImportRisksScreen(
                acknowledgements = List(6) { true },
                confirmEnabled = true,
                onRiskToggle = {},
                onConfirmClick = {},
            )
        }
    }
}
