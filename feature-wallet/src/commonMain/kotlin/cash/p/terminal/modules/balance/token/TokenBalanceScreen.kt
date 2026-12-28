@file:OptIn(ExperimentalFoundationApi::class)

package cash.p.terminal.modules.balance.token

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.relocation.BringIntoViewModifierNode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cash.p.terminal.core.Caution
import cash.p.terminal.core.MoneroSpendReadiness
import cash.p.terminal.core.rememberPremiumToggle
import cash.p.terminal.wallet.StackingType
import cash.p.terminal.feature.wallet.WalletSendPages
import cash.p.terminal.modules.balance.BackupRequiredError
import cash.p.terminal.modules.balance.BalancePlatformActions
import cash.p.terminal.modules.balance.BalanceViewItem
import cash.p.terminal.modules.balance.LockedValue
import cash.p.terminal.modules.balance.monero.MoneroAwaitingConfirmationsSheet
import cash.p.terminal.modules.balance.monero.MoneroAwaitingInfo
import cash.p.terminal.modules.balance.monero.formatAmounts
import cash.p.terminal.modules.balance.BalanceViewModel
import cash.p.terminal.modules.balance.token.TokenBalanceModule.HistoryRescanCardState
import cash.p.terminal.modules.balance.ui.ExcludedFromTotalBadge
import cash.p.terminal.modules.balance.ui.ExcludedFromTotalInfoSheet
import cash.p.terminal.modules.balance.ui.FlipHiddenBalanceInfoHost
import cash.p.terminal.modules.balance.ui.HideBalanceToggle
import cash.p.terminal.modules.blockchainstatus.BlockchainStatusButton
import cash.p.terminal.modules.blockchainstatus.BlockchainStatusPage
import cash.p.terminal.modules.coin.CoinPage
import cash.p.terminal.modules.contacts.screen.ConfirmationBottomSheet
import cash.p.terminal.modules.displayoptions.DisplayDiffOptionType
import cash.p.terminal.modules.manageaccount.dialogs.showBackupRequiredDialog
import cash.p.terminal.modules.offline.rememberOfflineGatedAction
import cash.p.terminal.modules.offline.OperationAvailability
import cash.p.terminal.modules.premium.settings.PremiumSettingsPage
import cash.p.terminal.modules.receive.ReceivePage
import cash.p.terminal.modules.send.SendResult
import cash.p.terminal.modules.send.isInFlightOrSent
import cash.p.terminal.modules.sendtokenselect.PrefilledData
import cash.p.terminal.modules.syncerror.closeSyncErrorDialogUnlessFailing
import cash.p.terminal.modules.syncerror.showSyncErrorDialog
import cash.p.terminal.modules.transactionInfo.TransactionInfoPage
import cash.p.terminal.modules.transactions.AmlCheckInfoBottomSheet
import cash.p.terminal.modules.transactions.AmlCheckPromoBanner
import cash.p.terminal.modules.transactions.FilterTransactionType
import cash.p.terminal.modules.transactions.FilterTypeTabs
import cash.p.terminal.modules.transactions.SearchEmptyResultsView
import cash.p.terminal.modules.transactions.SearchInProgressView
import cash.p.terminal.modules.transactions.SearchPausedView
import cash.p.terminal.modules.transactions.AppliedPeriodBar
import cash.p.terminal.modules.transactions.TransactionCalendarBottomSheet
import cash.p.terminal.modules.transactions.TransactionCalendarButton
import cash.p.terminal.modules.transactions.TransactionPeriod
import cash.p.terminal.modules.transactions.TransactionPeriodEmptyView
import cash.p.terminal.modules.transactions.TransactionPeriodEndFooter
import cash.p.terminal.modules.transactions.TransactionPeriodUiState
import cash.p.terminal.modules.transactions.TransactionViewItem
import cash.p.terminal.modules.transactions.TransactionsViewModel
import cash.p.terminal.modules.transactions.transactionList
import cash.p.terminal.modules.transactions.transactionsHiddenBlock
import cash.p.terminal.modules.moneroconfigure.ScreenBackHandler
import cash.p.terminal.modules.transactionInfo.rememberSpeedUpOpener
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.resources.BalanceSyncError_Title
import cash.p.terminal.resources.Balance_Address
import cash.p.terminal.resources.Balance_Receive
import cash.p.terminal.resources.Balance_Send
import cash.p.terminal.resources.Button_Cancel
import cash.p.terminal.resources.Button_Confirm
import cash.p.terminal.resources.Button_Retry
import cash.p.terminal.resources.Button_Search
import cash.p.terminal.resources.CoinPage_Favorite
import cash.p.terminal.resources.CoinPage_Unfavorite
import cash.p.terminal.resources.Coin_Info
import cash.p.terminal.resources.ManageAccount_BackupRequired_Description
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Send_Sending
import cash.p.terminal.resources.Send_Success
import cash.p.terminal.resources.Send_Title
import cash.p.terminal.resources.Settings_Title
import cash.p.terminal.resources.Swap
import cash.p.terminal.resources.Transactions_EmptyList
import cash.p.terminal.resources.Transactions_WaitForSync
import cash.p.terminal.resources.aml_promo_dismiss_hud
import cash.p.terminal.resources.balance_include_back
import cash.p.terminal.resources.balance_not_in_total
import cash.p.terminal.resources.balance_swap_backup_required_description
import cash.p.terminal.resources.balance_sync_error_fixed_source
import cash.p.terminal.resources.balance_zcash_migration_required
import cash.p.terminal.resources.ic_arrow_down_left_24
import cash.p.terminal.resources.ic_arrow_up_right_24
import cash.p.terminal.resources.ic_attention_20
import cash.p.terminal.resources.ic_attention_24
import cash.p.terminal.resources.ic_attention_red_24
import cash.p.terminal.resources.ic_chart_24
import cash.p.terminal.resources.ic_clock
import cash.p.terminal.resources.ic_coins_stacking
import cash.p.terminal.resources.ic_info_20
import cash.p.terminal.resources.ic_manage_2_24
import cash.p.terminal.resources.ic_outgoingraw
import cash.p.terminal.resources.ic_refresh_20
import cash.p.terminal.resources.ic_search
import cash.p.terminal.resources.ic_shield_24
import cash.p.terminal.resources.ic_star_20
import cash.p.terminal.resources.ic_star_filled_20
import cash.p.terminal.resources.ic_swap_24
import cash.p.terminal.resources.monero_available
import cash.p.terminal.resources.Balance_LockedAmount_Title
import cash.p.terminal.resources.monero_awaiting_confirmations
import cash.p.terminal.resources.monero_full_wallet_recovery
import cash.p.terminal.resources.monero_full_wallet_recovery_warning
import cash.p.terminal.resources.hardware_connect_device_to_sync
import cash.p.terminal.resources.monero_prepare_trezor_description
import cash.p.terminal.resources.monero_prepare_trezor_title
import cash.p.terminal.resources.monero_updating_with_trezor
import cash.p.terminal.resources.offline_mode_active_description
import cash.p.terminal.resources.offline_mode_active_title
import cash.p.terminal.resources.offline_mode_go_online
import cash.p.terminal.resources.rescan_history_failed
import cash.p.terminal.resources.rescan_history_in_progress
import cash.p.terminal.resources.rescan_history_in_progress_description
import cash.p.terminal.resources.send_success_queued
import cash.p.terminal.resources.shield_funds
import cash.p.terminal.resources.staking
import cash.p.terminal.resources.staking_active
import cash.p.terminal.resources.staking_inactive
import cash.p.terminal.resources.staking_next_accrual_in_hours
import cash.p.terminal.resources.staking_status_cd
import cash.p.terminal.resources.staking_unpaid
import cash.p.terminal.resources.staking_unpaid_info_body_cosanta
import cash.p.terminal.resources.staking_unpaid_info_body_pirate
import cash.p.terminal.resources.staking_unpaid_info_body_wdash
import cash.p.terminal.resources.staking_unpaid_info_title
import cash.p.terminal.resources.token_not_synced_description
import cash.p.terminal.resources.token_not_synced_retry
import cash.p.terminal.resources.token_not_synced_title
import cash.p.terminal.resources.zcash_shield_confirm_text
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.ui.compose.components.Badge
import cash.p.terminal.ui.compose.components.BadgeText
import cash.p.terminal.ui.compose.components.CoinIconWithSyncProgress
import cash.p.terminal.ui.compose.components.ListEmptyView
import cash.p.terminal.ui_compose.BottomSheetHeader
import cash.p.terminal.ui_compose.CoinFragmentInput
import cash.p.terminal.ui_compose.ScreenSecurityState
import cash.p.terminal.ui_compose.TransparentModalBottomSheet
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.BalanceActionButton
import cash.p.terminal.ui_compose.components.BalanceActionsRow
import cash.p.terminal.ui_compose.components.ButtonPrimaryTransparent
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.ButtonSecondary
import cash.p.terminal.ui_compose.components.CellSpinner
import cash.p.terminal.ui_compose.components.HSCircularProgressIndicator
import cash.p.terminal.ui_compose.components.HSSwipeRefresh
import cash.p.terminal.ui_compose.components.HSpacer
import cash.p.terminal.ui_compose.components.HeaderStick
import cash.p.terminal.ui_compose.components.HsBackButton
import cash.p.terminal.ui_compose.components.HsIconButton
import cash.p.terminal.ui_compose.components.HudMessenger
import cash.p.terminal.ui_compose.components.openOrNotifyUnsupported
import cash.p.terminal.ui_compose.components.InfoBottomSheet
import cash.p.terminal.ui_compose.components.MenuItem
import cash.p.terminal.ui_compose.components.RowUniversal
import cash.p.terminal.ui_compose.components.SearchField
import cash.p.terminal.ui_compose.components.SecondaryButtonDefaults
import cash.p.terminal.ui_compose.components.SnackbarDuration
import cash.p.terminal.ui_compose.components.TextImportant
import cash.p.terminal.ui_compose.components.TextImportantWarning
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.rememberHudMessenger
import cash.p.terminal.ui_compose.components.showNotSupportedOnPlatform
import cash.p.terminal.ui_compose.components.body_grey
import cash.p.terminal.ui_compose.components.body_leah
import cash.p.terminal.ui_compose.components.diffColor
import cash.p.terminal.ui_compose.components.plateBackground
import cash.p.terminal.ui_compose.components.subhead1_leah
import cash.p.terminal.ui_compose.components.subhead2
import cash.p.terminal.ui_compose.components.subhead2_brand
import cash.p.terminal.ui_compose.components.subhead2_grey
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.balance.DeemedValue
import cash.p.terminal.wallet.isStakingWallet
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.Translator
import io.horizontalsystems.core.helpers.DateHelper
import java.util.Date
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import kotlinx.coroutines.flow.drop
import java.time.LocalDate

private const val HEADER_CONTENT_TYPE = "token_balance_sticky_header"
private const val PLACEHOLDER_CONTENT_TYPE = "token_balance_empty_placeholder"

