package cash.p.terminal.modules.balance.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cash.p.terminal.core.Caution
import cash.p.terminal.core.getKoinInstance
import cash.p.terminal.feature.wallet.WalletSendPages
import cash.p.terminal.navigation.rememberQrScannerLauncher
import cash.p.terminal.modules.backupalert.BackupAlert
import cash.p.terminal.modules.balance.AccountViewItem
import cash.p.terminal.modules.balance.BalancePlatformActions
import cash.p.terminal.modules.balance.BalanceUiState
import cash.p.terminal.modules.balance.BalanceViewItem2
import cash.p.terminal.modules.balance.BalanceViewModel
import cash.p.terminal.modules.balance.TotalUIState
import cash.p.terminal.modules.balance.token.TokenBalancePage
import cash.p.terminal.modules.contacts.screen.ConfirmationBottomSheet
import cash.p.terminal.modules.hardwarewallet.HardwareCardLockedView
import cash.p.terminal.modules.hardwarewallet.maskedWalletName
import cash.p.terminal.modules.manageaccounts.ManageAccountsModule
import cash.p.terminal.modules.manageaccounts.ManageAccountsPage
import cash.p.terminal.modules.managewallets.ManageWalletsPage
import cash.p.terminal.modules.moneroconfigure.ScreenBackHandler
import cash.p.terminal.modules.walletconnect.WalletConnectEntry
import cash.p.terminal.navigation.AppPages
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.resources.Button_Cancel
import cash.p.terminal.resources.Button_TryAgain
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.WalletConnect_Error_InvalidUrl
import cash.p.terminal.resources.WalletConnect_NewConnect
import cash.p.terminal.resources.WalletConnect_Title
import cash.p.terminal.resources.display_options
import cash.p.terminal.resources.ic_down_24
import cash.p.terminal.resources.ic_qr_scan_20
import cash.p.terminal.resources.ic_search
import cash.p.terminal.resources.ic_wallet_connect_24
import cash.p.terminal.resources.qr_scanner_title_smart_scan
import cash.p.terminal.resources.scan
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.ui_compose.TransparentModalBottomSheet
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.MenuItem
import cash.p.terminal.ui_compose.components.rememberHudMessenger
import cash.p.terminal.ui_compose.components.title3_leah
import cash.p.terminal.ui_compose.entities.ViewState
import cash.p.terminal.ui_compose.rememberDebouncedAction
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.hardware.HardwareCardLockState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

data class HardwareCardLockUiState(
    val lockState: HardwareCardLockState,
    val nfcEnabled: Boolean,
    val isScanning: Boolean,
    val isBalanceHidden: Boolean = false,
)

@Composable
fun BalanceForAccount(
    navigation: HSNavigation,
    accountViewItem: AccountViewItem,
    paddingValuesParent: PaddingValues,
    refreshRequests: Flow<Unit>,
    cardLockUiState: HardwareCardLockUiState,
    onScanCardClick: () -> Unit,
) {
    val isCardLocked = cardLockUiState.lockState != HardwareCardLockState.UNLOCKED
    if (isCardLocked) {
        LockedBalanceAccountContent(
            navigation = navigation,
            accountName = accountViewItem.name,
            paddingValuesParent = paddingValuesParent,
            cardLockUiState = cardLockUiState,
            onScanCardClick = onScanCardClick,
        )
        return
    }
    UnlockedBalanceAccountContent(
        navigation = navigation,
        accountViewItem = accountViewItem,
        paddingValuesParent = paddingValuesParent,
        refreshRequests = refreshRequests,
        isBalanceHidden = cardLockUiState.isBalanceHidden,
    )
}

@Composable
private fun LockedBalanceAccountContent(
    navigation: HSNavigation,
    accountName: String,
    paddingValuesParent: PaddingValues,
    cardLockUiState: HardwareCardLockUiState,
    onScanCardClick: () -> Unit,
) {
    val displayName = maskedWalletName(accountName, cardLockUiState.isBalanceHidden)
    Scaffold(
        containerColor = ComposeAppTheme.colors.backgroundBase,
        topBar = {
            AppBar(
                title = { BalanceTitleRow(navigation, displayName) },
                menuItems = emptyList(),
            )
        },
    ) { paddingValues ->
        HardwareCardLockedView(
            walletName = displayName,
            lockState = cardLockUiState.lockState,
            nfcEnabled = cardLockUiState.nfcEnabled,
            isScanning = cardLockUiState.isScanning,
            onScanClick = onScanCardClick,
            modifier = Modifier.padding(
                top = paddingValues.calculateTopPadding(),
                bottom = paddingValuesParent.calculateBottomPadding(),
            ),
        )
    }
}

