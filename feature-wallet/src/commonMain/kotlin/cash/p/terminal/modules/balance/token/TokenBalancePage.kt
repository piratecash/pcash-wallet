package cash.p.terminal.modules.balance.token

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import cash.p.terminal.core.getKoinInstance
import cash.p.terminal.core.nft.NftCollectionsRepository
import cash.p.terminal.core.usecase.GetRestoreHeightForWalletUseCase
import cash.p.terminal.feature.wallet.SecretActionAuthorizer
import cash.p.terminal.feature.wallet.WalletPlatformPages
import cash.p.terminal.feature.wallet.rescanConfirmation
import cash.p.terminal.featureStacking.ui.staking.StackingPage
import cash.p.terminal.featureStacking.ui.staking.StackingType
import cash.p.terminal.modules.balance.token.TokenBalanceModule.HistoryRescanRowState
import cash.p.terminal.modules.balance.token.TokenBalanceModule.HistoryRescanUiState
import cash.p.terminal.modules.balance.token.addresspoisoning.AddressPoisoningViewModel
import cash.p.terminal.modules.balance.token.addresspoisoning.AddressPoisoningViewScreen
import cash.p.terminal.modules.balance.token.creationblock.CreationBlockScreen
import cash.p.terminal.modules.balance.token.creationblock.CreationBlockViewModel
import cash.p.terminal.modules.signmessage.SignMessagePage
import cash.p.terminal.modules.nft.NftCollectionPage
import cash.p.terminal.modules.nft.NftCollectionSource
import cash.p.terminal.modules.nft.NftCollectionsViewModel
import cash.p.terminal.modules.nft.NftPreviewPage
import cash.p.terminal.modules.nft.NftSectionTitle
import cash.p.terminal.modules.nft.manage.NftManagePage
import cash.p.terminal.modules.nft.ui.NftCollectionsSection
import cash.p.terminal.modules.offline.OfflineModeToggleViewModel
import cash.p.terminal.modules.transactions.TransactionsViewModel
import cash.p.terminal.navigation.DesktopPresentation
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.PageResumeEffect
import cash.p.terminal.navigation.navigateUpFrom
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.core.rememberPremiumToggle
import cash.p.terminal.navigation.viewModelStoreOwnerForPage
import cash.p.terminal.ui.compose.BalanceHideOnFlipHandling
import cash.p.terminal.resources.Button_Cancel
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.birthday_height_rescan
import cash.p.terminal.resources.birthday_height_rescan_confirm_text
import cash.p.terminal.resources.birthday_height_rescan_confirm_title
import cash.p.terminal.resources.nft_collection
import cash.p.terminal.resources.rescan_confirm_title
import cash.p.terminal.resources.rescan_history_confirm_text
import cash.p.terminal.resources.rescan_history_updated
import cash.p.terminal.ui_compose.components.rememberHudMessenger
import cash.p.terminal.ui_compose.components.showNotSupportedOnPlatform
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.isPirateCash
import io.horizontalsystems.core.Translator
import io.horizontalsystems.core.entities.BlockchainType
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

class TokenBalancePage(val input: Wallet) : HSPage(requiresUnlockedWallet = true) {

    private val nftSource = NftCollectionSource.SingleWallet(input)

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val transactionsViewModel: TransactionsViewModel = koinViewModel(
            viewModelStoreOwner = navigation.viewModelStoreOwnerForPage(koinInject<WalletPlatformPages>().mainPage)
        )

        val viewModel: TokenBalanceViewModel = koinViewModel { parametersOf(input) }
        val offlineModeToggleViewModel: OfflineModeToggleViewModel =
            koinViewModel { parametersOf(input) }
        val nftViewModel: NftCollectionsViewModel? =
            if (koinInject<NftCollectionsRepository>().supportsSection(input)) {
                koinViewModel { parametersOf(nftSource) }
            } else {
                null
            }
        val secretActionAuthorizer: SecretActionAuthorizer = koinInject()
        val hud = rememberHudMessenger()
        val showAllTransactions = secretActionAuthorizer.rememberHiddenTransactionsAuthorization(navigation) {
            viewModel.showAllTransactions(true)
        }
        val showAllThenCalendar = secretActionAuthorizer.rememberHiddenTransactionsAuthorization(navigation) {
            viewModel.showAllTransactions(true)
            viewModel.onCalendarClick()
        }
        val showAllThenSearch = secretActionAuthorizer.rememberHiddenTransactionsAuthorization(navigation) {
            viewModel.showAllTransactions(true)
            viewModel.onSearchClick()
        }