// Distinct type for the sticky header's Lazy key so it can never collide with the
// transaction rows' String uid keys (an enum never equals a String).
private enum class TokenBalanceLazyKey { NftSection, SearchHeader }

@Composable
fun TokenBalanceScreen(
    viewModel: TokenBalanceViewModel,
    transactionsViewModel: TransactionsViewModel,
    sendResult: SendResult? = viewModel.sendResult,
    navigation: HSNavigation,
    refreshing: Boolean,
    onStackingClicked: () -> Unit,
    onShowAllTransactionsClicked: () -> Unit,
    onClickSubtitle: () -> Unit,
    onRefresh: () -> Unit,
    onSettingsClick: () -> Unit,
    onGoOnline: () -> Unit,
    onHiddenCalendarClick: () -> Unit,
    onHiddenSearchClick: () -> Unit,
    nftSection: (@Composable () -> Unit)? = null,
) {
    val hud = rememberHudMessenger()
    val pages = koinInject<WalletSendPages>()
    val isLocked by koinInject<BalancePlatformActions>().appLocked.collectAsStateWithLifecycle()
    // Hidden transactions are revealed by PIN first, then the calendar or the search opens.
    val transactionsHidden = viewModel.uiState.transactionsHidden
    var showMoneroSendPreparation by rememberSaveable { mutableStateOf(false) }
    val setAmlCheckEnabled = navigation.rememberPremiumToggle(viewModel::setAmlCheckEnabled)

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is TokenBalanceModule.Event.OpenSend -> {
                    showMoneroSendPreparation = false
                    navigation.openSend(pages, event.wallet, hud)
                }
            }
        }
    }

    LaunchedEffect(viewModel.uiState.moneroSpendReadiness) {
        if (
            showMoneroSendPreparation &&
            viewModel.uiState.moneroSpendReadiness ==
            MoneroSpendReadiness.ReconcilingSpentStatus
        ) {
            showMoneroSendPreparation = false
        }
    }

    val openSpeedUp = rememberSpeedUpOpener(navigation)
    TokenBalanceScreenContent(
        uiState = viewModel.uiState,
        secondaryValue = viewModel.secondaryValue,
        sendResult = sendResult,
        navigation = navigation,
        refreshing = refreshing,
        actions = TokenBalanceActions(
            onToggleFavorite = viewModel::toggleFavorite,
            onToggleBalanceVisibility = viewModel::toggleBalanceVisibility,
            onSearchClick = if (transactionsHidden) onHiddenSearchClick else viewModel::onSearchClick,
            onSearchClose = viewModel::onSearchClose,
            onSearchQueryChange = viewModel::onSearchQueryChange,
            onSetTransactionType = viewModel::setTransactionType,
            onWillShow = viewModel::willShow,
            onTransactionClick = {
                onTransactionClick(it, viewModel, transactionsViewModel, navigation)
            },
            onSpeedUpClick = { openSpeedUp(viewModel.getTransactionItem(it)?.record) },
            onSensitiveTransactionClick = {
                hud.vibrate()
                transactionsViewModel.toggleTransactionInfoHidden(it.uid)
            },
            onBottomReached = viewModel::onBottomReached,
            onSearchFurther = viewModel::searchFurther,
            onSetAmlCheckEnabled = setAmlCheckEnabled,
            onDismissAmlPromo = {
                viewModel.dismissAmlPromo()
                hud.showPremium(Translator.getString(Res.string.aml_promo_dismiss_hud), SnackbarDuration.LONG)
            },
            onDismissNetworkFeeWarning = viewModel::dismissNetworkFeeWarning,
            onSendClick = sendClick@{
                val wallet = viewModel.uiState.balanceViewItem?.wallet ?: return@sendClick
                if (
                    viewModel.uiState.moneroHardwareWallet &&
                    viewModel.uiState.moneroSpendReadiness != MoneroSpendReadiness.Ready
                ) {
                    showMoneroSendPreparation = true
                    viewModel.prepareMoneroSend()
                } else {
                    navigation.openSend(pages, wallet, hud)
                }
            },
            onReceiveClick = { onReceiveClicked(viewModel, navigation) },
            onSwapClick = swapClick@{
                val token = viewModel.uiState.balanceViewItem?.wallet?.token ?: return@swapClick
                onSwapClicked(viewModel, navigation, pages.swapFrom(token), hud)
            },
            onShieldClick = viewModel::onShieldClick,
            onSyncErrorClick = { onSyncErrorClicked(it, viewModel, navigation, hud) },
            onStackingClicked = onStackingClicked,
            onShowAllTransactionsClicked = onShowAllTransactionsClicked,
            onClickSubtitle = onClickSubtitle,
            onRefresh = onRefresh,
            onSettingsClick = onSettingsClick,
            onGoOnline = onGoOnline,
            onIncludeInTotalClick = { viewModel.setIncludedInTotalBalance(true) },
            onCalendarClick = if (transactionsHidden) onHiddenCalendarClick else viewModel::onCalendarClick,
            onCalendarDismiss = viewModel::onCalendarDismiss,
            onPeriodSelect = viewModel::onPeriodSelect,
            onBackToLatest = viewModel::onBackToLatest,
            onRetryHistoryRescan = viewModel::startHistoryRescan,
        ),
        isLocked = isLocked,
        nftSection = nftSection,
    )

    val shieldingConfirmation = viewModel.shieldingConfirmation
    if (shieldingConfirmation != null && !isLocked) {
        ShieldingConfirmationSheet(
            confirmation = shieldingConfirmation,
            onConfirm = viewModel::confirmShielding,
            onDismiss = viewModel::dismissShielding,
        )
    }

    if (showMoneroSendPreparation) {
        val ledgerWallet = viewModel.uiState.moneroLedgerWallet
        MoneroSendPreparationBottomSheet(
            ledgerWallet = ledgerWallet,
            syncInProgress = viewModel.uiState.moneroKeyImageSyncInProgress,
            error = viewModel.uiState.moneroKeyImageSyncError,
            fullWalletRecoveryAvailable = viewModel.uiState.moneroFullWalletRecoveryAvailable,
            // A Ledger is ready once an ordinary sync through it succeeds; there is no key image step.
            onSync = if (ledgerWallet) onRefresh else viewModel::syncMoneroKeyImages,
            onFullWalletRecovery = viewModel::fullMoneroWalletRecovery,
            onDismiss = {
                viewModel.cancelMoneroKeyImageSync()
                showMoneroSendPreparation = false
            },
        )
    }
}

internal data class TokenBalanceActions(
    val onToggleFavorite: () -> Unit = {},
    val onToggleBalanceVisibility: () -> Unit = {},
    val onSearchClick: () -> Unit = {},
    val onSearchClose: () -> Unit = {},
    val onSearchQueryChange: (String) -> Unit = {},
    val onSetTransactionType: (FilterTransactionType) -> Unit = {},
    val onWillShow: (TransactionViewItem) -> Unit = {},
    val onTransactionClick: (TransactionViewItem) -> Unit = {},
    val onSpeedUpClick: (TransactionViewItem) -> Unit = {},
    val onSensitiveTransactionClick: (TransactionViewItem) -> Unit = {},
    val onBottomReached: () -> Unit = {},
    val onSetAmlCheckEnabled: (Boolean) -> Unit = {},
    val onDismissAmlPromo: () -> Unit = {},
    val onDismissNetworkFeeWarning: () -> Unit = {},
    val onSendClick: () -> Unit = {},
    val onReceiveClick: () -> Unit = {},
    val onSwapClick: () -> Unit = {},
    val onShieldClick: () -> Unit = {},
    val onSyncErrorClick: (BalanceViewItem) -> Unit = {},
    val onStackingClicked: () -> Unit = {},
    val onShowAllTransactionsClicked: () -> Unit = {},
    val onClickSubtitle: () -> Unit = {},
    val onRefresh: () -> Unit = {},
    val onSettingsClick: () -> Unit = {},
    val onGoOnline: () -> Unit = {},
    val onIncludeInTotalClick: () -> Unit = {},
    val onSearchFurther: () -> Unit = {},
    val onCalendarClick: () -> Unit = {},
    val onCalendarDismiss: () -> Unit = {},
    val onPeriodSelect: (TransactionPeriod) -> Unit = {},
    val onBackToLatest: () -> Unit = {},
    val onRetryHistoryRescan: () -> Unit = {},
)

private enum class TokenBalanceInfoModal {
    Aml,
    Excluded,
}

@Composable
internal fun TokenBalanceScreenContent(
    uiState: TokenBalanceModule.TokenBalanceUiState,
    secondaryValue: DeemedValue<String>,
    sendResult: SendResult?,
    navigation: HSNavigation,
    refreshing: Boolean,
    actions: TokenBalanceActions,
    isLocked: Boolean = false,
    nftSection: (@Composable () -> Unit)? = null,
) {
    val hud = rememberHudMessenger()
    var activeInfoModal by rememberSaveable { mutableStateOf<TokenBalanceInfoModal?>(null) }
    val failedIconVisible = uiState.balanceViewItem?.failedIconVisible == true
    val loading = uiState.balanceViewItem?.syncingProgress?.progress != null

    TokenBalanceSyncErrorEffect(
        failedIconVisible = failedIconVisible,
        balanceViewItem = uiState.balanceViewItem,
        isLocked = isLocked,
        navigation = navigation,
        onSyncErrorClick = actions.onSyncErrorClick,
    )
    TokenBalanceSendResultEffect(sendResult = sendResult, hud = hud)

    Scaffold(
        containerColor = ComposeAppTheme.colors.backgroundBase,
        topBar = {
            TokenBalanceTopBar(
                uiState = uiState,
                navigation = navigation,
                failedIconVisible = failedIconVisible,
                loading = loading,
                actions = actions,
            )
        }
    ) { paddingValues ->
        if (uiState.balanceViewItem == null) {
            // Render the list only after the balance header has a real height. A zero-height
            // header item would make LazyColumn anchor on the item below it; when the header
            // later loads and grows, the list would open pre-scrolled with the tabs pinned and
            // the balance pushed off-screen.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
                contentAlignment = Alignment.Center,
            ) {
                HSCircularProgressIndicator()
            }
        } else {
            TokenBalanceBody(
                uiState = uiState,
                secondaryValue = secondaryValue,
                isShieldEnabled = !sendResult.isInFlightOrSent,
                refreshing = refreshing,
                navigation = navigation,
                actions = actions,
                onOpenInfoModal = { activeInfoModal = it },
                modifier = Modifier.padding(paddingValues),
                nftSection = nftSection,
            )
        }
    }

    TokenBalanceModals(
        activeInfoModal = activeInfoModal,
        isLocked = isLocked,
        period = uiState.period,
        navigation = navigation,
        actions = actions,
        onDismissInfoModal = { activeInfoModal = null },
    )
}

