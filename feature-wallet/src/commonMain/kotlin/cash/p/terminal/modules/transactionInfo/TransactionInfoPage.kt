package cash.p.terminal.modules.transactionInfo

import cash.p.terminal.modules.multiswap.PriceImpactField
import cash.p.terminal.modules.multiswap.ui.SwapProviderField
import cash.p.terminal.modules.multiswap.PriceImpactService
import cash.p.terminal.modules.multiswap.SwapInfoRow
import cash.p.terminal.modules.multiswap.support.SwapProviderSupport
import cash.p.terminal.modules.multiswap.support.SwapProviderSupportRow
import cash.p.terminal.modules.transactions.TransactionStatus
import cash.p.terminal.modules.offline.OperationAvailability
import androidx.navigation3.runtime.NavBackStack
import androidx.compose.ui.tooling.preview.Preview
import cash.p.terminal.navigation.rememberResultLauncher
import cash.p.terminal.navigation.slideFromBottom
import io.horizontalsystems.core.Translator
import org.koin.core.parameter.parametersOf
import cash.p.terminal.ui_compose.components.showNotSupportedOnPlatform
import cash.p.terminal.ui_compose.components.rememberHudMessenger
import cash.p.terminal.feature.wallet.AppRestarter
import cash.p.terminal.feature.wallet.WalletPlatformPages
import cash.p.terminal.feature.wallet.rescanConfirmation
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import cash.p.terminal.core.TransactionDeliveryInfo
import cash.p.terminal.core.managers.AmlStatusManager
import cash.p.terminal.modules.settings.addresschecker.AddressCheckPage
import cash.p.terminal.modules.transactions.AmlCheckInfoBottomSheet
import cash.p.terminal.modules.transactions.AmlStatus
import cash.p.terminal.modules.transactions.TransactionsViewModel
import cash.p.terminal.modules.premium.settings.PremiumSettingsPage
import cash.p.terminal.modules.coin.CoinPage
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.navigation.viewModelStoreOwnerForPage
import cash.p.terminal.modules.swapprogress.UnstoppableSwapProgressPage
import cash.p.terminal.modules.syncerror.rememberSupportMailAction
import cash.p.terminal.resources.Button_Close
import cash.p.terminal.resources.ic_arrow_swap3_20
import cash.p.terminal.resources.ic_support_24
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ic_close_24
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.ui.compose.components.DescriptionCell
import cash.p.terminal.ui.compose.components.MoneroConfirmationHintCell
import cash.p.terminal.ui.compose.components.PriceWithToggleCell
import cash.p.terminal.ui.compose.components.SectionTitleCell
import cash.p.terminal.ui.compose.components.TransactionAmountCell
import cash.p.terminal.ui.compose.components.TransactionInfoAddressCell
import cash.p.terminal.ui.compose.components.TransactionInfoAwaitingSwapResultCell
import cash.p.terminal.ui.compose.components.TransactionInfoMemoCell
import cash.p.terminal.ui.compose.components.TransactionInfoBeamCancelCell
import cash.p.terminal.ui.compose.components.TransactionInfoBtcLockCell
import cash.p.terminal.ui.compose.components.TransactionInfoContactCell
import cash.p.terminal.ui.compose.components.TransactionInfoDoubleSpendCell
import cash.p.terminal.ui.compose.components.TransactionInfoExplorerCell
import cash.p.terminal.ui.compose.components.TransactionInfoInputsCell
import cash.p.terminal.ui.compose.components.TransactionInfoLinkCell
import cash.p.terminal.ui.compose.components.TransactionInfoOfflineStatusCell
import cash.p.terminal.ui.compose.components.TransactionInfoRebroadcastCell
import cash.p.terminal.ui.compose.components.TransactionInfoAmlCheckCell
import cash.p.terminal.ui.compose.components.TransactionInfoSentToSelfCell
import cash.p.terminal.ui.compose.components.TransactionInfoSpeedUpCell
import cash.p.terminal.ui.compose.components.TransactionInfoStatusCell
import cash.p.terminal.ui.compose.components.TransactionInfoTransactionHashCell
import cash.p.terminal.ui.compose.components.TransactionNftAmountCell
import cash.p.terminal.modules.transactions.poison_status.AddressPoisoningInfoDialog
import cash.p.terminal.modules.transactions.poison_status.SmartMiddleInfoSheet
import cash.p.terminal.ui.compose.components.PoisonWarningCell
import cash.p.terminal.ui.compose.components.WarningMessageCell
import cash.p.terminal.ui.compose.BalanceHideOnFlipHandling
import cash.p.terminal.ui_compose.CoinFragmentInput
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.CellSpinner
import cash.p.terminal.ui_compose.components.CellUniversalLawrenceSection
import cash.p.terminal.ui_compose.components.ConnectionStatusView
import cash.p.terminal.ui_compose.components.HsSettingCell
import cash.p.terminal.ui_compose.components.MenuItem
import cash.p.terminal.ui_compose.components.SnackbarDuration
import cash.p.terminal.ui_compose.components.TitleAndValueCell
import cash.p.terminal.ui_compose.components.TitleAndValueClickableCell
import cash.p.terminal.ui_compose.components.TitleAndValueColoredCell
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.resources.Button_Confirm
import cash.p.terminal.resources.Swap_MinimumReceived
import cash.p.terminal.resources.TransactionInfo_Title
import cash.p.terminal.resources.beam_cancel_confirmation
import cash.p.terminal.resources.beam_cancel_transaction
import cash.p.terminal.resources.ic_rescan_24
import cash.p.terminal.resources.ic_share_20
import cash.p.terminal.resources.rescan_confirm_title
import cash.p.terminal.resources.rescan_in_progress
import cash.p.terminal.resources.rescan_offline
import cash.p.terminal.resources.rescan_transaction
import cash.p.terminal.resources.rescan_transaction_awaiting_confirmation
import cash.p.terminal.resources.rescan_transaction_confirm_text
import cash.p.terminal.resources.rescan_transaction_failed
import cash.p.terminal.resources.rescan_transaction_in_progress_description
import cash.p.terminal.resources.rescan_transaction_unchanged
import cash.p.terminal.resources.rescan_transaction_updated
import cash.p.terminal.resources.swap_fixed_rate_delayed_notice
import cash.p.terminal.resources.transaction_delivery_send_offline
import java.math.BigDecimal