        OfflineModeErrorEffect(offlineModeToggleViewModel)
        HistoryRescanCompletedEffect(viewModel.uiState.historyRescan, viewModel::onRescanResultShown)

        ResumeEffects(viewModel, transactionsViewModel, nftViewModel, navigation)

        BalanceHideOnFlipHandling()
        viewModel.refreshTransactionDisplaySettings()
        transactionsViewModel.refreshTransactionDisplaySettings()
        TokenBalanceScreen(
            viewModel = viewModel,
            transactionsViewModel = transactionsViewModel,
            navigation = navigation,
            onStackingClicked = {
                navigation.slideFromRight(
                    StackingPage(if (input.isPirateCash()) StackingType.PCASH else StackingType.COSANTA)
                )
            },
            onShowAllTransactionsClicked = showAllTransactions,
            onClickSubtitle = {
                viewModel.toggleTotalType()
                hud.vibrate()
            },
            onRefresh = {
                viewModel.refresh()
                nftViewModel?.refresh()
            },
            refreshing = viewModel.refreshing,
            onSettingsClick = { navigation.slideFromRight(AssetSettingsPage(input)) },
            onGoOnline = offlineModeToggleViewModel::goOnline,
            onHiddenCalendarClick = showAllThenCalendar,
            onHiddenSearchClick = showAllThenSearch,
            nftSection = nftViewModel?.let { { NftSection(it, navigation) } },
        )
    }

    @Composable
    private fun NftSection(viewModel: NftCollectionsViewModel, navigation: HSNavigation) {
        val state = viewModel.uiState
        val openAll = { navigation.slideFromRight(NftCollectionPage(nftSource)) }
        NftCollectionsSection(
            title = {
                NftSectionTitle(
                    title = stringResource(Res.string.nft_collection),
                    hidden = state.hidden,
                    onClick = openAll,
                    badgeCount = state.totalCount,
                )
            },
            items = state.items,
            hidden = state.hidden,
            onItemClick = { navigation.slideFromRight(NftPreviewPage(it, nftSource)) },
            onShowAll = openAll,
            allCollectionsHidden = state.allCollectionsHidden,
            onManage = { navigation.slideFromRight(NftManagePage(nftSource)) },
        )
    }

    @Composable
    private fun ResumeEffects(
        viewModel: TokenBalanceViewModel,
        transactionsViewModel: TransactionsViewModel,
        nftViewModel: NftCollectionsViewModel?,
        navigation: HSNavigation,
    ) {
        PageResumeEffect(
            onResume = {
                viewModel.startStatusChecker()
                viewModel.onResume()
                viewModel.refreshTransactionDisplaySettings()
                transactionsViewModel.refreshTransactionDisplaySettings()
                nftViewModel?.onResume()
            },
            onPause = {
                viewModel.stopStatusChecker()
                // No need to hide transactions when the user goes to the next screen, but hide
                // them when they go to background on back.
                val skipHideTransactions =
                    navigation.backStack.contains(this) && navigation.lastOrNull() !== this
                if (!skipHideTransactions) {
                    viewModel.showAllTransactions(false)
                }
            }
        )
    }
}