@Composable
private fun UnlockedBalanceAccountContent(
    navigation: HSNavigation,
    accountViewItem: AccountViewItem,
    paddingValuesParent: PaddingValues,
    refreshRequests: Flow<Unit>,
    isBalanceHidden: Boolean,
) {
    val viewModel = koinViewModel<BalanceViewModel>()
    val appPages: AppPages = koinInject()
    val platformActions: BalancePlatformActions = koinInject()
    val hud = rememberHudMessenger()
    val qrScanner = navigation.rememberQrScannerLauncher(appPages, viewModel::handleScannedData)
    val scannerTitle = stringResource(Res.string.qr_scanner_title_smart_scan)
    var showInvalidUrlSheet by rememberSaveable { mutableStateOf(false) }
    // The Material 3 sheet renders in its own window above the in-activity lock/calculator
    // overlay. Gating the render on the current lock state (below) keeps it off the lock
    // screen whether the app locks while it is open or an error arrives while already locked.
    val isLocked by platformActions.appLocked.collectAsStateWithLifecycle()
    val uiState = viewModel.uiState
    val openQrScanner = { qrScanner.open(scannerTitle, showPasteButton = true) }
    ScreenBackHandler(onBack = viewModel::cancelReorder, isBackEnabled = uiState.reordering)
    LaunchedEffect(viewModel, refreshRequests) { refreshRequests.collect { viewModel.onRefresh() } }
    LifecycleEventEffect(event = Lifecycle.Event.ON_RESUME) { viewModel.onResume() }
    uiState.errorMessage?.let { message -> hud.showError(message); viewModel.errorShown() }
    LaunchedEffect(viewModel.walletConnectPairingFailed) {
        if (viewModel.walletConnectPairingFailed) { showInvalidUrlSheet = true; viewModel.onHandleRoute() }
    }
    WalletConnectNotSupportedEffect(navigation, viewModel)
    BackupAlert(navigation)
    val navigateToTokenBalance: (BalanceViewItem2) -> Unit =
        rememberDebouncedAction { item -> navigation.slideFromRight(TokenBalancePage(item.wallet)) }

    UnlockedBalanceScaffold(
        paddingValuesParent = paddingValuesParent,
        topBar = {
            UnlockedBalanceTopBar(
                navigation = navigation,
                accountViewItem = accountViewItem,
                isTotalHidden = isBalanceHidden || viewModel.totalUiState is TotalUIState.Hidden,
                reordering = uiState.reordering,
                connectionsSupported = platformActions.connectionsSupported,
                onScanClick = openQrScanner,
            )
        },
    ) {
        if (uiState.viewState == ViewState.Success) {
            BalanceItems(
                balanceViewItems = uiState.balanceViewItems,
                viewModel = viewModel,
                onItemClick = navigateToTokenBalance,
                onBalanceClick = viewModel::onBalanceClick,
                accountViewItem = accountViewItem,
                navigation = navigation,
                uiState = uiState,
                totalState = viewModel.totalUiState,
            )
        }
    }

    BalanceOverlaysHost(
        uiState = uiState,
        isLocked = isLocked,
        showInvalidUrlSheet = showInvalidUrlSheet,
        onRetryQrScan = { showInvalidUrlSheet = false; openQrScanner() },
        onDismissInvalidUrl = { showInvalidUrlSheet = false },
        onDismissExcludedInfo = viewModel::onExcludedInfoDismissed,
        onCloseZcashMigration = viewModel::zcashMigrationAlertHandled,
    )
}

@Composable
private fun WalletConnectNotSupportedEffect(navigation: HSNavigation, viewModel: BalanceViewModel) {
    LaunchedEffect(viewModel.walletConnectNotSupported) {
        viewModel.walletConnectNotSupported?.let {
            getKoinInstance<WalletConnectEntry>().openNotSupported(navigation, it)
            viewModel.onHandleRoute()
        }
    }
}

@Composable
private fun UnlockedBalanceScaffold(
    paddingValuesParent: PaddingValues,
    topBar: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    Scaffold(
        containerColor = ComposeAppTheme.colors.backgroundBase,
        topBar = topBar,
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .padding(
                    top = paddingValues.calculateTopPadding(),
                    bottom = paddingValuesParent.calculateBottomPadding(),
                )
                .fillMaxSize(),
        ) {
            content()
        }
    }
}

