package cash.p.terminal.modules.walletconnect.session

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import cash.p.terminal.modules.walletconnect.WCUtils
import cash.p.terminal.modules.walletconnect.WCVerifyAlertCard
import cash.p.terminal.modules.walletconnect.closeOnceOnTop
import cash.p.terminal.modules.walletconnect.list.ui.dAppIconRequest
import cash.p.terminal.modules.walletconnect.request.WCRequest
import cash.p.terminal.modules.walletconnect.request.WCRequestPage
import cash.p.terminal.modules.walletconnect.session.ui.StatusCell
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.resources.Button_Cancel
import cash.p.terminal.resources.Button_Close
import cash.p.terminal.resources.Button_Connect
import cash.p.terminal.resources.Button_Disconnect
import cash.p.terminal.resources.Button_Remove
import cash.p.terminal.resources.Error
import cash.p.terminal.resources.Hud_Text_NoInternet
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.WalletConnect_ActiveWallet
import cash.p.terminal.resources.WalletConnect_PendingRequests
import cash.p.terminal.resources.WalletConnect_Title
import cash.p.terminal.resources.WalletConnect_Url
import cash.p.terminal.resources.ic_arrow_right
import cash.p.terminal.resources.ic_close_24
import cash.p.terminal.resources.ic_platform_placeholder_24
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.ButtonPrimaryDefault
import cash.p.terminal.ui_compose.components.ButtonPrimaryRed
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.CellUniversalLawrenceSection
import cash.p.terminal.ui_compose.components.HeaderText
import cash.p.terminal.ui_compose.components.MenuItem
import cash.p.terminal.ui_compose.components.RowUniversal
import cash.p.terminal.ui_compose.components.TextImportantWarning
import cash.p.terminal.ui_compose.components.TitleValueCell
import cash.p.terminal.ui_compose.components.rememberHudMessenger
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import coil3.compose.rememberAsyncImagePainter
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

class WCSessionPage(val input: WCSessionModule.Input?) : HSPage(requiresUnlockedWallet = true) {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel: WCSessionViewModel = koinViewModel { parametersOf(input?.sessionTopic) }

        WCSessionScreen(
            uiState = viewModel.uiState,
            onCloseClick = navigation::navigateUpSafely,
            onRequestClick = { request ->
                viewModel.setRequestToOpen(request)
                navigation.slideFromBottom(WCRequestPage())
            },
            onConnect = viewModel::connect,
            onDisconnect = viewModel::disconnect,
            onCancel = viewModel::rejectProposal,
        )
        WCSessionEventsEffect(viewModel)

        val closed = viewModel.uiState.closed
        LaunchedEffect(closed) {
            if (closed) navigation.closeOnceOnTop(this@WCSessionPage)
        }
    }

}

@Composable
private fun WCSessionEventsEffect(viewModel: WCSessionViewModel) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val hud = rememberHudMessenger()
    val defaultErrorText by rememberUpdatedState(stringResource(Res.string.Error))
    val noInternetText by rememberUpdatedState(stringResource(Res.string.Hud_Text_NoInternet))
    LaunchedEffect(lifecycleOwner, viewModel, hud) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            launch { viewModel.errorEvents.collect { hud.showError(it ?: defaultErrorText) } }
            launch { viewModel.noInternetEvents.collect { hud.showError(noInternetText) } }
        }
    }
}

@Composable
private fun WCSessionScreen(
    uiState: WCSessionUiState,
    onCloseClick: () -> Unit,
    onRequestClick: (WCRequest) -> Unit,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onCancel: () -> Unit,
) {
    Column(
        modifier = Modifier
            .windowInsetsPadding(NavigationBarDefaults.windowInsets)
            .background(color = ComposeAppTheme.colors.backgroundBase)
    ) {
        AppBar(
            title = stringResource(Res.string.WalletConnect_Title),
            showSpinner = uiState.connecting,
            menuItems = listOf(
                MenuItem(
                    title = TranslatableString.ResString(Res.string.Button_Close),
                    icon = Res.drawable.ic_close_24,
                    onClick = onCloseClick,
                    enabled = uiState.closeEnabled,
                    tint = if (uiState.closeEnabled) {
                        ComposeAppTheme.colors.brandDefault
                    } else {
                        ComposeAppTheme.colors.iconDisabled
                    }
                )
            )
        )
        WCSessionListContent(uiState, onRequestClick)
        uiState.buttonStates?.let { ActionButtons(it, onConnect, onDisconnect, onCancel) }
    }
}