@Composable
private fun TokenBalanceSyncErrorEffect(
    failedIconVisible: Boolean,
    balanceViewItem: BalanceViewItem?,
    isLocked: Boolean,
    navigation: HSNavigation,
    onSyncErrorClick: (BalanceViewItem) -> Unit,
) {
    val currentOnSyncErrorClick by rememberUpdatedState(onSyncErrorClick)
    LaunchedEffect(failedIconVisible) {
        if (balanceViewItem != null && shouldAutoShowSyncError(
                failedIconVisible,
                isLocked || ScreenSecurityState.isAppLocked,
            )
        ) {
            currentOnSyncErrorClick(balanceViewItem)
        } else if (!failedIconVisible) {
            navigation.closeSyncErrorDialogUnlessFailing(emptyList())
        }
    }
}

@Composable
private fun TokenBalanceSendResultEffect(
    sendResult: SendResult?,
    hud: HudMessenger,
) {
    when (sendResult) {
        SendResult.Sending ->
            hud.showInProgress(stringResource(Res.string.Send_Sending), SnackbarDuration.INDEFINITE)
        is SendResult.Sent ->
            hud.showSuccess(stringResource(Res.string.Send_Success), SnackbarDuration.MEDIUM)
        is SendResult.SentButQueued ->
            hud.showWarning(stringResource(Res.string.send_success_queued), SnackbarDuration.LONG)
        is SendResult.Failed ->
            hud.showError(sendResult.caution.getDescription() ?: sendResult.caution.getString())
        is SendResult.MaybeSent,
        null -> Unit
    }
}

@Composable
private fun TokenBalanceTopBar(
    uiState: TokenBalanceModule.TokenBalanceUiState,
    navigation: HSNavigation,
    failedIconVisible: Boolean,
    loading: Boolean,
    actions: TokenBalanceActions,
) {
    AppBar(
        title = uiState.title,
        navigationIcon = {
            HsBackButton(onClick = navigation::navigateUpSafely)
        },
        menuItems = buildList {
            add(
                MenuItem(
                    title = TranslatableString.ResString(
                        if (uiState.isFavorite) Res.string.CoinPage_Unfavorite else Res.string.CoinPage_Favorite
                    ),
                    icon = if (uiState.isFavorite) Res.drawable.ic_star_filled_20 else Res.drawable.ic_star_20,
                    tint = if (uiState.isFavorite) {
                        ComposeAppTheme.colors.brandDefault
                    } else {
                        ComposeAppTheme.colors.iconSecondary
                    },
                    onClick = actions.onToggleFavorite
                )
            )
            if (!uiState.isCustomToken) {
                add(
                    MenuItem(
                        title = TranslatableString.ResString(Res.string.Coin_Info),
                        icon = Res.drawable.ic_chart_24,
                        onClick = {
                            val coinUid = uiState.balanceViewItem?.wallet?.coin?.uid ?: return@MenuItem
                            navigation.slideFromRight(CoinPage(CoinFragmentInput(coinUid)))
                        }
                    )
                )
            }
            add(
                MenuItem(
                    title = TranslatableString.ResString(Res.string.Settings_Title),
                    icon = Res.drawable.ic_manage_2_24,
                    onClick = actions.onSettingsClick
                )
            )
            if (failedIconVisible && !loading) {
                add(
                    MenuItem(
                        title = TranslatableString.ResString(Res.string.BalanceSyncError_Title),
                        icon = Res.drawable.ic_attention_red_24,
                        tint = ComposeAppTheme.colors.statusError,
                        onClick = { uiState.balanceViewItem?.let(actions.onSyncErrorClick) }
                    )
                )
            }
        }
    )
}

@Composable
private fun TokenBalanceBody(
    uiState: TokenBalanceModule.TokenBalanceUiState,
    secondaryValue: DeemedValue<String>,
    isShieldEnabled: Boolean,
    refreshing: Boolean,
    navigation: HSNavigation,
    actions: TokenBalanceActions,
    onOpenInfoModal: (TokenBalanceInfoModal) -> Unit,
    modifier: Modifier = Modifier,
    nftSection: (@Composable () -> Unit)? = null,
) {
    val transactionItems = uiState.transactions
    val uidToDate = remember(transactionItems) {
        buildMap<Any, String> {
            transactionItems?.forEach { (date, txs) -> txs.forEach { put(it.uid, date) } }
        }
    }
    val listViewState = rememberTokenBalanceListState(
        uiState = uiState,
        secondaryValue = secondaryValue,
        isShieldEnabled = isShieldEnabled,
        hasNftSection = nftSection != null,
    )
    val currentStickyDate by remember(listViewState.listState, uidToDate) {
        derivedStateOf { stickyTransactionDate(listViewState.listState, uidToDate) }
    }

    ScreenBackHandler(onBack = actions.onSearchClose, isBackEnabled = uiState.searchActive)
    TokenBalanceScrollEffects(
        listState = listViewState.listState,
        searchActive = uiState.searchActive,
        searchHeaderIndex = listViewState.searchHeaderIndex,
        appliedPeriod = uiState.period.period,
    )

    HSSwipeRefresh(
        refreshing = refreshing,
        modifier = modifier,
        onRefresh = actions.onRefresh,
    ) {
        // The tabs and the hide-balance/search panel are combined into a single sticky header
        // (they scroll up with the balance, then pin together). A LazyColumn pins just one
        // sticky header at a time, so the date can't be sticky too. Instead the date group
        // headers stay inline in the list and an opaque overlay, positioned right below the
        // pinned header, shows the current group's date.
        Box {
            TokenBalanceLazyList(
                listViewState = listViewState,
                navigation = navigation,
                actions = actions,
                onOpenInfoModal = onOpenInfoModal,
                nftSection = nftSection,
            )
            PinnedDateOverlay(offsetY = { listViewState.headerHeightPx }, date = { currentStickyDate })
        }
    }
}

@Composable
private fun rememberTokenBalanceListState(
    uiState: TokenBalanceModule.TokenBalanceUiState,
    secondaryValue: DeemedValue<String>,
    isShieldEnabled: Boolean,
    hasNftSection: Boolean,
): TokenBalanceListState {
    val listState = rememberLazyListState()
    // Live top offset of the empty/loading placeholder relative to the viewport top. It
    // shrinks as the balance header scrolls away, letting the placeholder's centered content
    // follow the visible gap below the pinned panel instead of drifting up behind it.
    val placeholderTopPx by remember(listState) {
        derivedStateOf {
            listState.layoutInfo.visibleItemsInfo
                .firstOrNull { it.contentType == PLACEHOLDER_CONTENT_TYPE }?.offset ?: 0
        }
    }
    var headerHeightPx by remember { mutableIntStateOf(0) }
    val failedIconVisible = uiState.balanceViewItem?.failedIconVisible == true
    val notSyncedSectionVisible = shouldShowNotSyncedSection(
        failedIconVisible = failedIconVisible,
        loadFailed = uiState.transactionsLoadFailed,
        syncing = uiState.syncing,
        transactions = uiState.transactions,
    )
    // One card at a time: these two already tell that the list is not up to date.
    val historyRescanCard = uiState.historyRescan?.card
        ?.takeIf { !notSyncedSectionVisible && uiState.offlineSince == null }
    val searchHeaderIndex = 1 +
        listOf(
            notSyncedSectionVisible,
            uiState.offlineSince != null,
            historyRescanCard != null,
            uiState.showAmlPromo,
            hasNftSection,
        ).count { it }
    return TokenBalanceListState(
        uiState = uiState,
        secondaryValue = secondaryValue,
        isShieldEnabled = isShieldEnabled,
        listState = listState,
        notSyncedSectionVisible = notSyncedSectionVisible,
        notSyncedRetryVisible = shouldShowNotSyncedRetry(failedIconVisible, uiState.transactionsLoadFailed),
        historyRescanCard = historyRescanCard,
        searchHeaderIndex = searchHeaderIndex,
        headerHeightPx = headerHeightPx,
        placeholderTopPx = placeholderTopPx,
        onHeaderHeightChange = { headerHeightPx = it },
    )
}

@Composable
private fun TokenBalanceScrollEffects(
    listState: LazyListState,
    searchActive: Boolean,
    searchHeaderIndex: Int,
    appliedPeriod: TransactionPeriod?,
) {
    LaunchedEffect(searchActive, searchHeaderIndex) {
        if (searchActive && listState.firstVisibleItemIndex < searchHeaderIndex) {
            listState.animateScrollToItem(searchHeaderIndex)
        }
    }
    val currentPeriod by rememberUpdatedState(appliedPeriod)
    LaunchedEffect(listState) {
        // The current value is skipped: re-entering the page keeps its restored scroll position.
        snapshotFlow { currentPeriod }.drop(1).collect { listState.scrollToItem(0) }
    }
}

private data class TokenBalanceListState(
    val uiState: TokenBalanceModule.TokenBalanceUiState,
    val secondaryValue: DeemedValue<String>,
    val isShieldEnabled: Boolean,
    val listState: LazyListState,
    val notSyncedSectionVisible: Boolean,
    val notSyncedRetryVisible: Boolean,
    val historyRescanCard: HistoryRescanCardState?,
    val searchHeaderIndex: Int,
    val headerHeightPx: Int,
    val placeholderTopPx: Int,
    val onHeaderHeightChange: (Int) -> Unit,
)

@Composable
private fun TokenBalanceLazyList(
    listViewState: TokenBalanceListState,
    navigation: HSNavigation,
    actions: TokenBalanceActions,
    onOpenInfoModal: (TokenBalanceInfoModal) -> Unit,
    nftSection: (@Composable () -> Unit)?,
) {
    val coroutineScope = rememberCoroutineScope()
    val uiState = listViewState.uiState
    // A single LazyColumn renders every state (loading / empty / content) so the scroll
    // container is never recreated. Swapping to a separate Column when the list briefly
    // empties on a tab switch would reset the scroll position and make the pinned header jump.
    // The empty/loading placeholder is an item filling the viewport (fillParentMaxSize), which
    // keeps the scroll extent so the header stays pinned while the next filter loads.
    //
    // Overscroll is disabled: the stretch effect moves the pinned header (inside the
    // list) but not the date overlay (drawn outside it), opening a gap between them.
    LazyColumn(state = listViewState.listState, overscrollEffect = null) {
        tokenBalancePreSearchItems(
            listViewState = listViewState,
            navigation = navigation,
            actions = actions,
            onOpenInfoModal = onOpenInfoModal,
            nftSection = nftSection,
        )
        // NAMED contentType argument: stickyHeader's first positional param is `key`,
        // so passing HEADER_CONTENT_TYPE positionally would set the key and leave
        // contentType null, and stickyTransactionDate (which matches on contentType)
        // would never find this header.
        // Stable key so the pinned search/filter header keeps its slot (and the
        // search field's internal TextFieldValue state) across recompositions
        // instead of being recreated — Samsung problem.
        stickyHeader(
            key = TokenBalanceLazyKey.SearchHeader,
            contentType = HEADER_CONTENT_TYPE,
        ) {
            TokenBalanceStickySearchHeader(
                uiState = uiState,
                actions = actions,
                onHeaderHeightChange = listViewState.onHeaderHeightChange,
                onSearchQueryChange = { query ->
                    actions.onSearchQueryChange(query)
                    // Results replace the list in place and would keep its old offset under the header
                    coroutineScope.launch {
                        listViewState.listState.scrollToItem(listViewState.searchHeaderIndex)
                    }
                },
            )
        }
        tokenBalanceTransactionsContent(
            uiState = uiState,
            transactionItems = uiState.transactions,
            headerHeightPx = listViewState.headerHeightPx,
            placeholderTopPx = listViewState.placeholderTopPx,
            actions = actions,
        )
    }
}

