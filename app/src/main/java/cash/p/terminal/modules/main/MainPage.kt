package cash.p.terminal.modules.main

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.BadgedBox
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import cash.p.terminal.R
import cash.p.terminal.core.rememberAuthorizedShowAllTransactionsAction
import cash.p.terminal.core.managers.RateAppManager
import cash.p.terminal.core.notifications.TransactionNotificationManager
import cash.p.terminal.core.usecase.ResolveTransactionItemUseCase
import cash.p.terminal.modules.balance.ui.BalanceScreen
import cash.p.terminal.shared.main.MainDestination
import cash.p.terminal.shared.main.MainDestinationIcon
import cash.p.terminal.shared.main.MainDestinationTitle
import cash.p.terminal.modules.manageaccount.dialogs.BackupRequiredSheet
import cash.p.terminal.modules.market.MarketScreen
import cash.p.terminal.modules.rateapp.RateApp
import cash.p.terminal.modules.releasenotes.ReleaseNotesPage
import cash.p.terminal.modules.rooteddevice.RootedDeviceModule
import cash.p.terminal.modules.rooteddevice.RootedDeviceScreen
import cash.p.terminal.modules.rooteddevice.RootedDeviceViewModel
import cash.p.terminal.modules.sendtokenselect.SendTokenSelectPage
import cash.p.terminal.modules.settings.main.SettingsScreen
import cash.p.terminal.modules.transactionInfo.TransactionInfoPage
import cash.p.terminal.modules.transactions.TransactionsFilterPage
import cash.p.terminal.modules.transactions.TransactionsViewModel
import cash.p.terminal.modules.transactions.TransactionsScreen
import cash.p.terminal.modules.walletconnect.AccountTypeNotSupportedSheet
import cash.p.terminal.modules.walletconnect.WCErrorNoAccountSheet
import cash.p.terminal.modules.walletconnect.WCManager.SupportState
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.PageResumeEffect
import cash.p.terminal.ui_compose.components.AlertDot
import cash.p.terminal.ui_compose.components.ConnectionStatusView
import cash.p.terminal.ui.compose.components.BadgeText
import cash.p.terminal.ui.compose.components.HsBottomNavigation
import cash.p.terminal.ui.compose.components.HsBottomNavigationItem
import cash.p.terminal.ui.extensions.WalletSwitchBottomSheet
import cash.p.terminal.ui.compose.BalanceHideOnFlipHandling
import cash.p.terminal.ui_compose.ModalOverlayTracker
import cash.p.terminal.resources.DeeplinkScheme
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.WalletConnect_Error_NeedBackup
import cash.p.terminal.resources.WalletConnect_Title
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

class MainPage : HSPage(showConnectionPanel = false) {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val activityViewModel = (LocalActivity.current as MainActivity).viewModel
        val intent = activityViewModel.intentLiveData.observeAsState()
        val transactionsViewModel = koinViewModel<TransactionsViewModel>()

        PageResumeEffect(
            onResume = transactionsViewModel::startStatusChecker,
            onPause = {
                transactionsViewModel.stopStatusChecker()
                if (!navigation.skipHideTransactions()) {
                    transactionsViewModel.showAllTransactions(false)
                }
            },
        )
        MainScreenWithRootedDeviceCheck(
            transactionsViewModel = transactionsViewModel,
            navigation = navigation,
            intent = intent.value,
            intentHandled = activityViewModel::intentHandled,
        )
    }
}

// No need to hide transactions when user goes to next screen
// But hides when they go to background on back
private fun HSNavigation.skipHideTransactions(): Boolean {
    val currentPage = lastOrNull()
    return currentPage is TransactionInfoPage || currentPage is TransactionsFilterPage
}