class AssetSettingsPage(val wallet: Wallet) : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel: TokenBalanceViewModel = koinViewModel(
            viewModelStoreOwner = navigation.viewModelStoreOwnerForPage(TokenBalancePage::class)
        ) { parametersOf(wallet) }
        val offlineModeToggleViewModel: OfflineModeToggleViewModel = koinViewModel(
            viewModelStoreOwner = navigation.viewModelStoreOwnerForPage(TokenBalancePage::class)
        ) { parametersOf(wallet) }
        OfflineModeErrorEffect(offlineModeToggleViewModel)
        val setAmlCheckEnabled = navigation.rememberPremiumToggle(viewModel::setAmlCheckEnabled)

        // Zcash created-in-app wallets have no history before their creation checkpoint, so
        // editing the birthday height is meaningful only for restored and hardware (existing) wallets.
        val creationBlockVisible = wallet.token.blockchainType == BlockchainType.Monero ||
            (wallet.token.blockchainType == BlockchainType.Zcash &&
                (wallet.account.origin == AccountOrigin.Restored || wallet.account.isHardwareWalletAccount))
        val signMessageVisible = wallet.token.blockchainType == BlockchainType.Bitcoin && !wallet.account.isWatchAccount
        val getRestoreHeight = remember { getKoinInstance<GetRestoreHeightForWalletUseCase>() }
        // The height editor may be a window over this page: re-read the height each time the page resumes.
        var resumes by remember { mutableIntStateOf(0) }
        PageResumeEffect(onResume = { resumes++ }, onPause = {})
        val currentHeightText by produceState<String?>(null, wallet, creationBlockVisible, resumes) {
            value = if (creationBlockVisible) getRestoreHeight(wallet)?.toString() else null
        }
        AssetSettingsScreen(
            uiState = AssetSettingsUiState(
                coinCode = wallet.coin.code,
                includedInTotalBalance = !viewModel.uiState.excludedFromTotal,
                amlCheckEnabled = viewModel.uiState.amlCheckEnabled,
                pricePeriod = viewModel.uiState.displayDiffPricePeriod,
                displayDiffOptionType = viewModel.uiState.displayDiffOptionType,
                isRoundingAmount = viewModel.uiState.isRoundingAmount,
                transactionFiltersEnabled = viewModel.uiState.transactionFiltersEnabled,
                offlineUiState = offlineModeToggleViewModel.uiState,
                creationBlockVisible = creationBlockVisible,
                currentHeightText = currentHeightText,
                includeInTotalEnabled = viewModel.uiState.isWalletActive,
            ),
            callbacks = rememberAssetSettingsCallbacks(
                viewModel = viewModel,
                offlineModeToggleViewModel = offlineModeToggleViewModel,
                navigation = navigation,
                setAmlCheckEnabled = setAmlCheckEnabled,
                signMessageVisible = signMessageVisible,
            ),
            navigation = navigation,
            addressSearchRow = viewModel.addressSearchUiState?.takeIf { creationBlockVisible }?.let { state ->
                {
                    ZcashAddressSearchRow(
                        uiState = state,
                        onMoreChange = viewModel::onAddressSearchMoreChange,
                        onStart = viewModel::startAddressSearch,
                        onCheckAllAgain = viewModel::checkAllAddressesAgain,
                        onStop = viewModel::stopAddressSearch,
                    )
                }
            },
            historyRescanSection = viewModel.uiState.historyRescan?.let { state ->
                { HistoryRescanRow(state.row, navigation, viewModel::startHistoryRescan) }
            },
        )
    }

    private fun rememberAssetSettingsCallbacks(
        viewModel: TokenBalanceViewModel,
        offlineModeToggleViewModel: OfflineModeToggleViewModel,
        navigation: HSNavigation,
        setAmlCheckEnabled: (Boolean) -> Unit,
        signMessageVisible: Boolean,
    ) = AssetSettingsCallbacks(
        onIncludedInTotalBalanceChange = viewModel::setIncludedInTotalBalance,
        onAmlCheckChange = setAmlCheckEnabled,
        onPricePeriodChange = viewModel::setDisplayPricePeriod,
        onDisplayDiffOptionTypeChange = viewModel::setDisplayDiffOptionType,
        onRoundingAmountChange = viewModel::setRoundingAmount,
        onAddressPoisoningViewClick = { navigation.slideFromRight(AddressPoisoningViewPage(wallet)) },
        onTransactionFiltersChange = viewModel::setTransactionFiltersEnabled,
        onConfirmOffline = offlineModeToggleViewModel::confirmOffline,
        onGoOnline = offlineModeToggleViewModel::goOnline,
        onOfflineSheetDismiss = offlineModeToggleViewModel::sheetClosed,
        onBack = navigation::navigateUpSafely,
        onCreationBlockClick = { navigation.slideFromRight(CreationBlockPage(wallet)) },
        onSignMessageClick = { navigation.slideFromRight(SignMessagePage(wallet)) }
            .takeIf { signMessageVisible },
    )

    @Composable
    private fun HistoryRescanRow(row: HistoryRescanRowState, navigation: HSNavigation, onStart: () -> Unit) {
        val blockchainName = wallet.token.blockchain.name
        var started by remember { mutableStateOf(false) }
        LaunchedEffect(started) {
            if (started) navigation.navigateUpFrom(this@AssetSettingsPage)
        }
        HistoryRescanSection(
            row = row,
            blockchainName = blockchainName,
            onClick = rescanConfirmation(
                title = stringResource(Res.string.rescan_confirm_title),
                warningText = stringResource(Res.string.rescan_history_confirm_text, blockchainName),
                navigation = navigation,
                onConfirm = {
                    onStart()
                    started = true
                },
            ),
        )
    }
}