@Composable
private fun ColumnScope.WCSessionListContent(
    uiState: WCSessionUiState,
    onRequestClick: (WCRequest) -> Unit,
) {
    val hud = rememberHudMessenger()
    uiState.showError?.let { SideEffect { hud.showError(it) } }

    Column(
        modifier = Modifier
            .verticalScroll(rememberScrollState())
            .weight(1f)
            .fillMaxWidth()
    ) {
        PeerHeader(uiState.peerMeta)
        WCVerifyAlertCard(uiState.verifyAlert, Modifier.padding(horizontal = 16.dp))

        val pendingRequests = uiState.pendingRequests
        if (pendingRequests.isNotEmpty()) {
            HeaderText(text = stringResource(Res.string.WalletConnect_PendingRequests))
            CellUniversalLawrenceSection(pendingRequests) { item ->
                RequestCell(viewItem = item) { onRequestClick(item.request) }
            }
            Spacer(Modifier.height(32.dp))
        }

        SessionInfoSection(uiState)
        uiState.hint?.let {
            Spacer(Modifier.height(12.dp))
            TextImportantWarning(
                modifier = Modifier.padding(horizontal = 16.dp),
                text = it
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun PeerHeader(peerMeta: PeerMetaItem?) {
    Row(
        modifier = Modifier.padding(
            top = 12.dp,
            start = 24.dp,
            end = 24.dp,
            bottom = 24.dp
        ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Image(
            modifier = Modifier
                .size(72.dp)
                .clip(RoundedCornerShape(15.dp)),
            painter = rememberAsyncImagePainter(
                model = dAppIconRequest(peerMeta?.icon),
                error = painterResource(Res.drawable.ic_platform_placeholder_24)
            ),
            contentDescription = null,
        )
        Text(
            modifier = Modifier.padding(start = 16.dp),
            text = peerMeta?.name ?: "",
            style = ComposeAppTheme.typography.headline1,
            color = ComposeAppTheme.colors.textPrimary
        )
    }
}

@Composable
private fun SessionInfoSection(uiState: WCSessionUiState) {
    CellUniversalLawrenceSection(
        listOf<@Composable () -> Unit>(
            { StatusCell(uiState.status) },
            {
                val url = uiState.peerMeta?.url?.let(WCUtils::getCleanedUrl) ?: ""
                TitleValueCell(stringResource(Res.string.WalletConnect_Url), url)
            },
            {
                TitleValueCell(
                    stringResource(Res.string.WalletConnect_ActiveWallet),
                    uiState.peerMeta?.accountName ?: ""
                )
            },
        )
    )
}

@Composable
private fun ActionButtons(
    buttonsStates: WCSessionButtonStates,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    onCancel: () -> Unit,
) {
    Column(Modifier.padding(horizontal = 24.dp)) {
        if (buttonsStates.connect.visible) {
            ButtonPrimaryYellow(
                modifier = Modifier.fillMaxWidth(),
                title = stringResource(Res.string.Button_Connect),
                enabled = buttonsStates.connect.enabled,
                onClick = onConnect
            )
        }
        if (buttonsStates.disconnect.visible) {
            Spacer(Modifier.height(16.dp))
            ButtonPrimaryRed(
                modifier = Modifier.fillMaxWidth(),
                title = stringResource(Res.string.Button_Disconnect),
                enabled = buttonsStates.disconnect.enabled,
                onClick = onDisconnect
            )

        }
        if (buttonsStates.cancel.visible) {
            Spacer(Modifier.height(16.dp))
            ButtonPrimaryDefault(
                modifier = Modifier.fillMaxWidth(),
                title = stringResource(Res.string.Button_Cancel),
                onClick = onCancel
            )
        }
        if (buttonsStates.remove.visible) {
            Spacer(Modifier.height(16.dp))
            ButtonPrimaryRed(
                modifier = Modifier.fillMaxWidth(),
                title = stringResource(Res.string.Button_Remove),
                onClick = onDisconnect
            )
        }
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun RequestCell(
    viewItem: WCRequestViewItem,
    onRequestClick: (WCRequestViewItem) -> Unit,
) {
    RowUniversal(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        onClick = { onRequestClick.invoke(viewItem) }
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = viewItem.title,
                style = ComposeAppTheme.typography.body,
                color = ComposeAppTheme.colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = viewItem.subtitle,
                style = ComposeAppTheme.typography.subhead2,
                color = ComposeAppTheme.colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Image(
            modifier = Modifier.padding(start = 5.dp),
            painter = painterResource(Res.drawable.ic_arrow_right),
            contentDescription = null,
        )
    }
}
