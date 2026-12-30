package cash.p.terminal.modules.walletconnect.request

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.tooling.preview.Preview
import cash.p.terminal.core.CautionWarningBlock
import cash.p.terminal.core.HSCaution
import cash.p.terminal.modules.evmfee.ButtonsGroupWithShade
import cash.p.terminal.modules.sendevmtransaction.SectionView
import cash.p.terminal.modules.walletconnect.WCVerifyAlertCard
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.resources.Button_Close
import cash.p.terminal.resources.Button_Reject
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ic_close_24
import cash.p.terminal.resources.send_maybe_sent_description
import cash.p.terminal.resources.send_maybe_sent_title
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.ButtonPrimaryDefault
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.MenuItem
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.rememberHudMessenger
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
internal fun WcRequestScreen(
    navigation: HSNavigation,
    request: WCRequest,
    wcAction: AbstractWCAction,
    onFinish: () -> Unit,
    viewModel: WCRequestViewModel = koinViewModel { parametersOf(request, wcAction) },
) {
    val uiState = viewModel.uiState
    val currentOnFinish by rememberUpdatedState(onFinish)
    val hud = rememberHudMessenger()

    LaunchedEffect(uiState.errorText) {
        uiState.errorText?.let {
            hud.showError(it)
            viewModel.errorShown()
        }
    }

    LaunchedEffect(uiState.finish) {
        if (uiState.finish) {
            currentOnFinish()
        }
    }

    Scaffold(
        containerColor = ComposeAppTheme.colors.backgroundBase,
        topBar = {
            AppBar(
                title = uiState.title.getString(),
                menuItems = listOf(
                    MenuItem(
                        title = TranslatableString.ResString(Res.string.Button_Close),
                        icon = Res.drawable.ic_close_24,
                        onClick = navigation::navigateUpSafely
                    )
                )
            )
        },
        bottomBar = {
            RequestButtons(
                approveTitle = uiState.approveButtonTitle.getString(),
                approveEnabled = uiState.runnable,
                rejectEnabled = uiState.rejectEnabled,
                caution = uiState.caution,
                onApprove = viewModel::approve,
                onReject = viewModel::reject,
            )
        }
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(it)
                .fillMaxWidth()
        ) {
            VSpacer(12.dp)

            WCVerifyAlertCard(uiState.verifyAlert, Modifier.padding(horizontal = 16.dp))

            uiState.contentItems.forEach { sectionViewItem ->
                SectionView(
                    sectionViewItem.viewItems,
                    navigation
                )
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun RequestButtons(
    approveTitle: String,
    approveEnabled: Boolean,
    rejectEnabled: Boolean,
    caution: HSCaution?,
    onApprove: () -> Unit,
    onReject: () -> Unit,
) {
    ButtonsGroupWithShade(modifier = Modifier.navigationBarsPadding()) {
        Column(Modifier.padding(horizontal = 24.dp)) {
            caution?.let { CautionWarningBlock(it, Modifier.padding(bottom = 12.dp)) }
            ButtonPrimaryYellow(
                modifier = Modifier.fillMaxWidth(),
                title = approveTitle,
                onClick = onApprove,
                enabled = approveEnabled
            )
            VSpacer(16.dp)
            ButtonPrimaryDefault(
                modifier = Modifier.fillMaxWidth(),
                title = stringResource(Res.string.Button_Reject),
                onClick = onReject,
                enabled = rejectEnabled
            )
        }
    }
}

@Preview
@Composable
private fun RequestButtonsMaybeSentPreview() {
    ComposeAppTheme {
        RequestButtons(
            approveTitle = "Send",
            approveEnabled = false,
            rejectEnabled = false,
            caution = HSCaution(
                s = TranslatableString.ResString(Res.string.send_maybe_sent_title),
                type = HSCaution.Type.Warning,
                description = TranslatableString.ResString(Res.string.send_maybe_sent_description),
            ),
            onApprove = {},
            onReject = {},
        )
    }
}
