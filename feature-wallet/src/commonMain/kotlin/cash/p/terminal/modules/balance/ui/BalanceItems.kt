package cash.p.terminal.modules.balance.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cash.p.terminal.core.rememberPremiumAction
import cash.p.terminal.feature.wallet.FaqTopic
import cash.p.terminal.feature.wallet.WalletPlatformPages
import cash.p.terminal.feature.wallet.WalletSendPages
import cash.p.terminal.feature.wallet.openFaq
import cash.p.terminal.featureStacking.ui.staking.StackingPage
import cash.p.terminal.modules.balance.AccountViewItem
import cash.p.terminal.modules.balance.BackupRequirementState
import cash.p.terminal.modules.balance.BalanceUiState
import cash.p.terminal.modules.balance.BalanceViewItem2
import cash.p.terminal.modules.balance.BalancePlatformActions
import cash.p.terminal.modules.balance.BalanceViewModel
import cash.p.terminal.modules.balance.HeaderNote
import cash.p.terminal.modules.balance.TotalUIState
import cash.p.terminal.modules.displayoptions.DisplayOptionsPage
import cash.p.terminal.modules.emergencytransfer.EmergencyTransferBanner
import cash.p.terminal.modules.emergencytransfer.ui.EmergencyReportInput
import cash.p.terminal.modules.emergencytransfer.ui.EmergencyReportPage
import cash.p.terminal.modules.manageaccount.dialogs.showBackupRequiredDialog
import cash.p.terminal.modules.manageaccounts.ManageAccountsModule
import cash.p.terminal.modules.nft.NftCollectionPage
import cash.p.terminal.modules.nft.NftCollectionSource
import cash.p.terminal.modules.nft.NftCollectionsViewModel
import cash.p.terminal.modules.nft.NftGramHintsViewModel
import cash.p.terminal.modules.nft.gram.nftGramHints
import cash.p.terminal.modules.nft.gram.rememberNftGramInfoOpener
import cash.p.terminal.modules.nft.NftPreviewPage
import cash.p.terminal.modules.nft.NftSectionTitle
import cash.p.terminal.modules.nft.renew.NftDomainRenewPage
import cash.p.terminal.modules.nft.renew.NftDomainRenewalBanner
import cash.p.terminal.modules.nft.renew.NftDomainRenewalViewModel
import cash.p.terminal.modules.nft.renew.renewUntilText
import cash.p.terminal.modules.nft.manage.NftManagePage
import cash.p.terminal.modules.managewallets.ManageWalletsPage
import cash.p.terminal.modules.nft.ui.NftCollectionsSection
import cash.p.terminal.modules.receive.ui.ReceiveChooseCoinPage
import cash.p.terminal.modules.restoreaccount.RestoreAccountPage
import cash.p.terminal.modules.restoreaccount.restoreshamir.RestoreShamirPage
import cash.p.terminal.modules.syncerror.closeSyncErrorDialogUnlessFailing
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.PageResumeEffect
import cash.p.terminal.resources.AccountRecovery_MigrationRecommended
import cash.p.terminal.resources.AccountRecovery_MigrationRequired
import cash.p.terminal.resources.Balance_NoCoinsAlert
import cash.p.terminal.resources.Balance_Receive
import cash.p.terminal.resources.Balance_Receive_BackupRequired_Description
import cash.p.terminal.resources.Balance_Send
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Swap
import cash.p.terminal.resources.balance_swap_backup_required_description
import cash.p.terminal.resources.emergency_transfer_banner_confirming
import cash.p.terminal.resources.emergency_transfer_banner_left
import cash.p.terminal.resources.ic_arrow_down_left_24
import cash.p.terminal.resources.ic_arrow_up_right_24
import cash.p.terminal.resources.ic_coins_stacking
import cash.p.terminal.resources.ic_empty_wallet
import cash.p.terminal.resources.ic_swap_24
import cash.p.terminal.resources.multi_swap_unfinished
import cash.p.terminal.resources.multi_swap_unfinished_plural
import cash.p.terminal.resources.nft_collections
import cash.p.terminal.resources.staking
import cash.p.terminal.resources.staking_details
import cash.p.terminal.ui_compose.Select
import cash.p.terminal.ui_compose.components.BalanceActionButton
import cash.p.terminal.ui_compose.components.BorderedArrowBanner
import cash.p.terminal.ui_compose.components.HSSwipeRefresh
import cash.p.terminal.ui_compose.components.HudMessenger
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.openOrNotifyUnsupported
import cash.p.terminal.ui_compose.components.rememberHudMessenger
import cash.p.terminal.ui_compose.components.showNotSupportedOnPlatform
import cash.p.terminal.ui_compose.components.subhead2_grey
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.BalanceSortType
import cash.p.terminal.wallet.policy.PlatformOperation
import cash.p.terminal.wallet.policy.PlatformOperationSupport
import cash.p.terminal.wallet.tokenQueryId
import io.horizontalsystems.core.Translator
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BalanceItems(
    balanceViewItems: List<BalanceViewItem2>,
    viewModel: BalanceViewModel,
    onItemClick: (BalanceViewItem2) -> Unit,
    onBalanceClick: (BalanceViewItem2) -> Unit,
    accountViewItem: AccountViewItem,
    navigation: HSNavigation,
    uiState: BalanceUiState,
    totalState: TotalUIState,
) {
    val platformActions: BalancePlatformActions = koinInject()
    val pages: WalletSendPages = koinInject()
    val mainPage = koinInject<WalletPlatformPages>().mainPage
    val operationSupport = koinInject<PlatformOperationSupport>()
    val swapSupported = operationSupport.supports(PlatformOperation.Swap)
    val hud = rememberHudMessenger()
    DisposableEffect(true) {
        platformActions.onBalancePageActive()
        onDispose {
            platformActions.onBalancePageInactive()
        }
    }

    val nftViewModel: NftCollectionsViewModel = koinViewModel { parametersOf(NftCollectionSource.AllWallets) }
    val renewalViewModel: NftDomainRenewalViewModel = koinViewModel()
    val gramViewModel: NftGramHintsViewModel = koinViewModel()
    val openNftGramInfo = navigation.rememberNftGramInfoOpener()
    PageResumeEffect(
        onResume = {
            nftViewModel.onResume()
            renewalViewModel.onResume()
            gramViewModel.onResume()
            viewModel.onPageResume()
        },
        onPause = {},
    )

    val failingWallets = balanceViewItems.filter { it.failedIconVisible }.map { it.wallet }
    LaunchedEffect(failingWallets) {
        navigation.closeSyncErrorDialogUnlessFailing(failingWallets)
    }

    var revealedCardId by remember { mutableStateOf<Int?>(null) }

    val onClickSyncError: (BalanceViewItem2) -> Unit = remember {
        {
            onSyncErrorClicked(
                it,
                viewModel,
                navigation,
                hud
            )
        }
    }

    val onDisable: (BalanceViewItem2) -> Unit = remember {
        {
            viewModel.disable(it)
        }
    }

    val reordering = uiState.reordering
    val selectSortType = navigation.rememberPremiumAction<BalanceSortType>(viewModel::setSortType)
    val listState = rememberSaveable(
        accountViewItem.id,
        uiState.sortType,
        saver = LazyListState.Saver
    ) {
        LazyListState()
    }
    val reorderState = rememberBalanceReorderState(
        listState = listState,
        assetIds = remember(balanceViewItems) { balanceViewItems.mapTo(HashSet()) { it.wallet.tokenQueryId } },
        // The press that opens the mode does not lift: the screen rearranges under the finger.
        onLift = {
            val lifts = viewModel.uiState.reordering
            if (!lifts) viewModel.startReorder()
            if (viewModel.uiState.reordering) hud.vibrate()
            lifts
        },
        onMove = { from, to ->
            viewModel.moveReorderItem(from, to)
            hud.vibrate()
        },
    )
    LaunchedEffect(reordering) {
        if (reordering) revealedCardId = null else reorderState.onDragEnd()
    }

    BalanceReorderFrame(reordering, viewModel::cancelReorder, viewModel::finishReorder) { bottomPadding ->
        HSSwipeRefresh(
            refreshing = uiState.isRefreshing,
            onRefresh = {
                viewModel.onRefresh()
                nftViewModel.refresh()
            },
            enabled = !reordering,
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .reorderContainer(
                        state = reorderState,
                        enabled = uiState.sortType == BalanceSortType.Manual,
                        handlesShown = reordering,
                    ),
                state = listState,
                contentPadding = PaddingValues(bottom = bottomPadding),
            ) {
                item {
                    val standardActionsVisible =
                        uiState.balanceTabButtonsEnabled && !accountViewItem.isWatchAccount
                    val watchStakingVisible =
                        uiState.watchStakingType != null && accountViewItem.isWatchAccount
                    DimmedWhile(active = reordering) {
                        BalanceSummary(
                            modifier = Modifier.padding(vertical = 12.dp),
                            totalState = totalState,
                            onToggleVisibility = remember {
                                {
                                    viewModel.toggleBalanceVisibility()
                                    hud.vibrate()
                                }
                            },
                            onToggleTotalType = remember {
                                {
                                    viewModel.toggleTotalType()
                                    hud.vibrate()
                                }
                            },
                            actions = when {
                                standardActionsVisible -> {
                                    {
                                        BalanceActionButton(
                                            icon = Res.drawable.ic_arrow_up_right_24,
                                            label = stringResource(Res.string.Balance_Send),
                                            iconRotation = -90f,
                                            onClick = {
                                                navigation.openIfSupported(
                                                    operationSupport,
                                                    PlatformOperation.Send,
                                                    hud,
                                                ) {
                                                    pages.sendTokenSelect(null)
                                                }
                                            },
                                        )
                                        BalanceActionButton(
                                            icon = Res.drawable.ic_arrow_down_left_24,
                                            label = stringResource(Res.string.Balance_Receive),
                                            dimmed = viewModel.isBackupRequired,
                                            onClick = {
                                                navigation.openIfBackedUp(
                                                    viewModel.getBackupRequirementState(),
                                                    Res.string.Balance_Receive_BackupRequired_Description,
                                                ) {
                                                    viewModel.getSingleWalletForReceive()
                                                    navigation.slideFromRight(ReceiveChooseCoinPage())
                                                }
                                            },
                                        )
                                        if (viewModel.isSwapEnabled) {
                                            BalanceActionButton(
                                                icon = Res.drawable.ic_swap_24,
                                                label = stringResource(Res.string.Swap),
                                                dimmed = viewModel.isBackupRequired,
                                                onClick = {
                                                    navigation.openSwap(
                                                        operationSupport,
                                                        viewModel.getBackupRequirementState(),
                                                        hud,
                                                    ) { pages.swapFrom(null) }
                                                },
                                            )
                                        }
                                        if (viewModel.isStackingEnabled) {
                                            BalanceActionButton(
                                                icon = Res.drawable.ic_coins_stacking,
                                                label = stringResource(Res.string.staking),
                                                onClick = {
                                                    navigation.slideFromRight(StackingPage(null))
                                                },
                                            )
                                        }
                                    }
                                }

                                watchStakingVisible -> {
                                    {
                                        BalanceActionButton(
                                            icon = Res.drawable.ic_coins_stacking,
                                            label = stringResource(Res.string.staking_details),
                                            onClick = {
                                                navigation.slideFromRight(StackingPage(uiState.watchStakingType))
                                            },
                                        )
                                    }
                                }

                                else -> null
                            },
                        )
                    }
                }

                stickyHeader(key = BALANCE_HEADER_KEY) {
                    if (reordering) {
                        BalanceReorderHint(dropping = reorderState.isDragging)
                    } else {
                        BalanceFilters(
                            sortMenu = BalanceSortMenu(
                                sort = Select(uiState.sortType, uiState.sortTypes),
                                manualAvailable = uiState.manualSortAvailable,
                            ),
                            displayDiffOptionType = uiState.displayDiffOptionType,
                            displayPricePeriod = uiState.displayPricePeriod,
                            isWatchAccount = accountViewItem.isWatchAccount,
                            onSelectSortType = {
                                if (it == BalanceSortType.Manual) selectSortType(it) else viewModel.setSortType(it)
                            },
                            onDisplayPricePeriod = viewModel::setDisplayPricePeriod,
                            onSettingsClick = {
                                navigation.slideFromBottom(DisplayOptionsPage())
                            },
                        )
                    }
                }

                // Items above the assets stay and only go empty in the mode: an index shift would make
                // animateItem slide every asset in from the bottom edge.
                item {
                    if (!reordering) when (uiState.headerNote) {
                        HeaderNote.None -> Unit
                        HeaderNote.NonStandardAccount -> {
                            NoteError(
                                modifier = Modifier.padding(
                                    start = 16.dp,
                                    end = 16.dp,
                                    top = 12.dp,
                                    bottom = 24.dp
                                ),
                                text = stringResource(Res.string.AccountRecovery_MigrationRequired),
                                onClick = {
                                    navigation.openFaq(FaqTopic.MigrationRequired)
                                }
                            )
                        }

                        HeaderNote.NonRecommendedAccount -> {
                            NoteWarning(
                                modifier = Modifier.padding(
                                    start = 16.dp,
                                    end = 16.dp,
                                    top = 12.dp,
                                    bottom = 24.dp
                                ),
                                text = stringResource(Res.string.AccountRecovery_MigrationRecommended),
                                onClick = {
                                    navigation.openFaq(FaqTopic.MigrationRecommended)
                                },
                                onClose = {
                                    viewModel.onCloseHeaderNote(HeaderNote.NonRecommendedAccount)
                                }
                            )
                        }
                    }
                }

                uiState.saplingPauseWarning?.let { warning ->
                    item {
                        val isLocked by platformActions.appLocked.collectAsStateWithLifecycle()
                        if (!reordering) SaplingPauseBanner(
                            warning = warning,
                            isLocked = isLocked,
                            modifier = Modifier.padding(vertical = 22.dp, horizontal = 16.dp),
                        )
                    }
                }

                uiState.emergencyTransferBanner?.let { banner ->
                    item {
                        if (!reordering) EmergencyTransferBannerRow(
                            banner = banner,
                            modifier = Modifier.padding(vertical = 22.dp, horizontal = 16.dp),
                            onClick = {
                                val input = EmergencyReportInput(banner.destinationAccountId, banner.transferId)
                                navigation.slideFromRight(EmergencyReportPage(input))
                            }
                        )
                    }
                }

                if (uiState.pendingSwapCount > 0 && swapSupported) {
                    item {
                        if (!reordering) PendingSwapBanner(
                            count = uiState.pendingSwapCount,
                            modifier = Modifier.padding(vertical = 22.dp, horizontal = 16.dp),
                            onClick = {
                                val swapId = uiState.singlePendingSwapId.takeIf { uiState.pendingSwapCount == 1 }
                                navigation.openOrNotifyUnsupported(pages.multiSwapExchanges(swapId), hud)
                            }
                        )
                    }
                }

                if (balanceViewItems.isEmpty()) {
                    item {
                        NoCoinsBlock()
                    }
                } else {
                    wallets(
                        items = balanceViewItems,
                        key = {
                            it.wallet.token.tokenQuery.id
                        }
                    ) { item ->
                        if (reordering) {
                            BalanceReorderItem(item, reorderState)
                        } else {
                            BalanceCardSwipable(
                                viewItem = item,
                                revealed = revealedCardId == item.wallet.hashCode(),
                                onReveal = { walletHashCode ->
                                    if (revealedCardId != walletHashCode) {
                                        revealedCardId = walletHashCode
                                    }
                                },
                                onConceal = {
                                    revealedCardId = null
                                },
                                actions = BalanceCardActions(
                                    onClick = {
                                        if (item.notSupportedOnPlatform) {
                                            hud.showNotSupportedOnPlatform()
                                        } else {
                                            onItemClick(item)
                                        }
                                    },
                                    onBalanceClick = {
                                        hud.vibrate()
                                        onBalanceClick(item)
                                    },
                                    onClickSyncError = {
                                        onClickSyncError.invoke(item)
                                    },
                                    onDisable = {
                                        onDisable.invoke(item)
                                        revealedCardId = null
                                    },
                                    onExcludedBadgeClick = viewModel::onExcludedBadgeClick,
                                ),
                            )
                        }
                    }
                    val renewalState = renewalViewModel.uiState
                    if (renewalState.domains.isNotEmpty() && !reordering) {
                        item(key = "domain_renewal") {
                            NftDomainRenewalBanner(
                                count = renewalState.domains.size,
                                renewUntil = remember { renewUntilText() },
                                hidden = renewalState.hidden,
                                onClick = { navigation.slideFromRight(NftDomainRenewPage()) },
                                modifier = Modifier.padding(top = 16.dp),
                            )
                        }
                    }
                    if (!reordering) item(key = "nft_collections") {
                        val openAll = { navigation.slideFromRight(NftCollectionPage(NftCollectionSource.AllWallets)) }
                        NftCollectionsSection(
                            title = {
                                NftSectionTitle(
                                    title = stringResource(Res.string.nft_collections),
                                    hidden = nftViewModel.uiState.hidden,
                                    onClick = openAll,
                                    gapAbove = 20.dp,
                                    trailingCount = nftViewModel.uiState.totalCount,
                                )
                            },
                            items = nftViewModel.uiState.items,
                            hidden = nftViewModel.uiState.hidden,
                            onItemClick = {
                                navigation.slideFromRight(NftPreviewPage(it, NftCollectionSource.AllWallets))
                            },
                            onShowAll = openAll,
                            allCollectionsHidden = nftViewModel.uiState.allCollectionsHidden,
                            onManage = { navigation.slideFromRight(NftManagePage(NftCollectionSource.AllWallets)) },
                            modifier = Modifier.padding(bottom = 16.dp),
                        )
                    }
                }
                val nftState = nftViewModel.uiState
                if (!reordering) {
                    nftGramHints(
                        state = gramViewModel.uiState,
                        gridShown = balanceViewItems.isNotEmpty() &&
                            (nftState.items.isNotEmpty() || nftState.allCollectionsHidden),
                        onInfo = openNftGramInfo,
                        onAdd = gramViewModel::add,
                        onAddDefault = gramViewModel::addDefault,
                        onDismiss = gramViewModel::dismiss,
                    )
                }
            }
        }
    }
    if (gramViewModel.uiState.openCoinManager) {
        navigation.slideFromRight(ManageWalletsPage())
        gramViewModel.onCoinManagerOpened()
    }
    uiState.openSend?.let { openSend ->
        navigation.openOrNotifyUnsupported(pages.sendTokenSelect(openSend), hud)
        viewModel.onSendOpened()
    }
    uiState.openRestoreFromQr?.let { restore ->
        navigation.slideFromRight(
            RestoreAccountPage(
                ManageAccountsModule.Input(
                    popOffOnSuccess = mainPage,
                    popOffInclusive = false,
                    prefillWords = restore.words,
                    prefillPassphrase = restore.passphrase,
                    prefillMoneroHeight = restore.moneroHeight,
                    prefillMnemonicLanguageName = restore.language?.name,
                    prefillScheme = restore.scheme
                )
            )
        )
        viewModel.onRestoreFromQrOpened()
    }
    uiState.openShamirRestore?.let { prefill ->
        navigation.slideFromRight(RestoreShamirPage(RestoreShamirPage.Input(mainPage, false, prefill)))
        viewModel.onRestoreFromQrOpened()
    }
    uiState.openOfflineBroadcast?.let { input ->
        navigation.openOrNotifyUnsupported(pages.offlineBroadcast(input), hud)
        viewModel.onOfflineBroadcastOpened()
    }
}