// The transition is started from both the balance banner and the settings switch, and both pages
// share the view model; the error is cleared on show, so it appears once even while both are composed.
@Composable
internal fun OfflineModeErrorEffect(viewModel: OfflineModeToggleViewModel) {
    val hud = rememberHudMessenger()
    LaunchedEffect(viewModel.uiState.error) {
        viewModel.uiState.error?.let {
            hud.showError(it)
            viewModel.errorShown()
        }
    }
}

@Composable
internal fun HistoryRescanCompletedEffect(state: HistoryRescanUiState?, onShow: () -> Unit) {
    val hud = rememberHudMessenger()
    val currentOnShow by rememberUpdatedState(onShow)
    val completed = state?.completed == true
    LaunchedEffect(completed) {
        if (completed) {
            hud.showSuccess(Translator.getString(Res.string.rescan_history_updated))
            currentOnShow()
        }
    }
}

class CreationBlockPage(val wallet: Wallet) : HSPage(
    desktopPresentation = DesktopPresentation.Window(closeOnClickOutside = false),
) {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val creationBlockViewModel: CreationBlockViewModel = koinViewModel { parametersOf(wallet) }
        val platformPages = koinInject<WalletPlatformPages>()
        val hud = rememberHudMessenger()
        val title = stringResource(Res.string.birthday_height_rescan_confirm_title)
        val warning = stringResource(Res.string.birthday_height_rescan_confirm_text)
        val confirmTitle = stringResource(Res.string.birthday_height_rescan)
        val cancelTitle = stringResource(Res.string.Button_Cancel)
        CreationBlockScreen(
            uiState = creationBlockViewModel.uiState,
            onHeightChange = creationBlockViewModel::onHeightChange,
            onDatePick = creationBlockViewModel::onDatePicked,
            onRescanClick = {
                val confirmation = platformPages.confirmation(
                    title = title,
                    warningText = warning,
                    actionButtonTitle = confirmTitle,
                    transparentButtonTitle = cancelTitle,
                    onConfirm = creationBlockViewModel::onRescanConfirmed,
                )
                confirmation?.let(navigation::slideFromBottom) ?: hud.showNotSupportedOnPlatform()
            },
            onClose = navigation::navigateUpSafely,
            onRescanStart = navigation::navigateUp,
        )
    }
}

class AddressPoisoningViewPage(val wallet: Wallet) : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val addressPoisoningViewModel: AddressPoisoningViewModel = koinViewModel {
            parametersOf(wallet.coin.uid, wallet.isPirateCash(), wallet.token.blockchainType)
        }
        AddressPoisoningViewScreen(
            uiState = addressPoisoningViewModel.uiState,
            onSelect = addressPoisoningViewModel::onSelect,
            onToggleSmartMiddle = addressPoisoningViewModel::onToggleSmartMiddle,
            onClose = navigation::navigateUpSafely,
        )
    }
}