private fun LazyListScope.tokenBalancePreSearchItems(
    listViewState: TokenBalanceListState,
    navigation: HSNavigation,
    actions: TokenBalanceActions,
    onOpenInfoModal: (TokenBalanceInfoModal) -> Unit,
    nftSection: (@Composable () -> Unit)?,
) {
    val uiState = listViewState.uiState
    item {
        uiState.balanceViewItem?.let {
            TokenBalanceHeader(
                balanceViewItem = it,
                uiState = uiState,
                secondaryValue = listViewState.secondaryValue,
                isShieldEnabled = listViewState.isShieldEnabled,
                actions = actions,
                onExcludedInfoClick = { onOpenInfoModal(TokenBalanceInfoModal.Excluded) },
            )
        }
    }
    if (listViewState.notSyncedSectionVisible) {
        item {
            TokenNotSyncedSection(
                onBlockchainStatusClick = {
                    uiState.balanceViewItem?.wallet?.token?.blockchain?.let { blockchain ->
                        navigation.slideFromRight(BlockchainStatusPage(blockchain))
                    }
                },
                onRetry = actions.onRefresh,
                showRetry = listViewState.notSyncedRetryVisible,
                hasTransactions = uiState.transactions.hasTransactions(),
            )
        }
    }
    uiState.offlineSince?.let { offlineSince ->
        item {
            TokenOfflineSection(offlineSince = offlineSince, onGoOnline = actions.onGoOnline)
        }
    }
    listViewState.historyRescanCard?.let { card ->
        item { HistoryRescanCard(card, onRetry = actions.onRetryHistoryRescan) }
    }
    if (uiState.showAmlPromo) {
        item {
            AmlCheckPromoBanner(
                amlCheckEnabled = uiState.amlCheckEnabled,
                onToggleChange = actions.onSetAmlCheckEnabled,
                onInfoClick = { onOpenInfoModal(TokenBalanceInfoModal.Aml) },
                onClose = actions.onDismissAmlPromo,
                modifier = Modifier.padding(vertical = 12.dp),
            )
        }
    }
    nftSection?.let { section ->
        item(key = TokenBalanceLazyKey.NftSection) { section() }
    }
}

@Composable
private fun TokenBalanceStickySearchHeader(
    uiState: TokenBalanceModule.TokenBalanceUiState,
    actions: TokenBalanceActions,
    onHeaderHeightChange: (Int) -> Unit,
    onSearchQueryChange: (String) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            // Opaque background: once pinned, transactions scroll UNDER this
            // header. FilterTypeTabs paints its own background, but the search
            // row / HideBalanceSearchRow do not, so without this the list would
            // bleed through the pinned header.
            .background(ComposeAppTheme.colors.backgroundBase)
            .onSizeChanged { onHeaderHeightChange(it.height) }
            .ignoreBringIntoViewRequests()
    ) {
        // Tabs follow the user's filter setting only, never the transient load state. During a tab
        // switch transactions briefly goes null (loading window); coupling tab visibility to it
        // would make the tabs vanish mid-switch.
        if (uiState.transactionFiltersEnabled) {
            FilterTypeTabs(
                filterTypes = uiState.transactionFilterTypes,
                offlineSignedSelected = false,
                onTransactionTypeClick = actions.onSetTransactionType,
            )
        }
        HistoryControls(
            uiState = uiState,
            onToggleBalanceVisibility = actions.onToggleBalanceVisibility,
            onCalendarClick = actions.onCalendarClick,
            onBackToLatest = actions.onBackToLatest,
            onSearchClick = actions.onSearchClick,
            onSearchClose = actions.onSearchClose,
            onSearchQueryChange = onSearchQueryChange,
        )
        HorizontalDivider(thickness = 1.dp, color = ComposeAppTheme.colors.borderDivider)
    }
}

private fun LazyListScope.tokenBalanceTransactionsContent(
    uiState: TokenBalanceModule.TokenBalanceUiState,
    transactionItems: Map<String, List<TransactionViewItem>>?,
    headerHeightPx: Int,
    placeholderTopPx: Int,
    actions: TokenBalanceActions,
) {
    if (transactionItems == null || (transactionItems.isEmpty() && !uiState.hasHiddenTransactions)) {
        // Placeholder fills the viewport so switching to an empty filter keeps the
        // sticky header pinned at the same scroll position instead of snapping the list.
        item(contentType = PLACEHOLDER_CONTENT_TYPE) {
            Box(modifier = Modifier.fillParentMaxSize()) {
                TokenBalanceEmptyPlaceholder(
                    uiState = uiState,
                    transactionsKnown = transactionItems != null,
                    headerHeightPx = headerHeightPx,
                    placeholderTopPx = placeholderTopPx,
                    onSearchFurther = actions.onSearchFurther,
                    onCalendarClick = actions.onCalendarClick,
                )
            }
        }
        return
    }
    transactionList(
        transactionsMap = transactionItems,
        willShow = actions.onWillShow,
        onClick = actions.onTransactionClick,
        isItemBalanceHidden = { !it.showAmount },
        onSensitiveValueClick = actions.onSensitiveTransactionClick,
        onBottomReached = actions.onBottomReached,
        stickyDateHeaders = false,
        onSpeedUpClick = actions.onSpeedUpClick,
    )
    if (uiState.hasHiddenTransactions) {
        transactionsHiddenBlock(
            shortBlock = transactionItems.isNotEmpty(),
            onShowAllTransactionsClicked = actions.onShowAllTransactionsClicked,
        )
    }
    uiState.searchPausedCount?.let { count ->
        item {
            SearchPausedView(
                scannedCount = count,
                hasResults = true,
                inPeriod = uiState.period.active,
                onSearchFurther = actions.onSearchFurther,
            )
        }
    }
    if (uiState.period.showsEndFooter) {
        item { TransactionPeriodEndFooter() }
    }
}

@Composable
private fun TokenBalanceEmptyPlaceholder(
    uiState: TokenBalanceModule.TokenBalanceUiState,
    transactionsKnown: Boolean,
    headerHeightPx: Int,
    placeholderTopPx: Int,
    onSearchFurther: () -> Unit,
    onCalendarClick: () -> Unit,
) {
    // The placeholder fills the viewport (to keep the scroll extent), so its
    // centered content is re-centered into the visible gap below the pinned
    // panel. Paddings derive from placeholderTopPx (the live top offset of
    // this item), so the centering tracks the scroll and the content no longer
    // drifts up behind the panel as the header collapses. The keyboard overlap
    // (IME height minus the navigation-bar inset the Scaffold already applied)
    // is added to the bottom so, in search mode, the content stays centered
    // above the keyboard instead of sliding under it.
    val density = LocalDensity.current
    val keyboardOverlapPx = (
        WindowInsets.ime.getBottom(density) - WindowInsets.navigationBars.getBottom(density)
        ).coerceAtLeast(0)
    val paddingValues = PaddingValues(
        top = with(density) { (headerHeightPx - placeholderTopPx).coerceAtLeast(0).toDp() },
        bottom = with(density) { (placeholderTopPx.coerceAtLeast(0) + keyboardOverlapPx).toDp() },
    )
    val placeholder = transactionsPlaceholder(
        searchScanning = uiState.searchScanning,
        searchPaused = uiState.searchPausedCount != null,
        searchEmptyResult = uiState.searchEmptyResult,
        loadFailed = uiState.transactionsLoadFailed,
        syncing = uiState.syncing,
        transactionsKnown = transactionsKnown,
    )
    when (placeholder) {
        TransactionsPlaceholder.SearchInProgress ->
            Box(modifier = Modifier.padding(paddingValues)) { SearchInProgressView() }
        TransactionsPlaceholder.SearchPaused ->
            Box(modifier = Modifier.padding(paddingValues)) {
                SearchPausedView(
                    scannedCount = uiState.searchPausedCount.orEmpty(),
                    hasResults = false,
                    inPeriod = uiState.period.active,
                    onSearchFurther = onSearchFurther,
                )
            }
        TransactionsPlaceholder.SearchEmpty ->
            Box(modifier = Modifier.padding(paddingValues)) { SearchEmptyResultsView() }
        TransactionsPlaceholder.WaitForSync -> ListEmptyView(
            text = stringResource(Res.string.Transactions_WaitForSync),
            icon = Res.drawable.ic_clock,
            paddingValues = paddingValues,
        )
        TransactionsPlaceholder.EmptyList -> if (uiState.period.active) {
            TransactionPeriodEmptyView(
                tab = uiState.transactionFilterTypes.firstOrNull { it.selected }?.item
                    ?: FilterTransactionType.All,
                onChangePeriod = onCalendarClick,
                modifier = Modifier.padding(paddingValues),
            )
        } else {
            ListEmptyView(
                text = stringResource(Res.string.Transactions_EmptyList),
                icon = Res.drawable.ic_outgoingraw,
                paddingValues = paddingValues,
            )
        }
        // The banner above already states the failure and carries the retry.
        TransactionsPlaceholder.None -> Unit
    }
}

@Composable
private fun TokenBalanceModals(
    activeInfoModal: TokenBalanceInfoModal?,
    isLocked: Boolean,
    period: TransactionPeriodUiState,
    navigation: HSNavigation,
    actions: TokenBalanceActions,
    onDismissInfoModal: () -> Unit,
) {
    if (activeInfoModal == TokenBalanceInfoModal.Aml && !isLocked) {
        AmlCheckInfoBottomSheet(
            onPremiumSettingsClick = {
                onDismissInfoModal()
                navigation.slideFromRight(PremiumSettingsPage())
            },
            onLaterClick = onDismissInfoModal,
            onDismiss = onDismissInfoModal,
        )
    }

    if (activeInfoModal == TokenBalanceInfoModal.Excluded && !isLocked) {
        ExcludedFromTotalInfoSheet(onDismiss = onDismissInfoModal)
    }

    TransactionCalendarBottomSheet(
        period = period,
        onApply = actions.onPeriodSelect,
        onDismiss = actions.onCalendarDismiss,
    )

    // Show the flip "balance hidden" info sheet on the asset screen too, so a flip here explains
    // itself immediately instead of only once the user returns to the balance screen. Gate it off
    // the lock, AML, and excluded info sheets so it never stacks over them or leaks above the lock disguise.
    FlipHiddenBalanceInfoHost(
        canShow = !isLocked && activeInfoModal == null,
    )
}