class TransactionInfoPage : HSPage(requiresUnlockedWallet = true) {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val transactionsViewModel: TransactionsViewModel = koinViewModel(
            viewModelStoreOwner = navigation.viewModelStoreOwnerForPage(koinInject<WalletPlatformPages>().mainPage)
        )

        val viewItem = transactionsViewModel.tmpItemToShow
        val appRestarter = koinInject<AppRestarter>()
        if (viewItem == null) {
            if (!navigation.removeLastUntil(TransactionInfoPage::class, true)) appRestarter.restart()
            return
        }

        val viewModel = koinViewModel<TransactionInfoViewModel> { parametersOf(viewItem) }

        BalanceHideOnFlipHandling()

        val hud = rememberHudMessenger()
        LaunchedEffect(viewModel.beamCancelMessage) {
            viewModel.beamCancelMessage?.let {
                hud.showError(Translator.getString(it))
                viewModel.onBeamCancelMessageShown()
            }
        }
        TransactionRescanResultEffect(viewModel.rescanResult, viewModel::onRescanResultShown)
        LoadDetailsFailedEffect(viewModel.detailsFailed, viewModel::onDetailsFailedShown)
        LaunchedEffect(viewModel.deliveryMessage) {
            viewModel.deliveryMessage?.let {
                hud.show(it)
                viewModel.onDeliveryMessageShown()
            }
        }

        val smartMiddleEnabled by viewModel.smartMiddleEnabled.collectAsStateWithLifecycle()

        TransactionInfoScreen(
            state = TransactionInfoScreenState(
                viewItems = viewModel.viewItems,
                hideSensitiveInfo = viewModel.balanceHidden,
                isPending = viewModel.isPending,
                transactionHash = viewModel.transactionRecord.transactionHash,
                rebroadcastInProgress = viewModel.rebroadcastInProgress,
                lastRebroadcast = viewModel.lastRebroadcast(),
                smartMiddleEnabled = smartMiddleEnabled,
                detailsLoading = viewModel.detailsLoading,
            ),
            actions = TransactionInfoScreenActions(
                onClose = navigation::navigateUpSafely,
                onDeletePendingTransaction = viewModel::deletePendingTransaction,
                onToggleBalanceVisibility = viewModel::toggleBalanceVisibility,
                getRawTransaction = viewModel::getRawTransaction,
                onBeamCancel = viewModel::cancelBeamTransaction,
                onRescan = viewModel::rescan,
                onRebroadcast = viewModel::rebroadcast,
                getDetailsServer = viewModel::detailsServer,
                onLoadDetails = viewModel::loadDetailsPublicly,
                onDeliverySheetShow = viewModel::onDeliverySheetShown,
                onDeliverySheetHide = viewModel::onDeliverySheetHidden,
            ),
            navigation = navigation,
        )
    }
}