/** The control stays visible where the platform lacks [operation]; it only says so. */
internal fun HSNavigation.openIfSupported(
    operationSupport: PlatformOperationSupport,
    operation: PlatformOperation,
    hud: HudMessenger,
    page: () -> HSPage?,
) = runIfSupported(operationSupport, operation, hud) { openOrNotifyUnsupported(page(), hud) }

/** Platform support comes first: an unavailable swap must not ask for a backup. */
internal fun HSNavigation.openSwap(
    operationSupport: PlatformOperationSupport,
    backupState: BackupRequirementState?,
    hud: HudMessenger,
    swapPage: () -> HSPage?,
) = runIfSupported(operationSupport, PlatformOperation.Swap, hud) {
    openIfBackedUp(backupState, Res.string.balance_swap_backup_required_description) {
        openOrNotifyUnsupported(swapPage(), hud)
    }
}

private fun runIfSupported(
    operationSupport: PlatformOperationSupport,
    operation: PlatformOperation,
    hud: HudMessenger,
    action: () -> Unit,
) {
    if (operationSupport.supports(operation)) {
        action()
    } else {
        hud.showNotSupportedOnPlatform()
    }
}

private fun HSNavigation.openIfBackedUp(
    state: BackupRequirementState?,
    backupText: StringResource,
    open: () -> Unit,
) {
    when (state) {
        BackupRequirementState.Allowed -> open()
        is BackupRequirementState.BackupRequired -> showBackupRequiredDialog(
            state.account,
            Translator.getString(backupText, state.account.name)
        )

        null -> Unit
    }
}

