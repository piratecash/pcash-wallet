package cash.p.terminal.shared.desktop.lock

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.desktop_password_risk_accept
import cash.p.terminal.resources.desktop_password_risk_back
import cash.p.terminal.resources.desktop_password_risk_common_text
import cash.p.terminal.resources.desktop_password_risk_create
import cash.p.terminal.resources.desktop_password_risk_empty_text
import cash.p.terminal.resources.desktop_password_risk_empty_title
import cash.p.terminal.resources.desktop_password_risk_weak_text
import cash.p.terminal.resources.desktop_password_risk_weak_title
import cash.p.terminal.ui_compose.components.AppDialog
import cash.p.terminal.ui_compose.components.ButtonPrimaryRed
import cash.p.terminal.ui_compose.components.ButtonPrimaryTransparent
import cash.p.terminal.ui_compose.components.SheetButtons
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.body_leah
import cash.p.terminal.ui_compose.components.headline1_leah
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.PasswordRequirement
import org.jetbrains.compose.resources.stringResource

/** Shown while [consent] holds a warning; [onConfirm] repeats the submit that raised it. */
@Composable
internal fun PasswordRiskDialog(consent: PasswordRiskConsent, confirmTitle: String, onConfirm: () -> Unit) {
    val warning = consent.warning ?: return
    AppDialog(onDismissRequest = consent::onBack, closeOnClickOutside = false) {
        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
        ) {
            RiskExplanation(warning.risk)
            VSpacer(24.dp)
            UnderstandCheckRow(
                checked = warning.accepted,
                onCheckedChange = consent::onAcceptedChange,
                text = stringResource(Res.string.desktop_password_risk_accept),
            )
            VSpacer(24.dp)
            RiskActions(
                confirmTitle = confirmTitle,
                confirmEnabled = warning.accepted,
                onConfirm = onConfirm,
                onBack = consent::onBack,
            )
        }
    }
}

@Composable
private fun RiskExplanation(risk: PasswordRisk) {
    val (title, text) = when (risk) {
        PasswordRisk.WEAK -> Res.string.desktop_password_risk_weak_title to Res.string.desktop_password_risk_weak_text
        PasswordRisk.EMPTY ->
            Res.string.desktop_password_risk_empty_title to Res.string.desktop_password_risk_empty_text
    }
    headline1_leah(text = stringResource(title))
    VSpacer(16.dp)
    body_leah(text = stringResource(text))
    VSpacer(12.dp)
    body_leah(text = stringResource(Res.string.desktop_password_risk_common_text))
}

@Composable
private fun RiskActions(
    confirmTitle: String,
    confirmEnabled: Boolean,
    onConfirm: () -> Unit,
    onBack: () -> Unit,
) {
    SheetButtons(
        primaryModifier = Modifier.fillMaxWidth(),
        secondaryModifier = Modifier.padding(top = 12.dp).then(Modifier.fillMaxWidth()),
        primary = {
            ButtonPrimaryRed(
                modifier = it,
                title = confirmTitle,
                onClick = onConfirm,
                enabled = confirmEnabled,
            )
        },
        secondary = {
            ButtonPrimaryTransparent(
                modifier = it,
                title = stringResource(Res.string.desktop_password_risk_back),
                onClick = onBack,
            )
        },
    )
}

@Composable
private fun PasswordRiskDialogPreview(password: String, accepted: Boolean) {
    val consent = remember {
        PasswordRiskConsent().apply {
            allows(password, listOf(PasswordRequirement.SPECIAL))
            onAcceptedChange(accepted)
        }
    }
    ComposeAppTheme {
        PasswordRiskDialog(consent, stringResource(Res.string.desktop_password_risk_create), onConfirm = {})
    }
}

@Preview
@Composable
private fun PasswordRiskDialogWeakPreview() = PasswordRiskDialogPreview(password = "battery1", accepted = false)

@Preview
@Composable
private fun PasswordRiskDialogEmptyPreview() = PasswordRiskDialogPreview(password = "", accepted = true)