// Date for the overlay pinned below the combined sticky header (tabs + hide-balance/search
// panel): the day-group of the first transaction whose bottom edge is still below the header's
// bottom edge. Returns null until the header is actually pinned (header.offset == 0), so the
// overlay stays hidden while the balance is on screen and the inline date headers carry the
// date. Reading layout offsets makes the date flip exactly when a group meets the overlay's
// edge, not when it reaches the very top of the list.
private fun stickyTransactionDate(
    listState: LazyListState,
    uidToDate: Map<Any, String>
): String? {
    val visibleItems = listState.layoutInfo.visibleItemsInfo
    val header = visibleItems.firstOrNull { it.contentType == HEADER_CONTENT_TYPE } ?: return null
    if (header.offset > 0) return null
    val headerBottom = header.offset + header.size
    val anchor =
        visibleItems.firstOrNull { it.key in uidToDate && it.offset + it.size > headerBottom }
            ?: return null
    return uidToDate[anchor.key]
}

@Composable
private fun PinnedDateOverlay(offsetY: () -> Int, date: () -> String?) {
    val text = date() ?: return
    Box(modifier = Modifier.offset { IntOffset(0, offsetY()) }) {
        HeaderStick(text = text)
    }
}

/**
 * The pinned header is always on screen, but the sticky-aware list treats a child of it as hidden
 * and would scroll back to the header's own slot when the search field takes focus.
 */
private fun Modifier.ignoreBringIntoViewRequests(): Modifier = this then IgnoreBringIntoViewElement

private data object IgnoreBringIntoViewElement : ModifierNodeElement<IgnoreBringIntoViewNode>() {
    override fun create() = IgnoreBringIntoViewNode()
    override fun update(node: IgnoreBringIntoViewNode) = Unit
}

private class IgnoreBringIntoViewNode : Modifier.Node(), BringIntoViewModifierNode {
    override suspend fun bringIntoView(childCoordinates: LayoutCoordinates, boundsProvider: () -> Rect?) = Unit
}

// Tabs-row controls of the history: hide balance, calendar and search, or the search field; then the period.
@Composable
private fun HistoryControls(
    uiState: TokenBalanceModule.TokenBalanceUiState,
    onToggleBalanceVisibility: () -> Unit,
    onCalendarClick: () -> Unit,
    onBackToLatest: () -> Unit,
    onSearchClick: () -> Unit,
    onSearchClose: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
) {
    // The period bar brings its own 12dp top margin.
    val rowBottomPadding = if (uiState.period.active) 0.dp else 12.dp
    if (uiState.searchActive) {
        // No back button of its own: the app bar above already has one.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = rowBottomPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SearchField(
                query = uiState.searchQuery,
                onQueryChange = onSearchQueryChange,
                modifier = Modifier.weight(1f),
                autoFocus = true,
                onClose = onSearchClose,
            )
            TransactionCalendarButton(active = uiState.period.active, onClick = onCalendarClick)
        }
    } else {
        HideBalanceSearchRow(
            hideBalance = uiState.balanceViewItem?.primaryValue?.visible == false,
            calendarActive = uiState.period.active,
            bottomPadding = rowBottomPadding,
            onToggleBalanceVisibility = onToggleBalanceVisibility,
            onCalendarClick = onCalendarClick,
            onSearchClick = onSearchClick,
        )
    }
    if (uiState.period.active) {
        AppliedPeriodBar(period = uiState.period, onClick = onCalendarClick, onBackToLatest = onBackToLatest)
        VSpacer(12.dp)
    }
}

@Composable
private fun HideBalanceSearchRow(
    hideBalance: Boolean,
    calendarActive: Boolean,
    bottomPadding: Dp,
    onToggleBalanceVisibility: () -> Unit,
    onCalendarClick: () -> Unit,
    onSearchClick: () -> Unit,
) {
    val hud = rememberHudMessenger()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = bottomPadding),
        verticalAlignment = Alignment.CenterVertically
    ) {
        HideBalanceToggle(
            hidden = hideBalance,
            onToggle = {
                onToggleBalanceVisibility()
                hud.vibrate()
            }
        )
        Spacer(modifier = Modifier.weight(1f))
        TransactionCalendarButton(
            active = calendarActive,
            onClick = onCalendarClick,
            inactiveTint = ComposeAppTheme.colors.iconSecondary,
        )
        HsIconButton(onClick = onSearchClick) {
            Icon(
                painter = painterResource(Res.drawable.ic_search),
                contentDescription = stringResource(Res.string.Button_Search),
                tint = ComposeAppTheme.colors.iconSecondary
            )
        }
    }
}

internal fun onTransactionClick(
    transactionViewItem: TransactionViewItem,
    tokenBalanceViewModel: TokenBalanceViewModel,
    transactionsViewModel: TransactionsViewModel,
    navigation: HSNavigation
) {
    val transactionItem = tokenBalanceViewModel.getTransactionItem(transactionViewItem) ?: return
    transactionsViewModel.tmpItemToShow = transactionItem

    navigation.slideFromBottom(TransactionInfoPage())
}

private fun HSNavigation.openSend(pages: WalletSendPages, wallet: Wallet, hud: HudMessenger) {
    val sendTitle = Translator.getString(
        Res.string.Send_Title,
        wallet.token.fullCoin.coin.code,
    )
    val sendPage = pages.send(
        wallet = wallet,
        title = sendTitle,
        sendEntryPoint = TokenBalancePage::class,
        prefilledData = PrefilledData(null),
    )
    openOrNotifyUnsupported(sendPage, hud)
}

@Composable
private fun TokenBalanceHeader(
    balanceViewItem: BalanceViewItem,
    uiState: TokenBalanceModule.TokenBalanceUiState,
    secondaryValue: DeemedValue<String>,
    isShieldEnabled: Boolean,
    actions: TokenBalanceActions,
    onExcludedInfoClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
    ) {
        VSpacer(height = 12.dp)
        TokenBalanceHeaderTitleRow(
            balanceViewItem = balanceViewItem,
            uiState = uiState,
            onSyncErrorClick = actions.onSyncErrorClick,
            onExcludedInfoClick = onExcludedInfoClick,
        )
        VSpacer(height = 22.dp)
        TokenBalanceHeaderAmounts(
            balanceViewItem = balanceViewItem,
            uiState = uiState,
            secondaryValue = secondaryValue,
            onToggleBalanceVisibility = actions.onToggleBalanceVisibility,
            onClickSubtitle = actions.onClickSubtitle,
        )
        if (uiState.excludedFromTotal) {
            TokenExcludedFromTotalSection(
                onExcludedInfoClick = onExcludedInfoClick,
                onIncludeInTotalClick = actions.onIncludeInTotalClick.takeIf { uiState.isWalletActive },
            )
        }
        uiState.stackingType?.let { stackingType ->
            TokenStakingSection(
                stackingType = stackingType,
                uiState = uiState,
                balanceViewItem = balanceViewItem,
                showTopDivider = !uiState.excludedFromTotal,
            )
        }
        VSpacer(height = 12.dp)
        ButtonsRow(
            viewItem = balanceViewItem,
            sendEnabled = uiState.sendEntryEnabled,
            onSendClick = actions.onSendClick,
            onReceiveClick = actions.onReceiveClick,
            onShieldClick = actions.onShieldClick,
            onStackingClicked = actions.onStackingClicked,
            isShowShieldFunds = uiState.isShowShieldFunds,
            isShieldEnabled = isShieldEnabled,
            backupRequired = uiState.backupRequired,
            onSwapClick = actions.onSwapClick,
        )
        TokenBalanceHeaderAlerts(
            balanceViewItem = balanceViewItem,
            uiState = uiState,
            onDismissNetworkFeeWarning = actions.onDismissNetworkFeeWarning,
        )
        VSpacer(height = 16.dp)
    }
}

@Composable
private fun TokenBalanceHeaderAlerts(
    balanceViewItem: BalanceViewItem,
    uiState: TokenBalanceModule.TokenBalanceUiState,
    onDismissNetworkFeeWarning: () -> Unit,
) {
    Column {
        uiState.zcashMigrationRequiredAmount?.let { amount ->
            ZcashMigrationRequiredSection(
                amount = amount,
                amountVisible = balanceViewItem.primaryValue.visible,
                wallet = balanceViewItem.wallet,
            )
        }
        LockedBalanceSection(balanceViewItem, uiState.moneroAwaiting)
        balanceViewItem.warning?.let {
            VSpacer(height = 8.dp)
            TextImportantWarning(
                icon = Res.drawable.ic_attention_20,
                title = it.title.getString(),
                text = it.text.getString(),
            )
        }
        uiState.networkFeeWarning?.let { warningData ->
            TokenNetworkFeeWarningBanner(warningData, onDismiss = onDismissNetworkFeeWarning)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TokenBalanceHeaderTitleRow(
    balanceViewItem: BalanceViewItem,
    uiState: TokenBalanceModule.TokenBalanceUiState,
    onSyncErrorClick: (BalanceViewItem) -> Unit,
    onExcludedInfoClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.size(32.dp),
            contentAlignment = Alignment.Center,
        ) {
            CoinIconWithSyncProgress(
                token = balanceViewItem.wallet.token,
                syncingProgress = balanceViewItem.syncingProgress,
                failedIconVisible = balanceViewItem.failedIconVisible,
                onClickSyncError = { onSyncErrorClick(balanceViewItem) },
            )
        }
        HSpacer(16.dp)
        FlowRow(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = uiState.coinCode,
                color = ComposeAppTheme.colors.textSecondary,
                style = ComposeAppTheme.typography.subhead1,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            uiState.badge?.let { badgeText ->
                Badge(text = badgeText)
            }
            if (uiState.excludedFromTotal) {
                ExcludedFromTotalBadge(onClick = onExcludedInfoClick)
            }
        }
        uiState.stakingStatus?.let { status ->
            HSpacer(8.dp)
            StakingStatusBadge(status = status)
        }
    }
}

@Composable
private fun TokenBalanceHeaderAmounts(
    balanceViewItem: BalanceViewItem,
    uiState: TokenBalanceModule.TokenBalanceUiState,
    secondaryValue: DeemedValue<String>,
    onToggleBalanceVisibility: () -> Unit,
    onClickSubtitle: () -> Unit,
) {
    val hud = rememberHudMessenger()
    Column {
        Text(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {
                        onToggleBalanceVisibility()
                        hud.vibrate()
                    },
                ),
            text = if (balanceViewItem.primaryValue.visible) balanceViewItem.primaryValue.value else "*****",
            color = if (balanceViewItem.primaryValue.dimmed) {
                ComposeAppTheme.colors.textSecondary
            } else {
                ComposeAppTheme.colors.textPrimary
            },
            style = ComposeAppTheme.typography.title2R,
            textAlign = TextAlign.Start,
        )
        VSpacer(height = 6.dp)
        if (balanceViewItem.syncingTextValue != null) {
            val syncedUntilSuffix = balanceViewItem.syncedUntilTextValue?.let { " - $it" }.orEmpty()
            body_grey(
                text = balanceViewItem.syncingTextValue + syncedUntilSuffix,
                maxLines = 1,
            )
        } else {
            Text(
                text = if (balanceViewItem.secondaryValue.visible) secondaryValue.value else "*****",
                color = if (balanceViewItem.secondaryValue.dimmed) {
                    ComposeAppTheme.colors.textSecondaryDimmed
                } else {
                    ComposeAppTheme.colors.textSecondary
                },
                style = ComposeAppTheme.typography.body,
                maxLines = 1,
                modifier = Modifier.clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {
                        if (balanceViewItem.secondaryValue.visible) {
                            onClickSubtitle()
                        }
                    },
                ),
            )
        }
        if (balanceViewItem.exchangeValue.visible) {
            TokenExchangeRateRow(coinCode = uiState.coinCode, balanceViewItem = balanceViewItem)
        }
    }
}