@Composable
internal fun TransactionRescanResultEffect(result: TransactionRescanResult?, onShow: () -> Unit) {
    val hud = rememberHudMessenger()
    val currentOnShow by rememberUpdatedState(onShow)
    LaunchedEffect(result) {
        when (result) {
            TransactionRescanResult.Updated ->
                hud.showSuccess(Translator.getString(Res.string.rescan_transaction_updated))
            TransactionRescanResult.Unchanged ->
                hud.showMessage(
                    text = Translator.getString(Res.string.rescan_transaction_unchanged),
                    icon = null,
                    duration = SnackbarDuration.SHORT,
                )
            TransactionRescanResult.Failed ->
                hud.showError(Translator.getString(Res.string.rescan_transaction_failed))
            null -> return@LaunchedEffect
        }
        currentOnShow()
    }
}

/** The resend row lives among plain rows of a section, so its state comes by composition local. */
private class RebroadcastActions(val inProgress: Boolean, val onRebroadcast: () -> Unit)

private val LocalRebroadcastActions = staticCompositionLocalOf { RebroadcastActions(false) {} }

private class SmartMiddleActions(val enabled: Boolean, val onClick: (() -> Unit)?)

private val LocalSmartMiddleActions = staticCompositionLocalOf { SmartMiddleActions(false, null) }

private class TransactionInfoSheetState {
    var showAmlInfo by mutableStateOf(false)
    var amlAddressSelection by mutableStateOf<AmlAddressSelectionData?>(null)
    var showDelivery by mutableStateOf(false)
    var showSmartMiddleInfo by mutableStateOf(false)
}

private fun TransactionInfoViewModel.lastRebroadcast(): LastRebroadcast? {
    val outcome = lastRebroadcastOutcome ?: return null
    return lastRebroadcastAt?.let { LastRebroadcast(outcome, it) }
}

private data class TransactionInfoScreenState(
    val viewItems: List<List<TransactionInfoViewItem>>,
    val hideSensitiveInfo: Boolean,
    val isPending: Boolean,
    val transactionHash: String,
    val rebroadcastInProgress: Boolean,
    val lastRebroadcast: LastRebroadcast?,
    val smartMiddleEnabled: Boolean = false,
    val detailsLoading: Boolean = false,
)

private data class TransactionInfoScreenActions(
    val onClose: () -> Unit,
    val onDeletePendingTransaction: () -> Unit,
    val onToggleBalanceVisibility: () -> Unit,
    val getRawTransaction: () -> String?,
    val onBeamCancel: (String) -> Unit,
    val onRescan: () -> Unit,
    val onRebroadcast: () -> Unit,
    val getDetailsServer: () -> String,
    val onLoadDetails: (server: String) -> Unit,
    val onDeliverySheetShow: () -> Unit,
    val onDeliverySheetHide: () -> Unit,
)

@Composable
private fun TransactionInfoScreen(
    state: TransactionInfoScreenState,
    actions: TransactionInfoScreenActions,
    navigation: HSNavigation,
    amlStatusManager: AmlStatusManager = koinInject()
) {
    val sheetState = remember { TransactionInfoSheetState() }
    val delivery = state.viewItems.flatten().firstNotNullOfOrNull { (it as? TransactionInfoViewItem.Status)?.delivery }
    val onPendingStatusTap = rememberPendingStatusTap(
        isPending = state.isPending,
        onDeletePendingTransaction = actions.onDeletePendingTransaction,
        onNavigateUp = navigation::navigateUp,
    ) ?: delivery?.let { { sheetState.showDelivery = true } }

    TransactionInfoContent(
        state = state,
        actions = actions,
        navigation = navigation,
        onAmlInfoClick = { sheetState.showAmlInfo = true },
        onPendingStatusTap = onPendingStatusTap,
        onSmartMiddleClick = { sheetState.showSmartMiddleInfo = true },
        onAmlRiskClick = { addresses, status ->
            openAmlDetails(
                addresses = addresses,
                status = status,
                navigation = navigation,
                amlStatusManager = amlStatusManager,
                onMultipleAddresses = { sheetState.amlAddressSelection = it },
            )
        },
    )

    TransactionInfoSheets(
        state = state,
        actions = actions,
        navigation = navigation,
        delivery = delivery,
        sheetState = sheetState,
    )
}