@Composable
private fun BalanceOverlaysHost(
    uiState: BalanceUiState,
    isLocked: Boolean,
    showInvalidUrlSheet: Boolean,
    onRetryQrScan: () -> Unit,
    onDismissInvalidUrl: () -> Unit,
    onDismissExcludedInfo: () -> Unit,
    onCloseZcashMigration: (Wallet) -> Unit,
) {
    ZcashMigrationAlertHost(
        wallet = uiState.zcashMigrationAlertWallet,
        onClose = onCloseZcashMigration,
    )
    BalanceModalsHost(
        isLocked = isLocked,
        showInvalidUrlSheet = showInvalidUrlSheet,
        showExcludedInfoSheet = uiState.showExcludedInfoSheet,
        hasZcashMigration = uiState.zcashMigrationAlertWallet != null,
        onRetryQrScan = onRetryQrScan,
        onDismissInvalidUrl = onDismissInvalidUrl,
        onDismissExcludedInfo = onDismissExcludedInfo,
    )
}

@Composable
private fun ZcashMigrationAlertHost(
    wallet: Wallet?,
    onClose: (Wallet) -> Unit,
) {
    val sendPages: WalletSendPages = koinInject()
    wallet?.let {
        sendPages.ZcashMigration(
            wallet = it,
            onClose = { onClose(it) }
        )
    }
}

@Composable
private fun UnlockedBalanceTopBar(
    navigation: HSNavigation,
    accountViewItem: AccountViewItem,
    isTotalHidden: Boolean,
    reordering: Boolean,
    connectionsSupported: Boolean,
    onScanClick: () -> Unit,
) {
    DimmedWhile(active = reordering) {
        AppBar(
            title = {
                val walletName = if (isTotalHidden) "*****" else accountViewItem.name
                BalanceTitleRow(navigation, walletName)
            },
            menuItems = buildList {
                if (accountViewItem.isCoinManagerEnabled) {
                    add(
                        MenuItem(
                            title = TranslatableString.ResString(Res.string.display_options),
                            icon = Res.drawable.ic_search,
                            onClick = { navigation.slideFromRight(ManageWalletsPage()) }
                        )
                    )
                }
                if (!accountViewItem.type.isWatchAccountType) {
                    add(
                        MenuItem(
                            title = TranslatableString.ResString(
                                if (connectionsSupported) Res.string.WalletConnect_NewConnect else Res.string.scan
                            ),
                            icon = Res.drawable.ic_qr_scan_20,
                            onClick = onScanClick,
                        )
                    )
                }
            }
        )
    }
}

@Composable
private fun BalanceModalsHost(
    isLocked: Boolean,
    showInvalidUrlSheet: Boolean,
    showExcludedInfoSheet: Boolean,
    hasZcashMigration: Boolean,
    onRetryQrScan: () -> Unit,
    onDismissInvalidUrl: () -> Unit,
    onDismissExcludedInfo: () -> Unit,
) {
    if (showInvalidUrlSheet && !isLocked) {
        InvalidUrlConnectionBottomSheet(
            onRetry = onRetryQrScan,
            onDismiss = onDismissInvalidUrl,
        )
    }

    if (showExcludedInfoSheet && !isLocked) {
        ExcludedFromTotalInfoSheet(onDismiss = onDismissExcludedInfo)
    }

    // AND-out the in-composition Compose modals (invalid-URL, excluded info, Zcash migration)
    // so a flip never opens a second same-window sheet over them; isLocked keeps it off lock screen.
    FlipHiddenBalanceInfoHost(
        canShow = !isLocked && !showInvalidUrlSheet &&
            !showExcludedInfoSheet &&
            !hasZcashMigration
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InvalidUrlConnectionBottomSheet(
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    TransparentModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        ConfirmationBottomSheet(
            title = stringResource(Res.string.WalletConnect_Title),
            text = stringResource(Res.string.WalletConnect_Error_InvalidUrl),
            iconPainter = painterResource(Res.drawable.ic_wallet_connect_24),
            iconTint = ColorFilter.tint(ComposeAppTheme.colors.statusWarning),
            confirmText = stringResource(Res.string.Button_TryAgain),
            cautionType = Caution.Type.Warning,
            cancelText = stringResource(Res.string.Button_Cancel),
            onConfirm = {
                scope.launch {
                    sheetState.hide()
                    onRetry()
                }
            },
            onClose = {
                scope.launch {
                    sheetState.hide()
                    onDismiss()
                }
            }
        )
    }
}

@Composable
fun BalanceTitleRow(
    navigation: HSNavigation,
    title: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically
    ) {
        title3_leah(
            text = title,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(weight = 1f, fill = false)
        )
        Spacer(modifier = Modifier.width(16.dp))
        Icon(
            painter = painterResource(Res.drawable.ic_down_24),
            contentDescription = null,
            tint = ComposeAppTheme.colors.brandDefault,
            modifier = Modifier
                .testTag("wallet_switcher")
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) {
                    navigation.slideFromBottom(ManageAccountsPage(ManageAccountsModule.Mode.Switcher))
                },
        )
    }
}