@Composable
private fun TokenExchangeRateRow(
    coinCode: String,
    balanceViewItem: BalanceViewItem,
) {
    val rateUnit = if (balanceViewItem.inSats) "1 sat" else "1$coinCode"
    Column {
        VSpacer(height = 4.dp)
        Row {
            Text(
                text = "$rateUnit = ${balanceViewItem.exchangeValue.value}",
                color = ComposeAppTheme.colors.textSecondary,
                style = ComposeAppTheme.typography.subhead2,
            )
            if (balanceViewItem.displayDiffOptionType != DisplayDiffOptionType.NONE) {
                balanceViewItem.fullDiff.takeIf { it.isNotBlank() }?.let { fullDiff ->
                    val color = diffColor(balanceViewItem.diff)
                    HSpacer(width = 6.dp)
                    BadgeText(
                        text = fullDiff,
                        background = color.copy(alpha = 0.1f),
                        textColor = color,
                    )
                }
            }
        }
    }
}

@Composable
private fun TokenInfoActionRow(
    title: String,
    infoContentDescription: String,
    onInfoClick: () -> Unit,
    trailing: @Composable () -> Unit,
) {
    RowUniversal(verticalPadding = 0.dp) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            subhead2_grey(
                text = title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            HSpacer(4.dp)
            HsIconButton(
                onClick = onInfoClick,
                modifier = Modifier.size(20.dp),
            ) {
                Icon(
                    painter = painterResource(Res.drawable.ic_info_20),
                    contentDescription = infoContentDescription,
                    tint = ComposeAppTheme.colors.iconSecondary,
                )
            }
        }
        HSpacer(8.dp)
        trailing()
    }
}

@Composable
private fun TokenExcludedFromTotalSection(
    onExcludedInfoClick: () -> Unit,
    onIncludeInTotalClick: (() -> Unit)?,
) {
    Column {
        VSpacer(height = 16.dp)
        TokenInfoActionRow(
            title = stringResource(Res.string.balance_not_in_total),
            infoContentDescription = stringResource(Res.string.balance_not_in_total),
            onInfoClick = onExcludedInfoClick,
            trailing = {
                onIncludeInTotalClick?.let { onRestore ->
                    subhead2_brand(
                        text = stringResource(Res.string.balance_include_back),
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .clickable(role = Role.Button, onClick = onRestore),
                    )
                }
            },
        )
        VSpacer(height = 12.dp)
        HorizontalDivider(color = ComposeAppTheme.colors.borderDivider, thickness = 1.dp)
    }
}

@Composable
private fun TokenStakingSection(
    stackingType: StackingType,
    uiState: TokenBalanceModule.TokenBalanceUiState,
    balanceViewItem: BalanceViewItem,
    showTopDivider: Boolean,
) {
    var showInfoSheet by rememberSaveable { mutableStateOf(false) }
    Column {
        if (showTopDivider) {
            VSpacer(height = 21.dp)
            HorizontalDivider(color = ComposeAppTheme.colors.borderDivider, thickness = 1.dp)
        }
        VSpacer(height = 12.dp)
        TokenInfoActionRow(
            title = stringResource(Res.string.staking_unpaid),
            infoContentDescription = stringResource(Res.string.staking_unpaid_info_title),
            onInfoClick = { showInfoSheet = true },
            trailing = {
                uiState.stakingUnpaid?.let { unpaid ->
                    Text(
                        text = if (balanceViewItem.primaryValue.visible) unpaid else "*****",
                        color = if (balanceViewItem.primaryValue.dimmed) {
                            ComposeAppTheme.colors.textSecondary
                        } else {
                            ComposeAppTheme.colors.textPrimary
                        },
                        style = ComposeAppTheme.typography.subhead2,
                        maxLines = 1,
                    )
                } ?: Text(
                    text = "—",
                    color = ComposeAppTheme.colors.textDisabled,
                    style = ComposeAppTheme.typography.subhead2,
                )
            },
        )
        val nextAccrualHours = uiState.hoursUntilNextAccrual
        AnimatedVisibility(
            visible = nextAccrualHours != null,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            val hours = nextAccrualHours ?: return@AnimatedVisibility
            subhead2_brand(
                text = pluralStringResource(Res.plurals.staking_next_accrual_in_hours, hours, hours)
            )
        }
    }
    if (showInfoSheet) {
        val bodyRes = when (stackingType) {
            StackingType.PCASH -> Res.string.staking_unpaid_info_body_pirate
            StackingType.COSANTA -> Res.string.staking_unpaid_info_body_cosanta
            StackingType.WDASH -> Res.string.staking_unpaid_info_body_wdash
        }
        InfoBottomSheet(
            title = stringResource(Res.string.staking_unpaid_info_title),
            text = stringResource(bodyRes),
            onDismiss = { showInfoSheet = false },
        )
    }
}

@Composable
private fun TokenNetworkFeeWarningBanner(
    warningData: TokenBalanceModule.NetworkFeeWarningBannerData,
    onDismiss: () -> Unit,
) {
    Column {
        VSpacer(height = 8.dp)
        val bodyText = buildAnnotatedString {
            val balanceStart = warningData.body.indexOf(warningData.formattedBalance)
            if (balanceStart >= 0) {
                append(warningData.body.substring(0, balanceStart))
                withStyle(SpanStyle(color = ComposeAppTheme.colors.statusWarning)) {
                    append(warningData.formattedBalance)
                }
                append(warningData.body.substring(balanceStart + warningData.formattedBalance.length))
            } else {
                append(warningData.body)
            }
        }
        TextImportantWarning(
            icon = Res.drawable.ic_attention_20,
            title = warningData.title,
            text = bodyText,
            onClose = onDismiss,
        )
    }
}

@Composable
private fun ZcashMigrationRequiredSection(
    amount: String,
    amountVisible: Boolean,
    wallet: Wallet,
) {
    var migrating by remember { mutableStateOf(false) }

    VSpacer(height = 8.dp)
    RowUniversal(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, ComposeAppTheme.colors.statusWarning, RoundedCornerShape(12.dp))
            .padding(horizontal = 16.dp),
        onClick = { migrating = true }
    ) {
        Icon(
            painter = painterResource(Res.drawable.ic_attention_20),
            contentDescription = null,
            tint = ComposeAppTheme.colors.statusWarning
        )
        HSpacer(8.dp)
        subhead2(
            text = stringResource(Res.string.balance_zcash_migration_required),
            color = ComposeAppTheme.colors.statusWarning,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.weight(1f))
        subhead2(
            modifier = Modifier.padding(start = 6.dp),
            text = if (amountVisible) amount else "*****",
            color = ComposeAppTheme.colors.statusWarning,
            maxLines = 1
        )
    }

    if (migrating) {
        koinInject<WalletSendPages>().ZcashMigration(wallet = wallet, onClose = { migrating = false })
    }
}

@Composable
private fun LockedBalanceSection(balanceViewItem: BalanceViewItem, moneroAwaiting: MoneroAwaitingInfo?) {
    // Reset once nothing awaits, so the next receipt does not reopen the sheet by itself.
    var showAwaiting by remember(moneroAwaiting == null) { mutableStateOf(false) }

    LockedBalanceCard(
        available = balanceViewItem.availableValue,
        lockedValues = balanceViewItem.lockedValues,
        onAwaitingInfoClick = { showAwaiting = true },
    )

    if (showAwaiting) {
        moneroAwaiting?.let {
            MoneroAwaitingSheet(balanceViewItem, it, onDismiss = { showAwaiting = false })
        }
    }
}

@Composable
private fun LockedBalanceCard(
    available: DeemedValue<String>?,
    lockedValues: List<LockedValue>,
    onAwaitingInfoClick: () -> Unit,
) {
    if (lockedValues.isEmpty()) return

    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, ComposeAppTheme.colors.borderDefault, RoundedCornerShape(12.dp))
    ) {
        available?.let {
            LockedBalanceCell(
                title = stringResource(Res.string.monero_available),
                lockedAmount = it,
                onInfoClick = null,
            )
            HorizontalDivider(thickness = 1.dp, color = ComposeAppTheme.colors.borderDivider)
        }
        lockedValues.forEach { lockedValue ->
            if (lockedValue.awaitingConfirmations) {
                LockedBalanceCell(
                    title = lockedValue.title.getString(),
                    lockedAmount = lockedValue.coinValue,
                    onInfoClick = onAwaitingInfoClick,
                )
            } else {
                LockedValueCell(lockedValue)
            }
        }
    }
}

@Composable
private fun LockedValueCell(lockedValue: LockedValue) {
    var showInfo by remember { mutableStateOf(false) }

    LockedBalanceCell(
        title = lockedValue.title.getString(),
        lockedAmount = lockedValue.coinValue,
        onInfoClick = { showInfo = true },
    )

    if (showInfo) {
        InfoBottomSheet(
            title = lockedValue.infoTitle.getString(),
            text = lockedValue.info.getString(),
            onDismiss = { showInfo = false }
        )
    }
}

@Preview
@Composable
private fun LockedBalanceCardPreview() {
    val awaiting = { amount: String ->
        LockedValue(
            title = TranslatableString.ResString(Res.string.monero_awaiting_confirmations),
            infoTitle = TranslatableString.ResString(Res.string.monero_awaiting_confirmations),
            info = TranslatableString.ResString(Res.string.monero_awaiting_confirmations),
            coinValue = DeemedValue(amount),
            awaitingConfirmations = true,
        )
    }
    val locked = LockedValue(
        title = TranslatableString.ResString(Res.string.Balance_LockedAmount_Title),
        infoTitle = TranslatableString.ResString(Res.string.Balance_LockedAmount_Title),
        info = TranslatableString.ResString(Res.string.Balance_LockedAmount_Title),
        coinValue = DeemedValue("0.015 BTC"),
    )
    ComposeAppTheme {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            LockedBalanceCard(DeemedValue("70.0 XMR"), listOf(awaiting("30.0 XMR")), onAwaitingInfoClick = {})
            LockedBalanceCard(DeemedValue("0 XMR"), listOf(awaiting("100.0 XMR")), onAwaitingInfoClick = {})
            LockedBalanceCard(available = null, lockedValues = listOf(locked), onAwaitingInfoClick = {})
            // Nothing awaiting: the block is not shown.
            LockedBalanceCard(DeemedValue("100.0 XMR"), lockedValues = emptyList(), onAwaitingInfoClick = {})
        }
    }
}