@Composable
private fun TransactionInfoSheets(
    state: TransactionInfoScreenState,
    actions: TransactionInfoScreenActions,
    navigation: HSNavigation,
    delivery: TransactionDeliveryInfo?,
    sheetState: TransactionInfoSheetState,
) {
    if (sheetState.showSmartMiddleInfo) {
        SmartMiddleInfoSheet(onDismiss = { sheetState.showSmartMiddleInfo = false })
    }

    if (sheetState.showDelivery && delivery != null) {
        TransactionDeliverySheet(
            transactionHash = state.transactionHash,
            delivery = delivery,
            lastRebroadcast = state.lastRebroadcast,
            hideSensitiveInfo = state.hideSensitiveInfo,
            onShow = actions.onDeliverySheetShow,
            onHide = actions.onDeliverySheetHide,
            onDismiss = { sheetState.showDelivery = false },
        )
    }

    if (sheetState.showAmlInfo) {
        AmlCheckInfoBottomSheet(
            onPremiumSettingsClick = {
                sheetState.showAmlInfo = false
                navigation.slideFromRight(PremiumSettingsPage())
            },
            onLaterClick = { sheetState.showAmlInfo = false },
            onDismiss = { sheetState.showAmlInfo = false }
        )
    }

    sheetState.amlAddressSelection?.let { data ->
        AmlAddressSelectionBottomSheet(
            addresses = data.addresses,
            onAddressSelected = { address ->
                sheetState.amlAddressSelection = null
                navigation.slideFromRight(AddressCheckPage(AddressCheckPage.Input(address)))
            },
            onLaterClick = { sheetState.amlAddressSelection = null },
            onDismiss = { sheetState.amlAddressSelection = null }
        )
    }
}

@Composable
private fun TransactionInfoContent(
    state: TransactionInfoScreenState,
    actions: TransactionInfoScreenActions,
    navigation: HSNavigation,
    onAmlInfoClick: () -> Unit,
    onPendingStatusTap: (() -> Unit)?,
    onSmartMiddleClick: () -> Unit,
    onAmlRiskClick: (List<String>, AmlStatus) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.background(color = ComposeAppTheme.colors.backgroundBase)) {
        AppBar(
            title = stringResource(Res.string.TransactionInfo_Title),
            menuItems = listOf(
                MenuItem(
                    title = TranslatableString.ResString(Res.string.Button_Close),
                    icon = Res.drawable.ic_close_24,
                    onClick = actions.onClose
                )
            )
        )
        Box(modifier = Modifier.weight(1f)) {
            TransactionInfo(
                state = state,
                actions = actions,
                navigation = navigation,
                onAmlInfoClick = onAmlInfoClick,
                onPendingStatusTap = onPendingStatusTap,
                onSmartMiddleClick = onSmartMiddleClick,
                onAmlRiskClick = onAmlRiskClick,
            )
            ConnectionStatusView(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
            )
        }
    }
}

@Composable
private fun rememberPendingStatusTap(
    isPending: Boolean,
    onDeletePendingTransaction: () -> Unit,
    onNavigateUp: () -> Unit,
): (() -> Unit)? {
    var tapCount by remember { mutableIntStateOf(0) }
    var lastTapTime by remember { mutableLongStateOf(0L) }
    if (!isPending) return null

    return {
        val now = System.currentTimeMillis()
        if (now - lastTapTime > 2000) tapCount = 0
        lastTapTime = now
        tapCount++
        if (tapCount >= 5) {
            tapCount = 0
            onDeletePendingTransaction()
            onNavigateUp()
        }
    }
}

private fun openAmlDetails(
    addresses: List<String>,
    status: AmlStatus,
    navigation: HSNavigation,
    amlStatusManager: AmlStatusManager,
    onMultipleAddresses: (AmlAddressSelectionData) -> Unit,
) {
    if (addresses.size == 1) {
        navigation.slideFromRight(AddressCheckPage(AddressCheckPage.Input(addresses.first())))
    } else {
        onMultipleAddresses(
            AmlAddressSelectionData(
                addresses = addresses.map { address ->
                    address to (amlStatusManager.getAddressStatus(address) ?: status)
                }
            )
        )
    }
}

private data class AmlAddressSelectionData(
    val addresses: List<Pair<String, AmlStatus>>
)