@Composable
private fun NoCoinsBlock() {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        VSpacer(height = 100.dp)
        Box(
            modifier = Modifier
                .size(100.dp)
                .background(
                    color = ComposeAppTheme.colors.surfacePlaceholder,
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                modifier = Modifier.size(48.dp),
                painter = painterResource(Res.drawable.ic_empty_wallet),
                contentDescription = null,
                tint = ComposeAppTheme.colors.iconSecondary
            )
        }
        VSpacer(32.dp)
        subhead2_grey(
            modifier = Modifier.padding(horizontal = 16.dp),
            text = stringResource(Res.string.Balance_NoCoinsAlert),
            textAlign = TextAlign.Center,
            overflow = TextOverflow.Ellipsis,
        )
        VSpacer(height = 32.dp)
    }
}

@Composable
private fun PendingSwapBanner(
    count: Int,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    BorderedArrowBanner(
        text = if (count == 1) {
            stringResource(Res.string.multi_swap_unfinished)
        } else {
            stringResource(Res.string.multi_swap_unfinished_plural).format(count)
        },
        onClick = onClick,
        modifier = modifier,
    )
}

@Composable
internal fun EmergencyTransferBannerRow(
    banner: EmergencyTransferBanner,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val text = when (banner.status) {
        EmergencyTransferBanner.Status.Confirming ->
            stringResource(Res.string.emergency_transfer_banner_confirming, banner.assetCount)
        EmergencyTransferBanner.Status.NotTransferred ->
            stringResource(Res.string.emergency_transfer_banner_left, banner.assetCount)
    }
    BorderedArrowBanner(text = text, onClick = onClick, modifier = modifier)
}

@Preview
@Composable
private fun EmergencyTransferBannerRowPreview() {
    ComposeAppTheme {
        Column(Modifier.background(ComposeAppTheme.colors.backgroundBase)) {
            EmergencyTransferBanner.Status.entries.forEach { status ->
                EmergencyTransferBannerRow(
                    banner = EmergencyTransferBanner("destination", "transfer", status, assetCount = 3),
                    onClick = {},
                    modifier = Modifier.padding(vertical = 22.dp, horizontal = 16.dp),
                )
            }
        }
    }
}

fun <T> LazyListScope.wallets(
    items: List<T>,
    key: ((item: T) -> Any)? = null,
    itemContent: @Composable (LazyItemScope.(item: T) -> Unit),
) {
    items(items = items, key = key, itemContent = itemContent)
}