@Composable
private fun MoneroAwaitingSheet(
    balanceViewItem: BalanceViewItem,
    info: MoneroAwaitingInfo,
    onDismiss: () -> Unit,
) {
    val numberFormatter = koinInject<IAppNumberFormatter>()
    MoneroAwaitingConfirmationsSheet(
        info = info,
        amounts = info.formatAmounts(
            numberFormatter,
            balanceViewItem.wallet.coin.code,
            balanceViewItem.wallet.decimal,
        ),
        balanceHidden = !balanceViewItem.primaryValue.visible,
        onDismiss = onDismiss,
    )
}

@Composable
private fun LockedBalanceCell(
    title: String,
    lockedAmount: DeemedValue<String>,
    onInfoClick: (() -> Unit)?,
) {
    RowUniversal(
        modifier = Modifier
            .padding(horizontal = 16.dp),
    ) {
        subhead2_grey(
            text = title,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        onInfoClick?.let {
            HSpacer(8.dp)
            HsIconButton(
                modifier = Modifier.size(20.dp),
                onClick = it
            ) {
                Icon(
                    painter = painterResource(Res.drawable.ic_info_20),
                    contentDescription = "info button",
                    tint = ComposeAppTheme.colors.iconSecondary
                )
            }
        }
        Spacer(Modifier.weight(1f))
        Text(
            modifier = Modifier.padding(start = 6.dp),
            text = if (lockedAmount.visible) lockedAmount.value else "*****",
            color = if (lockedAmount.dimmed) {
                ComposeAppTheme.colors.textSecondary
            } else {
                ComposeAppTheme.colors.textPrimary
            },
            style = ComposeAppTheme.typography.subhead2,
            maxLines = 1,
        )
    }
}

@Composable
internal fun TokenNotSyncedSection(
    onBlockchainStatusClick: () -> Unit,
    onRetry: () -> Unit,
    showRetry: Boolean,
    hasTransactions: Boolean,
) {
    Column {
        BlockchainStatusButton(onClick = onBlockchainStatusClick)
        VSpacer(12.dp)
        TokenStateCard(title = stringResource(Res.string.token_not_synced_title)) {
            if (hasTransactions) {
                subhead2_grey(text = stringResource(Res.string.token_not_synced_description))
            }
            if (showRetry) {
                TokenRetryButton(onRetry = onRetry)
            }
        }
    }
}

@Composable
internal fun HistoryRescanCard(state: HistoryRescanCardState, onRetry: () -> Unit) = when (state) {
    HistoryRescanCardState.Running -> TokenStateCard(
        title = stringResource(Res.string.rescan_history_in_progress),
        loading = true,
    ) {
        subhead2_grey(text = stringResource(Res.string.rescan_history_in_progress_description))
    }

    is HistoryRescanCardState.Failed -> TokenStateCard(
        title = stringResource(Res.string.rescan_history_failed),
    ) {
        subhead2_grey(text = stringResource(Res.string.balance_sync_error_fixed_source))
        TokenRetryButton(onRetry = onRetry, enabled = state.retryEnabled)
    }
}

@Composable
private fun TokenStateCard(
    title: String,
    loading: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    TextImportant(
        modifier = Modifier.padding(horizontal = 16.dp),
        title = title,
        icon = Res.drawable.ic_attention_24.takeUnless { loading },
        borderColor = ComposeAppTheme.colors.borderDefault,
        backgroundColor = plateBackground(),
        textColor = ComposeAppTheme.colors.textPrimary,
        iconColor = ComposeAppTheme.colors.iconSecondary,
        leading = if (loading) ({ CellSpinner() }) else null,
        content = content,
    )
}

@Composable
private fun TokenRetryButton(onRetry: () -> Unit, enabled: Boolean = true) {
    ButtonSecondary(
        modifier = Modifier.fillMaxWidth(),
        onClick = onRetry,
        enabled = enabled,
        border = BorderStroke(1.dp, ComposeAppTheme.colors.borderDefault),
        buttonColors = SecondaryButtonDefaults.buttonColors(
            backgroundColor = ComposeAppTheme.colors.transparent,
        ),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        content = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(
                    modifier = Modifier.size(20.dp),
                    painter = painterResource(Res.drawable.ic_refresh_20),
                    contentDescription = null,
                    tint = if (enabled) ComposeAppTheme.colors.iconSecondary else ComposeAppTheme.colors.iconDisabled
                )
                HSpacer(8.dp)
                Text(
                    text = stringResource(Res.string.token_not_synced_retry),
                    style = ComposeAppTheme.typography.subhead1,
                    color = if (enabled) ComposeAppTheme.colors.textPrimary else ComposeAppTheme.colors.textDisabled,
                )
            }
        }
    )
}

@Composable
internal fun TokenOfflineSection(
    offlineSince: Long,
    onGoOnline: () -> Unit,
) {
    TokenStateCard(title = stringResource(Res.string.offline_mode_active_title)) {
        subhead2_grey(
            text = stringResource(
                Res.string.offline_mode_active_description,
                DateHelper.getDayAndTime(Date(offlineSince)),
            )
        )
        ButtonSecondary(
            modifier = Modifier.fillMaxWidth(),
            onClick = onGoOnline,
            border = BorderStroke(1.dp, ComposeAppTheme.colors.borderDefault),
            buttonColors = SecondaryButtonDefaults.buttonColors(
                backgroundColor = ComposeAppTheme.colors.transparent,
            ),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            content = {
                subhead1_leah(text = stringResource(Res.string.offline_mode_go_online))
            }
        )
    }
}

// Never auto-open the wallet sync-error sheet while the app is locked: it lives in its
// own Window and would leak wallet UI above the calculator/PIN disguise (deanonymization).
internal fun shouldAutoShowSyncError(failedIconVisible: Boolean, appLocked: Boolean): Boolean =
    failedIconVisible && !appLocked

internal fun shouldShowNotSyncedRetry(failedIconVisible: Boolean, loadFailed: Boolean): Boolean =
    failedIconVisible || loadFailed

// While a sync runs over already loaded transactions, the list itself stays on screen, so the
// only thing left to tell the user is that what they see may be stale.
internal fun shouldShowNotSyncedSection(
    failedIconVisible: Boolean,
    loadFailed: Boolean,
    syncing: Boolean,
    transactions: Map<String, List<TransactionViewItem>>?,
): Boolean =
    shouldShowNotSyncedRetry(failedIconVisible, loadFailed) ||
        (syncing && transactions.hasTransactions())

private fun Map<String, List<TransactionViewItem>>?.hasTransactions(): Boolean =
    this?.values?.any { it.isNotEmpty() } == true

internal enum class TransactionsPlaceholder {
    SearchInProgress, SearchPaused, SearchEmpty, WaitForSync, EmptyList, None
}

// loadFailed wins over a search spinner: a query typed while the read is dead never reaches the
// repository, so its scan state would otherwise hang over a screen that has already given up.
internal fun transactionsPlaceholder(
    searchScanning: Boolean,
    searchPaused: Boolean,
    searchEmptyResult: Boolean,
    loadFailed: Boolean,
    syncing: Boolean,
    transactionsKnown: Boolean,
): TransactionsPlaceholder = when {
    loadFailed -> TransactionsPlaceholder.None
    searchScanning -> TransactionsPlaceholder.SearchInProgress
    searchPaused -> TransactionsPlaceholder.SearchPaused
    searchEmptyResult -> TransactionsPlaceholder.SearchEmpty
    !transactionsKnown || syncing -> TransactionsPlaceholder.WaitForSync
    else -> TransactionsPlaceholder.EmptyList
}

private fun onSyncErrorClicked(
    viewItem: BalanceViewItem,
    viewModel: TokenBalanceViewModel,
    navigation: HSNavigation,
    hud: HudMessenger,
) {
    if (viewItem.notSupportedOnPlatform) {
        hud.showNotSupportedOnPlatform()
        return
    }
    when (val syncErrorDetails = viewModel.getSyncErrorDetails(viewItem)) {
        is BalanceViewModel.SyncError.Dialog -> {
            val wallet = syncErrorDetails.wallet
            val errorMessage = syncErrorDetails.errorMessage

            navigation.showSyncErrorDialog(
                wallet,
                errorMessage,
                syncErrorDetails.isBlockedByProvider,
                syncErrorDetails.isDeviceError
            )
        }

        is BalanceViewModel.SyncError.NetworkNotAvailable -> Unit // We already show this at bottom panel
    }
}

private fun onReceiveClicked(
    viewModel: TokenBalanceViewModel,
    navigation: HSNavigation
) {
    try {
        val wallet = viewModel.getWalletForReceive()
        navigation.slideFromRight(ReceivePage(ReceivePage.Input(wallet)))
    } catch (e: BackupRequiredError) {
        val text = Translator.getString(
            Res.string.ManageAccount_BackupRequired_Description,
            e.account.name,
            e.coinTitle
        )
        navigation.showBackupRequiredDialog(e.account, text)
    }
}