@Composable
private fun TransactionInfo(
    state: TransactionInfoScreenState,
    actions: TransactionInfoScreenActions,
    navigation: HSNavigation,
    onAmlInfoClick: () -> Unit = {},
    onPendingStatusTap: (() -> Unit)? = null,
    onSmartMiddleClick: (() -> Unit)? = null,
    onAmlRiskClick: (List<String>, AmlStatus) -> Unit = { _, _ -> },
) {
    val hud = rememberHudMessenger()
    val onRescanClick = rescanConfirmation(
        title = stringResource(Res.string.rescan_confirm_title),
        warningText = stringResource(Res.string.rescan_transaction_confirm_text),
        navigation = navigation,
        onConfirm = actions.onRescan,
    )
    val loadDetailsLauncher = navigation.rememberResultLauncher<LoadDetailsPubliclySheet.Confirmed> {
        actions.onLoadDetails(it.server)
    }
    val rebroadcast = remember(state.rebroadcastInProgress, actions.onRebroadcast) {
        RebroadcastActions(state.rebroadcastInProgress, actions.onRebroadcast)
    }
    val smartMiddle = remember(state.smartMiddleEnabled, onSmartMiddleClick) {
        SmartMiddleActions(state.smartMiddleEnabled, onSmartMiddleClick)
    }
    CompositionLocalProvider(
        LocalRebroadcastActions provides rebroadcast,
        LocalSmartMiddleActions provides smartMiddle,
    ) {
        LazyColumn(
            modifier = Modifier.navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(top = 12.dp, bottom = 32.dp)
        ) {
            items(state.viewItems) { section ->
                // These two act on the ViewModel, so they are rendered here, where the screen actions are in scope.
                val beamCancel = section.firstNotNullOfOrNull { it as? TransactionInfoViewItem.BeamCancel }
                if (beamCancel != null) {
                    CellUniversalLawrenceSection {
                        BeamCancelCell(beamCancel, navigation, actions.onBeamCancel)
                    }
                    return@items
                }
                val missing = section.firstNotNullOfOrNull { it as? TransactionInfoViewItem.PrivateDetailsMissing }
                if (missing != null) {
                    PrivateDetailsMissingCard(missing, loading = state.detailsLoading) {
                        loadDetailsLauncher.slideFromBottom(LoadDetailsPubliclySheet(actions.getDetailsServer()))
                    }
                    return@items
                }
                TransactionInfoSection(
                    section = section,
                    navigation = navigation,
                    onSensitiveValueClick = {
                        hud.vibrate()
                        actions.onToggleBalanceVisibility()
                    },
                    getRawTransaction = actions.getRawTransaction,
                    hideSensitiveInfo = state.hideSensitiveInfo,
                    onAmlInfoClick = onAmlInfoClick,
                    onPendingStatusTap = onPendingStatusTap,
                    onAmlRiskClick = onAmlRiskClick,
                    onRescanClick = onRescanClick,
                )
            }
        }
    }
}

@Composable
private fun RescanCell(state: TransactionRescanState, onClick: () -> Unit) {
    val running = state == TransactionRescanState.Running
    HsSettingCell(
        title = if (running) Res.string.rescan_in_progress else Res.string.rescan_transaction,
        icon = Res.drawable.ic_rescan_24,
        onClick = onClick.takeIf { state == TransactionRescanState.Available },
        enabled = running || state == TransactionRescanState.Available,
        subtitle = when (state) {
            TransactionRescanState.Available -> null
            TransactionRescanState.Running -> Res.string.rescan_transaction_in_progress_description
            TransactionRescanState.AwaitingConfirmation -> Res.string.rescan_transaction_awaiting_confirmation
            TransactionRescanState.Offline -> Res.string.rescan_offline
        },
        trailing = { if (running) CellSpinner() },
    )
}

@Preview
@Composable
private fun RescanCellPreview() {
    ComposeAppTheme {
        CellUniversalLawrenceSection(
            TransactionRescanState.entries.map { state -> { RescanCell(state, onClick = {}) } }
        )
    }
}

@Composable
private fun SupportEmailCell(item: TransactionInfoViewItem.SupportEmail) {
    val sendSupportMail = rememberSupportMailAction()
    TransactionInfoLinkCell(
        title = item.title,
        iconResId = Res.drawable.ic_support_24,
        onClick = { sendSupportMail(item.email, item.body) },
    )
}

@Composable
private fun BeamCancelCell(
    viewItem: TransactionInfoViewItem.BeamCancel,
    navigation: HSNavigation,
    onBeamCancel: (String) -> Unit,
) {
    val title = stringResource(Res.string.beam_cancel_transaction)
    val warning = stringResource(Res.string.beam_cancel_confirmation)
    val confirmTitle = stringResource(Res.string.Button_Confirm)
    val closeTitle = stringResource(Res.string.Button_Close)

    val platformPages = koinInject<WalletPlatformPages>()
    val hud = rememberHudMessenger()

    TransactionInfoBeamCancelCell(
        availability = viewItem.availability,
        wallet = viewItem.wallet,
        onCancel = {
            val confirmation = platformPages.confirmation(
                title = title,
                warningText = warning,
                actionButtonTitle = confirmTitle,
                transparentButtonTitle = closeTitle,
                onConfirm = { onBeamCancel(viewItem.transactionHash) },
            )
            confirmation?.let(navigation::slideFromBottom) ?: hud.showNotSupportedOnPlatform()
        },
    )
}