@Composable
private fun MainScreenWithRootedDeviceCheck(
    transactionsViewModel: TransactionsViewModel,
    navigation: HSNavigation,
    intent: Intent?,
    intentHandled: () -> Unit,
    rootedDeviceViewModel: RootedDeviceViewModel = viewModel(factory = RootedDeviceModule.Factory())
) {
    if (rootedDeviceViewModel.showRootedDeviceWarning) {
        RootedDeviceScreen { rootedDeviceViewModel.ignoreRootedDeviceWarning() }
    } else {
        MainScreen(
            transactionsViewModel = transactionsViewModel,
            navigation = navigation,
            intentLiveData = intent,
            intentHandled = intentHandled
        )
    }
}

@Composable
private fun MainScreen(
    transactionsViewModel: TransactionsViewModel,
    navigation: HSNavigation,
    intentLiveData: Intent?,
    intentHandled: () -> Unit,
    viewModel: MainViewModel = koinViewModel()
) {
    val resolveTransactionItem = koinInject<ResolveTransactionItemUseCase>()
    val windowInfo = LocalWindowInfo.current
    val uiState = viewModel.uiState
    val selectedPage = uiState.selectedTabIndex
    val pagerState = rememberPagerState(initialPage = selectedPage) { uiState.mainNavItems.size }

    // On a non-first tab, back returns to the first (Balance) tab instead of leaving the app.
    // On the first tab this stays disabled, so back falls through to the root handler (minimize).
    BackHandler(enabled = selectedPage != 0) {
        viewModel.onSelect(MainDestination.Balance)
    }

    val showAllTransactions = navigation.rememberAuthorizedShowAllTransactionsAction {
        transactionsViewModel.showAllTransactions(true)
    }
    val showAllThenCalendar = navigation.rememberAuthorizedShowAllTransactionsAction {
        transactionsViewModel.showAllTransactions(true)
        transactionsViewModel.onCalendarClick()
    }
    val showAllThenSearch = navigation.rememberAuthorizedShowAllTransactionsAction {
        transactionsViewModel.showAllTransactions(true)
        transactionsViewModel.onSearchClick()
    }

    var showWalletSheet by remember { mutableStateOf(false) }
    var balanceReordering by remember { mutableStateOf(false) }
    BalanceHideOnFlipHandling(
        allowed = !showWalletSheet && !uiState.isHardwareCardLocked &&
            when (uiState.mainNavItems[selectedPage].mainNavItem) {
                MainDestination.Balance, MainDestination.Transactions -> true
                MainDestination.Market, MainDestination.Settings -> false
            },
    )
    val deeplinkScheme = stringResource(Res.string.DeeplinkScheme)
    LaunchedEffect(
        intentLiveData,
        uiState.contentHidden,
        uiState.activeAccountLoaded,
        uiState.isHardwareCardLocked,
    ) {
        if (!uiState.contentHidden && uiState.activeAccountLoaded) {
            val recordUid = intentLiveData?.getStringExtra(TransactionNotificationManager.EXTRA_RECORD_UID)
            if (uiState.isHardwareCardLocked) {
                if (recordUid != null) {
                    intentHandled()
                } else {
                    intentLiveData?.data?.let { uri ->
                        intentHandled()
                        if (isPublicMarketDeeplink(uri.toString(), deeplinkScheme)) {
                            viewModel.handleDeepLink(uri)
                        }
                    }
                }
                return@LaunchedEffect
            }
            if (recordUid != null) {
                viewModel.onSelect(MainDestination.Transactions)
                val item = resolveTransactionItem(recordUid)
                intentHandled()
                if (item != null) {
                    transactionsViewModel.tmpItemToShow = item
                    navigation.slideFromBottom(TransactionInfoPage())
                }
            } else {
                intentLiveData?.data?.let {
                    intentHandled()
                    viewModel.handleDeepLink(it)
                }
            }
        }
    }

    Scaffold(
        containerColor = ComposeAppTheme.colors.backgroundBase,
        bottomBar = {
            Column {
                ConnectionStatusView()
                AnimatedVisibility(
                    visible = !balanceReordering,
                    // Shrinking frees the space with the slide, so the reorder footer follows it down without a jump.
                    enter = expandVertically(),
                    exit = shrinkVertically(),
                ) {
                    HsBottomNavigation(
                        backgroundColor = ComposeAppTheme.colors.backgroundNavigation,
                        elevation = 10.dp
                    ) {
                        uiState.mainNavItems.forEach { item ->
                            HsBottomNavigationItem(
                                icon = {
                                    BadgedIcon(item.badge) {
                                        MainDestinationIcon(
                                            destination = item.mainNavItem,
                                            contentDescription = MainDestinationTitle(item.mainNavItem),
                                        )
                                    }
                                },
                                selected = item.selected,
                                enabled = item.enabled,
                                selectedContentColor = ComposeAppTheme.colors.brandDefault,
                                unselectedContentColor = if (item.enabled) ComposeAppTheme.colors.iconSecondary else
                                    ComposeAppTheme.colors.iconDisabled,
                                onClick = {
                                    viewModel.onSelect(item.mainNavItem)
                                },
                                onLongClick = {
                                    if (item.mainNavItem == MainDestination.Balance) {
                                        showWalletSheet = true
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    ) { paddingValues ->
        Column {
            LaunchedEffect(key1 = selectedPage, block = {
                if (uiState.mainNavItems[selectedPage].mainNavItem != MainDestination.Transactions) {
                    transactionsViewModel.showAllTransactions(false)
                    transactionsViewModel.onLeave()
                }
                pagerState.scrollToPage(selectedPage)
            })

            HorizontalPager(
                modifier = Modifier.weight(1f),
                state = pagerState,
                userScrollEnabled = false,
                verticalAlignment = Alignment.Top
            ) { page ->
                when (uiState.mainNavItems[page].mainNavItem) {
                    MainDestination.Market -> MarketScreen(
                        navigation = navigation,
                        paddingValuesParent = paddingValues,
                        flipAllowed = !showWalletSheet && page == selectedPage,
                    )

                    MainDestination.Balance -> BalanceScreen(
                        navigation = navigation,
                        paddingValues = paddingValues,
                        onReorderModeChange = { balanceReordering = it },
                    )

                    MainDestination.Transactions -> TransactionsScreen(
                        navigation = navigation,
                        paddingValues = paddingValues,
                        viewModel = transactionsViewModel,
                        onShowAllTransactionsClicked = showAllTransactions,
                        onHiddenCalendarClick = showAllThenCalendar,
                        onHiddenSearchClick = showAllThenSearch,
                    )

                    MainDestination.Settings -> SettingsScreen(
                        navigation = navigation,
                        paddingValues = paddingValues,
                        onRequireUnlockedWallet = { viewModel.onSelect(MainDestination.Balance) },
                    )
                }
            }
        }
    }
    // Losing activity-window focus happens both when a modal opens (foreground) and when the
    // app enters the recent-apps switcher. A foreground modal reports its own window focus via
    // hasForegroundModal, which stays true only while the modal is genuinely up front; on
    // entering recents the modal window loses focus too. So hide the content whenever the
    // activity window is unfocused and no modal holds focus — covering plain and modal cases.
    val hideForRecents =
        !windowInfo.isWindowFocused && !ModalOverlayTracker.hasForegroundModal
    HideContentBox(uiState.contentHidden || hideForRecents)

    // Wallet Selection Bottom Sheet
    if (showWalletSheet) {
        WalletSwitchBottomSheet(
            wallets = viewModel.wallets,
            watchingAddresses = viewModel.watchWallets,
            selectedAccount = uiState.activeWallet,
            premiumTypes = uiState.walletSwitchPremiumTypes,
            onSelectListener = { viewModel.onSelect(it) },
            onDismiss = {
                showWalletSheet = false
            }
        )
    }

    if (uiState.showWhatsNew) {
        LaunchedEffect(Unit) {
            navigation.slideFromBottom(ReleaseNotesPage(ReleaseNotesPage.Input(true)))
            viewModel.whatsNewShown()
        }
    }

    if (uiState.showRateAppDialog) {
        val context = LocalContext.current
        RateApp(
            onRateClick = {
                RateAppManager.openPlayMarket(context)
                viewModel.closeRateDialog()
            },
            onCancelClick = { viewModel.closeRateDialog() }
        )
    }

    if (uiState.wcSupportState != null) {
        when (val wcSupportState = uiState.wcSupportState) {
            SupportState.NotSupportedDueToNoActiveAccount -> {
                navigation.slideFromBottom(WCErrorNoAccountSheet())
            }

            SupportState.NotSupportedDueToLockedHardwareCard -> {
                viewModel.onSelect(MainDestination.Balance)
            }

            is SupportState.NotSupportedDueToNonBackedUpAccount -> {
                val text = stringResource(Res.string.WalletConnect_Error_NeedBackup)
                navigation.slideFromBottom(
                    BackupRequiredSheet(BackupRequiredSheet.Input(wcSupportState.account, text))
                )
            }

            is SupportState.NotSupported -> {
                navigation.slideFromBottom(
                    AccountTypeNotSupportedSheet(
                        AccountTypeNotSupportedSheet.Input(
                            iconResId = R.drawable.ic_wallet_connect_24,
                            titleResId = R.string.WalletConnect_Title,
                            connectionLabel = stringResource(Res.string.WalletConnect_Title)
                        )
                    )
                )
            }

            SupportState.Supported -> Unit
        }
        viewModel.wcSupportStateHandled()
    }

    uiState.deeplinkPage?.let { deepLinkPage ->
        LaunchedEffect(deepLinkPage, uiState.isHardwareCardLocked) {
            if (!shouldOpenDeferredDeeplink(deepLinkPage.page, uiState.isHardwareCardLocked)) {
                return@LaunchedEffect
            }
            delay(500)
            navigation.open(deepLinkPage)
            viewModel.deeplinkPageHandled()
        }
    }

    uiState.openSend?.let { openSend ->
        navigation.slideFromRight(
            SendTokenSelectPage(
                SendTokenSelectPage.Input(
                    openSend.blockchainTypes,
                    openSend.tokenTypes,
                    openSend.prefilledData
                )
            )
        )
        viewModel.onSendOpened()
    }


    PageResumeEffect(onResume = viewModel::onResume, onPause = {})
}

@Composable
private fun HideContentBox(contentHidden: Boolean) {
    val backgroundModifier = if (contentHidden) {
        Modifier.background(ComposeAppTheme.colors.backgroundBase)
    } else {
        Modifier
    }
    Box(
        Modifier
            .fillMaxSize()
            .then(backgroundModifier)
    )
}

@Composable
private fun BadgedIcon(
    badge: MainModule.BadgeType?,
    icon: @Composable BoxScope.() -> Unit,
) {
    when (badge) {
        is MainModule.BadgeType.BadgeNumber ->
            BadgedBox(
                badge = {
                    BadgeText(
                        text = badge.number.toString(),
                    )
                },
                content = icon
            )

        MainModule.BadgeType.BadgeDot ->
            BadgedBox(
                badge = { AlertDot() },
                content = icon
            )

        else -> {
            Box {
                icon()
            }
        }
    }
}

internal fun isPublicMarketDeeplink(uri: String?, scheme: String = "pcash"): Boolean {
    if (uri.isNullOrBlank()) return false
    val prefix = "$scheme:"
    if (!uri.startsWith(prefix)) return false
    val afterScheme = uri.removePrefix(prefix).removePrefix("//")
    val target = afterScheme.substringBefore('?').substringBefore('/').substringBefore('#')
    return target == "coin-page"
}

internal fun shouldOpenDeferredDeeplink(page: HSPage, isHardwareCardLocked: Boolean): Boolean =
    !isHardwareCardLocked || !page.requiresUnlockedWallet