private fun onSwapClicked(
    viewModel: TokenBalanceViewModel,
    navigation: HSNavigation,
    swapPage: HSPage?,
    hud: HudMessenger,
) {
    val backupRequiredAccount = viewModel.backupRequiredAccount()
    if (backupRequiredAccount != null) {
        val text = Translator.getString(
            Res.string.balance_swap_backup_required_description,
            backupRequiredAccount.name
        )
        navigation.showBackupRequiredDialog(backupRequiredAccount, text)
    } else {
        navigation.openOrNotifyUnsupported(swapPage, hud)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShieldingConfirmationSheet(
    confirmation: ShieldingConfirmation,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    TransparentModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        ConfirmationBottomSheet(
            title = stringResource(Res.string.shield_funds),
            text = stringResource(
                Res.string.zcash_shield_confirm_text,
                confirmation.amount,
                confirmation.coins,
                confirmation.fee,
                confirmation.receives,
            ),
            iconPainter = painterResource(Res.drawable.ic_shield_24),
            iconTint = ColorFilter.tint(ComposeAppTheme.colors.statusWarning),
            confirmText = stringResource(Res.string.Button_Confirm),
            cautionType = Caution.Type.Warning,
            cancelText = stringResource(Res.string.Button_Cancel),
            onConfirm = {
                scope.launch {
                    sheetState.hide()
                    onConfirm()
                }
            },
            onClose = {
                scope.launch {
                    sheetState.hide()
                    onDismiss()
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoneroSendPreparationBottomSheet(
    ledgerWallet: Boolean,
    syncInProgress: Boolean,
    error: StringResource?,
    fullWalletRecoveryAvailable: Boolean,
    onSync: () -> Unit,
    onFullWalletRecovery: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    TransparentModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        BottomSheetHeader(
            iconPainter = painterResource(Res.drawable.ic_attention_24),
            iconTint = ColorFilter.tint(ComposeAppTheme.colors.statusWarning),
            title = stringResource(
                if (ledgerWallet) Res.string.hardware_connect_device_to_sync else Res.string.monero_prepare_trezor_title
            ),
            onCloseClick = onDismiss,
        ) {
            MoneroSendPreparationContent(
                ledgerWallet = ledgerWallet,
                syncInProgress = syncInProgress,
                error = error,
                fullWalletRecoveryAvailable = fullWalletRecoveryAvailable,
                onSync = onSync,
                onFullWalletRecovery = onFullWalletRecovery,
                onDismiss = onDismiss,
            )
        }
    }
}

@Composable
private fun MoneroSendPreparationContent(
    ledgerWallet: Boolean,
    syncInProgress: Boolean,
    error: StringResource?,
    fullWalletRecoveryAvailable: Boolean,
    onSync: () -> Unit,
    onFullWalletRecovery: () -> Unit,
    onDismiss: () -> Unit,
) {
    Column {
        if (!ledgerWallet) {
            body_leah(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                text = stringResource(Res.string.monero_prepare_trezor_description),
            )
        }
        error?.let {
            TextImportantWarning(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                text = TranslatableString.ResString(it).getString(),
            )
        }
        MoneroSendPreparationActions(
            syncInProgress = syncInProgress,
            fullWalletRecoveryAvailable = fullWalletRecoveryAvailable,
            onSync = onSync,
            onFullWalletRecovery = onFullWalletRecovery,
            onDismiss = onDismiss,
        )
    }
}

@Composable
private fun MoneroSendPreparationActions(
    syncInProgress: Boolean,
    fullWalletRecoveryAvailable: Boolean,
    onSync: () -> Unit,
    onFullWalletRecovery: () -> Unit,
    onDismiss: () -> Unit,
) {
    val actionUiState = moneroPreparationActionUiState(syncInProgress)
    Column {
        ButtonPrimaryYellow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 12.dp),
            title = stringResource(actionUiState.title),
            onClick = onSync,
            enabled = actionUiState.enabled,
            loadingIndicator = actionUiState.loading,
        )
        ButtonPrimaryTransparent(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            title = stringResource(Res.string.Button_Cancel),
            onClick = onDismiss,
        )
        if (fullWalletRecoveryAvailable) {
            body_leah(
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                text = stringResource(Res.string.monero_full_wallet_recovery_warning),
            )
            ButtonPrimaryTransparent(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                title = stringResource(Res.string.monero_full_wallet_recovery),
                onClick = onFullWalletRecovery,
            )
        }
        VSpacer(32.dp)
    }
}

internal data class MoneroPreparationActionUiState(
    val title: StringResource,
    val enabled: Boolean,
    val loading: Boolean,
)

internal fun moneroPreparationActionUiState(
    syncInProgress: Boolean,
): MoneroPreparationActionUiState = MoneroPreparationActionUiState(
    title = if (syncInProgress) Res.string.monero_updating_with_trezor else Res.string.Button_Retry,
    enabled = !syncInProgress,
    loading = syncInProgress,
)

@Composable
private fun ButtonsRow(
    viewItem: BalanceViewItem,
    sendEnabled: Boolean,
    onSendClick: () -> Unit,
    onReceiveClick: () -> Unit,
    onShieldClick: () -> Unit,
    onStackingClicked: () -> Unit,
    isShowShieldFunds: Boolean,
    isShieldEnabled: Boolean,
    backupRequired: Boolean,
    onSwapClick: () -> Unit,
) {
    val gatedAction = rememberOfflineGatedAction(viewItem.wallet)

    Box(modifier = Modifier.padding(top = 4.dp, bottom = 16.dp)) {
        BalanceActionsRow {
            if (viewItem.isWatchAccount) {
                BalanceActionButton(
                    icon = Res.drawable.ic_arrow_down_left_24,
                    label = stringResource(Res.string.Balance_Address),
                    onClick = onReceiveClick,
                )
                if (viewItem.wallet.isStakingWallet()) {
                    BalanceActionButton(
                        icon = Res.drawable.ic_coins_stacking,
                        label = stringResource(Res.string.staking),
                        onClick = onStackingClicked,
                    )
                }
            } else {
                BalanceActionButton(
                    icon = Res.drawable.ic_arrow_up_right_24,
                    label = stringResource(Res.string.Balance_Send),
                    iconRotation = -90f,
                    onClick = {
                        gatedAction.onClick(sendClickAvailability(viewItem, sendEnabled)) {
                            onSendClick()
                        }
                    },
                    enabled = sendEnabled,
                )
                BalanceActionButton(
                    icon = Res.drawable.ic_arrow_down_left_24,
                    label = stringResource(Res.string.Balance_Receive),
                    dimmed = backupRequired,
                    onClick = onReceiveClick,
                )
                if (viewItem.swapVisible) {
                    BalanceActionButton(
                        icon = Res.drawable.ic_swap_24,
                        label = stringResource(Res.string.Swap),
                        dimmed = backupRequired,
                        onClick = {
                            gatedAction.onClick(swapClickAvailability(viewItem, backupRequired)) { onSwapClick() }
                        },
                        enabled = backupRequired || viewItem.swapAvailability.clickable,
                    )
                }
                if (viewItem.wallet.isStakingWallet()) {
                    BalanceActionButton(
                        icon = Res.drawable.ic_coins_stacking,
                        label = stringResource(Res.string.staking),
                        onClick = onStackingClicked,
                    )
                }
            }
        }
    }
    if (isShowShieldFunds) {
        Column(
            modifier = Modifier.padding(top = 4.dp, bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            ButtonPrimaryYellow(
                modifier = Modifier.fillMaxWidth(),
                title = stringResource(Res.string.shield_funds),
                onClick = onShieldClick,
                enabled = isShieldEnabled,
            )
            body_grey(
                text = stringResource(viewItem.wallet.shieldFeeHint),
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
    gatedAction.Sheet()
}

/** A backup prompt skips the offline gate, but never the platform one. */
internal fun swapClickAvailability(viewItem: BalanceViewItem, backupRequired: Boolean) = when {
    viewItem.swapAvailability == OperationAvailability.NotSupportedOnPlatform ->
        OperationAvailability.NotSupportedOnPlatform
    backupRequired -> OperationAvailability.Available
    else -> viewItem.swapAvailability
}

internal fun sendClickAvailability(viewItem: BalanceViewItem, enabled: Boolean) = when {
    viewItem.sendAvailability == OperationAvailability.NotSupportedOnPlatform ->
        OperationAvailability.NotSupportedOnPlatform
    enabled && viewItem.offline -> OperationAvailability.BlockedOffline
    else -> viewItem.sendAvailability
}

@Composable
private fun StakingStatusBadge(status: TokenBalanceModule.StakingStatus) {
    val (textRes, color) = when (status) {
        TokenBalanceModule.StakingStatus.ACTIVE ->
            Res.string.staking_active to ComposeAppTheme.colors.statusSuccess

        TokenBalanceModule.StakingStatus.INACTIVE ->
            Res.string.staking_inactive to ComposeAppTheme.colors.statusError
    }
    val text = stringResource(textRes)
    val statusCd = stringResource(Res.string.staking_status_cd).format(text)
    BadgeText(
        modifier = Modifier.semantics { contentDescription = statusCd },
        text = text,
        background = color.copy(alpha = 0.1f),
        textColor = color
    )
}

@Composable
private fun HistoryControlsPreview(period: TransactionPeriodUiState, searchActive: Boolean = false) {
    ComposeAppTheme {
        Column(modifier = Modifier.background(ComposeAppTheme.colors.backgroundBase)) {
            HistoryControls(
                uiState = TokenBalanceModule.TokenBalanceUiState(
                    title = "Ethereum",
                    balanceViewItem = null,
                    transactions = emptyMap(),
                    hasHiddenTransactions = false,
                    searchActive = searchActive,
                    searchQuery = if (searchActive) "0x7a2f" else "",
                    period = period,
                ),
                onToggleBalanceVisibility = {},
                onCalendarClick = {},
                onBackToLatest = {},
                onSearchClick = {},
                onSearchClose = {},
                onSearchQueryChange = {},
            )
        }
    }
}

private val PreviewToDatePeriod = TransactionPeriodUiState(
    period = TransactionPeriod(null, LocalDate.of(2026, 11, 12)),
    oldestDate = LocalDate.of(2021, 3, 3),
)

@Preview
@Composable
private fun HistoryControlsNoPeriodPreview() {
    HistoryControlsPreview(TransactionPeriodUiState())
}

@Preview
@Composable
private fun HistoryControlsPeriodPreview() {
    HistoryControlsPreview(
        TransactionPeriodUiState(period = TransactionPeriod(LocalDate.of(2026, 8, 1), LocalDate.of(2026, 8, 28)))
    )
}

@Preview
@Composable
private fun HistoryControlsSearchWithDatePreview() {
    HistoryControlsPreview(PreviewToDatePeriod, searchActive = true)
}

@Preview
@Composable
private fun HistoryRescanCardPreview() {
    ComposeAppTheme {
        Column(
            modifier = Modifier.background(ComposeAppTheme.colors.backgroundBase),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            HistoryRescanCard(HistoryRescanCardState.Running, onRetry = {})
            HistoryRescanCard(HistoryRescanCardState.Failed(retryEnabled = true), onRetry = {})
            HistoryRescanCard(HistoryRescanCardState.Failed(retryEnabled = false), onRetry = {})
        }
    }
}

@Preview
@Composable
private fun TokenInfoActionRowPreview() {
    ComposeAppTheme {
        Column(
            modifier = Modifier
                .background(ComposeAppTheme.colors.backgroundBase)
                .padding(horizontal = 16.dp)
        ) {
            TokenInfoActionRow(
                title = stringResource(Res.string.balance_not_in_total),
                infoContentDescription = stringResource(Res.string.balance_not_in_total),
                onInfoClick = {},
                trailing = {
                    subhead2_brand(text = stringResource(Res.string.balance_include_back))
                },
            )
        }
    }
}

@Preview
@Composable
private fun TokenExcludedFromTotalSectionPreview() {
    ComposeAppTheme {
        Column(
            modifier = Modifier
                .background(ComposeAppTheme.colors.backgroundBase)
                .padding(horizontal = 16.dp)
        ) {
            TokenExcludedFromTotalSection(
                onExcludedInfoClick = {},
                onIncludeInTotalClick = {},
            )
        }
    }
}

@Preview
@Composable
private fun ShieldingConfirmationSheetPreview() {
    ComposeAppTheme {
        ShieldingConfirmationSheet(
            confirmation = ShieldingConfirmation(
                amount = "0.0038 ZEC",
                coins = 3,
                fee = "0.0003 ZEC",
                receives = "0.0035 ZEC",
            ),
            onConfirm = {},
            onDismiss = {},
        )
    }
}
