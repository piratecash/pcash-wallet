package cash.p.terminal.modules.createaccount.humanentropy

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.modules.createaccount.PlatformCreateWalletStrings
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.human_entropy_gate_before_continue
import cash.p.terminal.resources.human_entropy_gate_checkbox
import cash.p.terminal.resources.human_entropy_gate_hardware_description
import cash.p.terminal.resources.human_entropy_gate_hardware_title
import cash.p.terminal.resources.human_entropy_gate_proceed
import cash.p.terminal.resources.human_entropy_gate_safer_alternatives
import cash.p.terminal.resources.human_entropy_gate_title
import cash.p.terminal.resources.human_entropy_gate_warning
import cash.p.terminal.resources.ic_smartphone_20
import cash.p.terminal.resources.ic_wallet_20
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.ButtonPrimaryTransparent
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.ButtonsGroupWithShade
import cash.p.terminal.ui_compose.components.CellUniversalLawrenceSection
import cash.p.terminal.ui_compose.components.HSpacer
import cash.p.terminal.ui_compose.components.HeaderText
import cash.p.terminal.ui_compose.components.HsBackButton
import cash.p.terminal.ui_compose.components.HsCheckbox
import cash.p.terminal.ui_compose.components.RowUniversal
import cash.p.terminal.ui_compose.components.TextImportantWarningInline
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.subhead1_leah
import cash.p.terminal.ui_compose.components.subhead2_grey
import cash.p.terminal.ui_compose.components.subhead2_leah
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private data class GateAlternativeItem(
    val icon: DrawableResource,
    val title: String,
    val description: String,
)

@Composable
internal fun HumanEntropyGateScreen(
    gateAccepted: Boolean,
    onGateCheckedChange: (Boolean) -> Unit,
    onReturnToGenerator: () -> Unit,
    onProceed: () -> Unit,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        containerColor = ComposeAppTheme.colors.backgroundBase,
        topBar = {
            AppBar(
                title = stringResource(Res.string.human_entropy_gate_title),
                navigationIcon = { HsBackButton(onClick = onBackClick) },
            )
        },
        bottomBar = {
            GateBottomBar(
                gateAccepted = gateAccepted,
                onReturnToGenerator = onReturnToGenerator,
                onProceed = onProceed,
            )
        },
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState()),
        ) {
            VSpacer(12.dp)
            TextImportantWarningInline(
                modifier = Modifier.padding(horizontal = 16.dp),
                text = stringResource(Res.string.human_entropy_gate_warning),
            )
            VSpacer(24.dp)
            HeaderText(stringResource(Res.string.human_entropy_gate_safer_alternatives))
            GateAlternativesCard()
            VSpacer(24.dp)
            HeaderText(stringResource(Res.string.human_entropy_gate_before_continue))
            GateConsentCard(
                gateAccepted = gateAccepted,
                onGateCheckedChange = onGateCheckedChange,
            )
            VSpacer(32.dp)
        }
    }
}

@Composable
private fun GateBottomBar(
    gateAccepted: Boolean,
    onReturnToGenerator: () -> Unit,
    onProceed: () -> Unit,
) {
    ButtonsGroupWithShade(modifier = Modifier.navigationBarsPadding()) {
        Column(modifier = Modifier.padding(horizontal = 16.dp)) {
            ButtonPrimaryYellow(
                modifier = Modifier.fillMaxWidth(),
                title = stringResource(PlatformCreateWalletStrings.gateReturnToGeneratorButton),
                onClick = onReturnToGenerator,
            )
            VSpacer(12.dp)
            ButtonPrimaryTransparent(
                modifier = Modifier.fillMaxWidth(),
                title = stringResource(Res.string.human_entropy_gate_proceed),
                enabled = gateAccepted,
                onClick = onProceed,
            )
        }
    }
}

@Composable
private fun GateAlternativesCard() {
    val alternatives = listOf(
        GateAlternativeItem(
            icon = Res.drawable.ic_smartphone_20,
            title = stringResource(PlatformCreateWalletStrings.gateGeneratorTitle),
            description = stringResource(PlatformCreateWalletStrings.gateGeneratorDescription),
        ),
        GateAlternativeItem(
            icon = Res.drawable.ic_wallet_20,
            title = stringResource(Res.string.human_entropy_gate_hardware_title),
            description = stringResource(Res.string.human_entropy_gate_hardware_description),
        ),
    )
    CellUniversalLawrenceSection(items = alternatives) { item ->
        GateAlternativeRow(item = item)
    }
}

@Composable
private fun GateConsentCard(
    gateAccepted: Boolean,
    onGateCheckedChange: (Boolean) -> Unit,
) {
    CellUniversalLawrenceSection(showFrame = true) {
        RowUniversal(
            modifier = Modifier.padding(horizontal = 16.dp),
            verticalAlignment = Alignment.Top,
            onClick = { onGateCheckedChange(!gateAccepted) },
        ) {
            HsCheckbox(
                checked = gateAccepted,
                modifier = Modifier.padding(top = 2.dp),
                onCheckedChange = onGateCheckedChange,
            )
            HSpacer(16.dp)
            subhead2_leah(text = stringResource(Res.string.human_entropy_gate_checkbox))
        }
    }
}

@Composable
private fun GateAlternativeRow(item: GateAlternativeItem) {
    RowUniversal(
        modifier = Modifier.padding(horizontal = 16.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            modifier = Modifier.size(24.dp),
            painter = painterResource(item.icon),
            contentDescription = null,
            tint = ComposeAppTheme.colors.iconSecondary,
        )
        HSpacer(16.dp)
        Column(modifier = Modifier.weight(1f)) {
            subhead1_leah(text = item.title)
            VSpacer(4.dp)
            subhead2_grey(text = item.description)
        }
    }
}

@Preview
@Composable
private fun HumanEntropyGateScreenPreview() {
    ComposeAppTheme {
        HumanEntropyGateScreen(
            gateAccepted = false,
            onGateCheckedChange = {},
            onReturnToGenerator = {},
            onProceed = {},
            onBackClick = {},
        )
    }
}