@Composable
fun TransactionInfoSection(
    section: List<TransactionInfoViewItem>,
    navigation: HSNavigation,
    onSensitiveValueClick: () -> Unit,
    getRawTransaction: () -> String?,
    hideSensitiveInfo: Boolean,
    onAmlInfoClick: () -> Unit = {},
    onPendingStatusTap: (() -> Unit)? = null,
    onAmlRiskClick: (List<String>, AmlStatus) -> Unit = { _, _ -> },
    onRescanClick: () -> Unit = {},
) {
    val rebroadcast = LocalRebroadcastActions.current
    val smartMiddle = LocalSmartMiddleActions.current
    //items without background
    if (section.size == 1) {
        when (val item = section[0]) {
            is TransactionInfoViewItem.WarningMessage -> {
                WarningMessageCell(item.message)
                return
            }

            is TransactionInfoViewItem.PoisonWarning -> {
                var showPoisoningInfo by remember { mutableStateOf(false) }
                PoisonWarningCell(onInfoClick = { showPoisoningInfo = true })
                if (showPoisoningInfo) {
                    AddressPoisoningInfoDialog(onDismiss = { showPoisoningInfo = false })
                }
                return
            }

            is TransactionInfoViewItem.Description -> {
                DescriptionCell(text = item.text)
                return
            }

            is TransactionInfoViewItem.MoneroConfirmationHint -> {
                MoneroConfirmationHintCell(incoming = item.incoming, minutesLeft = item.minutesLeft)
                return
            }

            is TransactionInfoViewItem.Inputs -> {
                TransactionInfoInputsCell(
                    addresses = item.addresses,
                    blockchainType = item.blockchainType,
                    showCopyWarning = item.showCopyWarning,
                    hidden = hideSensitiveInfo,
                    smartMiddleEnabled = smartMiddle.enabled && !hideSensitiveInfo,
                    onSmartMiddleClick = smartMiddle.onClick?.takeIf { !hideSensitiveInfo },
                    onValueClick = onSensitiveValueClick.takeIf { hideSensitiveInfo },
                )
                return
            }

            else -> {
                //do nothing
            }
        }
    }

    CellUniversalLawrenceSection(
        buildList {
            for (viewItem in section) {
                when (viewItem) {
                    is TransactionInfoViewItem.Transaction -> {
                        add {
                            SectionTitleCell(
                                title = viewItem.leftValue,
                                value = viewItem.rightValue,
                                iconResId = viewItem.icon,
                                rawAddress = viewItem.rawAddress,
                                smartMiddleEnabled = smartMiddle.enabled && !hideSensitiveInfo,
                                onSmartMiddleClick = smartMiddle.onClick?.takeIf { !hideSensitiveInfo },
                                hidden = hideSensitiveInfo,
                            )
                        }
                    }

                    is TransactionInfoViewItem.Amount -> {
                        add {
                            TransactionAmountCell(
                                amountType = viewItem.amountType,
                                fiatAmount = viewItem.fiatValue,
                                coinAmount = viewItem.coinValue,
                                coinIconUrl = viewItem.coinIconUrl,
                                alternativeCoinIconUrl = viewItem.alternativeCoinIconUrl,
                                badge = viewItem.badge,
                                coinIconPlaceholder = viewItem.coinIconPlaceholder,
                                onValueClick = onSensitiveValueClick,
                                onClick = viewItem.coinUid?.let {
                                    {
                                        navigation.slideFromRight(CoinPage(CoinFragmentInput(it)))
                                    }
                                }
                            )
                        }
                    }

                    is TransactionInfoViewItem.NftAmount -> {
                        add {
                            TransactionNftAmountCell(
                                viewItem.title,
                                viewItem.nftValue,
                                viewItem.nftName,
                                viewItem.iconUrl,
                                viewItem.iconPlaceholder,
                                viewItem.badge,
                            )
                        }
                    }

                    is TransactionInfoViewItem.AwaitingSwapResult -> {
                        add { TransactionInfoAwaitingSwapResultCell(title = viewItem.title) }
                    }

                    is TransactionInfoViewItem.Value -> {
                        add {
                            TitleAndValueCell(
                                title = viewItem.title,
                                value = viewItem.value,
                            )
                        }
                    }

                    is TransactionInfoViewItem.Provider -> {
                        add { SwapProviderField(title = viewItem.name, iconId = viewItem.icon, borderTop = false) }
                    }

                    is TransactionInfoViewItem.Memo -> {
                        add { TransactionInfoMemoCell(viewItem.memo) }
                    }

                    is TransactionInfoViewItem.ValueClickable -> {
                        add {
                            TitleAndValueClickableCell(
                                title = viewItem.title,
                                value = viewItem.value,
                                onClick = onSensitiveValueClick,
                            )
                        }
                    }

                    is TransactionInfoViewItem.ValueColored -> {
                        add {
                            TitleAndValueColoredCell(
                                title = viewItem.title,
                                value = viewItem.value,
                                color = viewItem.color,
                            )
                        }
                    }

                    is TransactionInfoViewItem.PriceDeviation -> {
                        add {
                            PriceImpactField(
                                priceImpact = viewItem.percent,
                                priceImpactLevel = PriceImpactService.priceImpactLevel(viewItem.percent),
                                borderTop = false,
                            )
                        }
                    }

                    is TransactionInfoViewItem.ProviderSupport -> {
                        add {
                            SwapProviderSupportRow(viewItem.support)
                        }
                    }

                    is TransactionInfoViewItem.GuaranteedAmount -> {
                        add {
                            GuaranteedAmountCell(viewItem, onClick = onSensitiveValueClick)
                        }
                    }

                    is TransactionInfoViewItem.PriceWithToggle -> {
                        add {
                            PriceWithToggleCell(
                                title = viewItem.title,
                                valueOne = viewItem.valueTwo,
                                valueTwo = viewItem.valueOne
                            )
                        }
                    }

                    is TransactionInfoViewItem.Address -> {
                        add {
                            TransactionInfoAddressCell(
                                title = viewItem.title,
                                value = viewItem.value,
                                showAdd = viewItem.showAdd,
                                blockchainType = viewItem.blockchainType,
                                navigation = navigation,
                                textAlign = if (!hideSensitiveInfo) TextAlign.End else TextAlign.Start,
                                onCopy = {
                                },
                                onAddToExisting = {
                                },
                                onAddToNew = {
                                },
                                onValueClick = onSensitiveValueClick.takeIf { hideSensitiveInfo },
                                showCopyWarning = viewItem.showCopyWarning,
                                collapseAddress = viewItem.collapseAddress,
                                hidden = hideSensitiveInfo,
                                smartMiddleEnabled = smartMiddle.enabled && !hideSensitiveInfo,
                                onSmartMiddleClick = smartMiddle.onClick?.takeIf { !hideSensitiveInfo },
                            )
                        }
                    }

                    is TransactionInfoViewItem.ContactItem -> {
                        add {
                            TransactionInfoContactCell(viewItem.contact.name)
                        }
                    }

                    is TransactionInfoViewItem.Status -> {
                        add {
                            TransactionInfoStatusCell(
                                status = viewItem.status,
                                navigation = navigation,
                                onPendingTap = onPendingStatusTap
                            )
                        }
                    }

                    is TransactionInfoViewItem.OfflineStatus -> {
                        add {
                            TransactionInfoOfflineStatusCell(
                                status = viewItem.status,
                                navigation = navigation,
                            )
                        }
                    }

                    is TransactionInfoViewItem.SpeedUpCancel -> {
                        add {
                            TransactionInfoSpeedUpCell(
                                transactionHash = viewItem.transactionHash,
                                blockchainType = viewItem.blockchainType,
                                availability = viewItem.availability,
                                wallet = viewItem.wallet,
                                evmKitWrapper = viewItem.evmKitWrapper,
                                navigation = navigation
                            )
                        }
                        // Cancel transaction is temporarily disabled.
                        /*add {
                            TransactionInfoCancelCell(
                                transactionHash = viewItem.transactionHash,
                                blockchainType = viewItem.blockchainType,
                                navController = navController
                            )
                        }*/
                    }

                    is TransactionInfoViewItem.TransactionHash -> {
                        if (viewItem.transactionHash.isNotEmpty()) {
                            add {
                                TransactionInfoTransactionHashCell(
                                    transactionHash = viewItem.transactionHash,
                                    title = viewItem.title,
                                    hidden = hideSensitiveInfo,
                                )
                            }
                        }
                    }

                    is TransactionInfoViewItem.Explorer -> {
                        viewItem.url?.let {
                            add {
                                TransactionInfoExplorerCell(
                                    title = viewItem.title,
                                    url = viewItem.url,
                                    iconResId = viewItem.iconResId,
                                )
                            }
                        }
                    }

                    is TransactionInfoViewItem.Rescan -> {
                        add { RescanCell(viewItem.state, onRescanClick) }
                    }

                    is TransactionInfoViewItem.SupportEmail -> {
                        add { SupportEmailCell(viewItem) }
                    }

                    is TransactionInfoViewItem.SwapProgress -> {
                        add {
                            TransactionInfoLinkCell(
                                title = viewItem.title,
                                iconResId = Res.drawable.ic_arrow_swap3_20,
                                value = viewItem.value,
                                onClick = {
                                    navigation.slideFromRight(
                                        UnstoppableSwapProgressPage(viewItem.swapDate, viewItem.transactionUid, viewItem.walletUid)
                                    )
                                },
                            )
                        }
                    }

                    is TransactionInfoViewItem.OfflineSend -> {
                        add {
                            TransactionInfoLinkCell(
                                title = stringResource(Res.string.transaction_delivery_send_offline),
                                iconResId = Res.drawable.ic_share_20,
                                onClick = {
                                    getRawTransaction()?.let {
                                        navigation.slideFromRight(TransactionRawTransferPage(it))
                                    }
                                },
                            )
                        }
                    }

                    is TransactionInfoViewItem.Rebroadcast -> {
                        add {
                            TransactionInfoRebroadcastCell(
                                availability = viewItem.availability,
                                wallet = viewItem.wallet,
                                inProgress = rebroadcast.inProgress,
                                onClick = rebroadcast.onRebroadcast,
                            )
                        }
                    }

                    is TransactionInfoViewItem.LockState -> {
                        add {
                            TransactionInfoBtcLockCell(
                                lockState = viewItem,
                                navigation = navigation
                            )
                        }
                    }

                    is TransactionInfoViewItem.DoubleSpend -> {
                        add {
                            TransactionInfoDoubleSpendCell(
                                transactionHash = viewItem.transactionHash,
                                conflictingHash = viewItem.conflictingHash,
                                navigation = navigation
                            )
                        }
                    }

                    is TransactionInfoViewItem.SentToSelf -> {
                        add {
                            TransactionInfoSentToSelfCell()
                        }
                    }

                    is TransactionInfoViewItem.AmlCheck -> {
                        add {
                            TransactionInfoAmlCheckCell(
                                status = viewItem.status,
                                onInfoClick = onAmlInfoClick,
                                onRiskClick = {
                                    onAmlRiskClick(
                                        viewItem.senderAddresses,
                                        viewItem.status
                                    )
                                }
                            )
                        }
                    }

                    else -> {
                        //do nothing
                    }
                }
            }
        }
    )
}

