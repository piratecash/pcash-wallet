package cash.p.terminal.modules.walletconnect.list.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.ModalBottomSheetValue
import androidx.compose.material.rememberModalBottomSheetState
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cash.p.terminal.core.Caution
import cash.p.terminal.modules.contacts.screen.ConfirmationBottomSheet
import cash.p.terminal.modules.evmfee.ButtonsGroupWithShade
import cash.p.terminal.modules.walletconnect.WalletConnectInfoPage
import cash.p.terminal.modules.walletconnect.list.WalletConnectListUiState
import cash.p.terminal.modules.walletconnect.list.WalletConnectListViewModel
import cash.p.terminal.modules.walletconnect.list.WalletConnectListViewModel.ConnectionResult
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.navigation.rememberQrScannerLauncher
import cash.p.terminal.resources.Button_Cancel
import cash.p.terminal.resources.Button_TryAgain
import cash.p.terminal.resources.Info_Title
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.WalletConnect_Error_InvalidUrl
import cash.p.terminal.resources.WalletConnect_NewConnect
import cash.p.terminal.resources.WalletConnect_NoConnection
import cash.p.terminal.resources.WalletConnect_Title
import cash.p.terminal.resources.ic_info_24
import cash.p.terminal.resources.ic_wallet_connect_24
import cash.p.terminal.resources.ic_wallet_connet_48
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.ui.compose.components.ListEmptyView
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.AppModalBottomSheetLayout
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.HsBackButton
import cash.p.terminal.ui_compose.components.MenuItem
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
internal fun WCSessionsScreen(
    navigation: HSNavigation,
    deepLinkUri: String?,
    viewModel: WalletConnectListViewModel = koinViewModel { parametersOf(deepLinkUri) },
) {
    val invalidUrlBottomSheetState = rememberModalBottomSheetState(ModalBottomSheetValue.Hidden)
    val coroutineScope = rememberCoroutineScope()

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    when (viewModel.connectionResult) {
        ConnectionResult.Error -> {
            LaunchedEffect(viewModel.connectionResult) {
                coroutineScope.launch {
                    delay(300)
                    invalidUrlBottomSheetState.show()
                }
            }
            viewModel.onRouteHandled()
        }

        else -> Unit
    }

    LifecycleEventEffect(event = Lifecycle.Event.ON_RESUME) {
        viewModel.refreshList()
    }

    val scannerTitle = stringResource(Res.string.WalletConnect_Title)
    val qrScanner = navigation.rememberQrScannerLauncher(koinInject(), viewModel::setConnectionUri)

    AppModalBottomSheetLayout(
        sheetState = invalidUrlBottomSheetState,
        sheetContent = {
            InvalidUrlSheetContent(
                onRetry = {
                    coroutineScope.launch {
                        invalidUrlBottomSheetState.hide()
                        qrScanner.open(scannerTitle, showPasteButton = true)
                    }
                },
                onClose = {
                    coroutineScope.launch { invalidUrlBottomSheetState.hide() }
                }
            )
        }
    ) {
        WCSessionsContent(
            uiState = uiState,
            navigation = navigation,
            onDelete = viewModel::onDelete,
            onShowError = viewModel::errorShown,
            onNewConnection = { qrScanner.open(scannerTitle, showPasteButton = true) },
        )
    }
}

@Composable
private fun InvalidUrlSheetContent(onRetry: () -> Unit, onClose: () -> Unit) {
    ConfirmationBottomSheet(
        title = stringResource(Res.string.WalletConnect_Title),
        text = stringResource(Res.string.WalletConnect_Error_InvalidUrl),
        iconPainter = painterResource(Res.drawable.ic_wallet_connect_24),
        iconTint = ColorFilter.tint(ComposeAppTheme.colors.statusWarning),
        confirmText = stringResource(Res.string.Button_TryAgain),
        cautionType = Caution.Type.Warning,
        cancelText = stringResource(Res.string.Button_Cancel),
        onConfirm = onRetry,
        onClose = onClose
    )
}

@Composable
private fun WCSessionsContent(
    uiState: WalletConnectListUiState,
    navigation: HSNavigation,
    onDelete: (String) -> Unit,
    onShowError: () -> Unit,
    onNewConnection: () -> Unit,
) {
    Scaffold(
        containerColor = ComposeAppTheme.colors.backgroundBase,
        topBar = {
            AppBar(
                title = stringResource(Res.string.WalletConnect_Title),
                navigationIcon = {
                    HsBackButton(onClick = navigation::navigateUpSafely)
                },
                menuItems = listOf(
                    MenuItem(
                        title = TranslatableString.ResString(Res.string.Info_Title),
                        icon = Res.drawable.ic_info_24,
                        onClick = { navigation.slideFromBottom(WalletConnectInfoPage()) }
                    )
                )
            )
        }
    ) { innerPaddings ->
        Column(
            modifier = Modifier
                .windowInsetsPadding(NavigationBarDefaults.windowInsets)
                .padding(innerPaddings)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                if (uiState.sessionViewItems.isEmpty()) {
                    ListEmptyView(
                        text = stringResource(Res.string.WalletConnect_NoConnection),
                        icon = Res.drawable.ic_wallet_connet_48
                    )
                } else {
                    WCSessionList(uiState, navigation, onDelete, onShowError)
                }
            }
            ButtonsGroupWithShade {
                ButtonPrimaryYellow(
                    modifier = Modifier
                        .padding(start = 16.dp, end = 16.dp)
                        .fillMaxWidth(),
                    title = stringResource(Res.string.WalletConnect_NewConnect),
                    onClick = onNewConnection
                )
            }
        }
    }
}