@Preview
@Composable
private fun TransactionInfoDeliveryActionsPreview() {
    ComposeAppTheme {
        TransactionInfoSection(
            section = listOf(
                TransactionInfoViewItem.Status(TransactionStatus.Pending),
                TransactionInfoViewItem.OfflineSend,
                TransactionInfoViewItem.Rebroadcast(OperationAvailability.Available, wallet = null),
            ),
            navigation = HSNavigation(NavBackStack()),
            onSensitiveValueClick = {},
            getRawTransaction = { null },
            hideSensitiveInfo = false,
        )
    }
}

@Composable
private fun GuaranteedAmountCell(item: TransactionInfoViewItem.GuaranteedAmount, onClick: () -> Unit) {
    Box(modifier = Modifier.clickable(onClick = onClick)) {
        SwapInfoRow(
            borderTop = false,
            title = stringResource(Res.string.Swap_MinimumReceived),
            value = item.value,
            subvalue = item.fiatValue,
            emphasized = true,
        )
    }
}

@Preview
@Composable
private fun TransactionInfoFixedRateSwapPreview() {
    val sections = listOf(
        listOf(
            TransactionInfoViewItem.PriceWithToggle("Price", "COSA = 65.3 PIRATE", "PIRATE = 0.01531 COSA"),
            TransactionInfoViewItem.PriceDeviation(BigDecimal("-0.37")),
            TransactionInfoViewItem.GuaranteedAmount("7.2235 COSA", "$9.95"),
            TransactionInfoViewItem.Value("Provider", "ChangeNow"),
            TransactionInfoViewItem.Value("Rate", "Fixed"),
        ),
        listOf(
            TransactionInfoViewItem.ProviderSupport(
                SwapProviderSupport("ChangeNow", "support@changenow.io", "changenow.io", "a8f3c1d07b5e4f2a9d27e")
            )
        ),
        listOf(
            TransactionInfoViewItem.WarningMessage(
                stringResource(Res.string.swap_fixed_rate_delayed_notice, "ChangeNow")
            )
        ),
    )
    ComposeAppTheme {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            sections.forEach { section ->
                TransactionInfoSection(
                    section = section,
                    navigation = HSNavigation(NavBackStack()),
                    onSensitiveValueClick = {},
                    getRawTransaction = { null },
                    hideSensitiveInfo = false,
                )
            }
        }
    }
}
