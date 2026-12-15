package cash.p.terminal.modules.balance.token

import cash.p.terminal.resources.ic_arrow_right
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.modules.balance.token.TokenBalanceModule.HistoryRescanRowState
import cash.p.terminal.modules.displayoptions.DisplayDiffOptionType
import cash.p.terminal.modules.displayoptions.DisplayPricePeriod
import cash.p.terminal.modules.displayoptions.PriceParametersSection
import cash.p.terminal.modules.offline.OfflineModeConfirmationBottomSheet
import cash.p.terminal.modules.offline.OfflineModeInfoBottomSheet
import cash.p.terminal.modules.offline.OfflineModeToggleUiState
import cash.p.terminal.modules.premium.settings.PremiumSettingsPage
import cash.p.terminal.modules.transactions.AmlCheckInfoBottomSheet
import cash.p.terminal.modules.transactions.AmlCheckRow
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Restore_BirthdayHeight
import cash.p.terminal.resources.Settings_Title
import cash.p.terminal.resources.address_poisoning_view
import cash.p.terminal.resources.display_options_price_period
import cash.p.terminal.resources.ic_flask_20
import cash.p.terminal.resources.ic_rescan_24
import cash.p.terminal.resources.offline_mode_title
import cash.p.terminal.resources.rescan_data_section
import cash.p.terminal.resources.rescan_history
import cash.p.terminal.resources.rescan_history_awaiting_sync
import cash.p.terminal.resources.rescan_history_description
import cash.p.terminal.resources.rescan_in_progress
import cash.p.terminal.resources.rescan_offline
import cash.p.terminal.resources.sign_message_title
import cash.p.terminal.resources.transaction_filter
import cash.p.terminal.ui_compose.Select
import cash.p.terminal.ui_compose.components.AlertGroup
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.CellSpinner
import cash.p.terminal.ui_compose.components.CellUniversalLawrenceSection
import cash.p.terminal.ui_compose.components.HsBackButton
import cash.p.terminal.ui_compose.components.HsSettingCell
import cash.p.terminal.ui_compose.components.InfoIconButton
import cash.p.terminal.ui_compose.components.InfoText
import cash.p.terminal.ui_compose.components.SwitchWithText
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun AssetSettingsScreen(
    amlCheckEnabled: Boolean,
    onAmlCheckChange: (Boolean) -> Unit,
    pricePeriod: DisplayPricePeriod,
    displayDiffOptionType: DisplayDiffOptionType,
    isRoundingAmount: Boolean,
    onPricePeriodChange: (DisplayPricePeriod) -> Unit,
    onDisplayDiffOptionTypeChange: (DisplayDiffOptionType) -> Unit,
    onRoundingAmountChange: (Boolean) -> Unit,
    onAddressPoisoningViewClick: () -> Unit,
    transactionFiltersEnabled: Boolean,
    onTransactionFiltersChange: (Boolean) -> Unit,
    offlineUiState: OfflineModeToggleUiState,
    onConfirmOffline: () -> Unit,
    onGoOnline: () -> Unit,
    onOfflineSheetDismiss: () -> Unit,
    navigation: HSNavigation,
    onBack: () -> Unit,
    creationBlockVisible: Boolean,
    currentHeightText: String?,
    onCreationBlockClick: () -> Unit,
    addressSearchRow: (@Composable () -> Unit)? = null,
    onSignMessageClick: (() -> Unit)? = null,
    historyRescanSection: (@Composable () -> Unit)? = null,
) {
    var showAmlInfoSheet by remember { mutableStateOf(false) }
    var showPeriodSelector by remember { mutableStateOf(false) }
    var showOfflineInfoSheet by remember { mutableStateOf(false) }
    var showOfflineConfirmSheet by remember { mutableStateOf(false) }

    val sheetDismiss by rememberUpdatedState(onOfflineSheetDismiss)

    LaunchedEffect(offlineUiState.closeSheet) {
        if (offlineUiState.closeSheet) {
            showOfflineConfirmSheet = false
            sheetDismiss()
        }
    }

    Scaffold(
        containerColor = ComposeAppTheme.colors.backgroundBase,
        topBar = {
            AppBar(
                title = stringResource(Res.string.Settings_Title),
                navigationIcon = { HsBackButton(onClick = onBack) }
            )
        }
    ) { paddingValues ->
        Column(
            Modifier
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 16.dp)
        ) {
            VSpacer(12.dp)
            AmlCheckRow(
                enabled = amlCheckEnabled,
                onToggleChange = onAmlCheckChange,
                onInfoClick = { showAmlInfoSheet = true }
            )
            VSpacer(16.dp)

            PriceParametersSection(
                pricePeriod = pricePeriod,
                displayDiffOptionType = displayDiffOptionType,
                isRoundingAmount = isRoundingAmount,
                onPricePeriodClick = { showPeriodSelector = true },
                onPercentChangeToggled = { enabled ->
                    onDisplayDiffOptionTypeChange(
                        DisplayDiffOptionType.fromFlags(
                            priceChange = displayDiffOptionType.hasPriceChange,
                            percentChange = enabled
                        )
                    )
                },
                onPriceChangeToggled = { enabled ->
                    onDisplayDiffOptionTypeChange(
                        DisplayDiffOptionType.fromFlags(
                            priceChange = enabled,
                            percentChange = displayDiffOptionType.hasPercentChange
                        )
                    )
                },
                onRoundingAmountToggled = onRoundingAmountChange,
            )
            VSpacer(24.dp)
            CellUniversalLawrenceSection(
                listOf {
                    SwitchWithText(
                        text = stringResource(Res.string.transaction_filter),
                        checked = transactionFiltersEnabled,
                        onCheckedChange = onTransactionFiltersChange
                    )
                }
            )
            VSpacer(24.dp)
            CellUniversalLawrenceSection(
                listOf {
                    SwitchWithText(
                        text = stringResource(Res.string.offline_mode_title),
                        checked = offlineUiState.offline,
                        onCheckedChange = { checked ->
                            when {
                                !checked -> onGoOnline()
                                offlineUiState.confirmationRequired -> showOfflineConfirmSheet = true
                                else -> onConfirmOffline()
                            }
                        },
                        extraIcon = {
                            InfoIconButton(
                                onClick = { showOfflineInfoSheet = true },
                                modifier = Modifier.padding(end = 8.dp),
                            )
                        }
                    )
                }
            )
            InfoText(text = offlineUiState.description)
            VSpacer(24.dp)
            CellUniversalLawrenceSection(
                listOf {
                    HsSettingCell(
                        title = stringResource(Res.string.address_poisoning_view),
                        arrowPainter = painterResource(Res.drawable.ic_arrow_right),
                        leadingPainter = painterResource(Res.drawable.ic_flask_20),
                        onClick = onAddressPoisoningViewClick
                    )
                }
            )
            historyRescanSection?.let { section ->
                VSpacer(12.dp)
                section()
            }
            onSignMessageClick?.let { onClick ->
                VSpacer(24.dp)
                CellUniversalLawrenceSection(
                    listOf {
                        HsSettingCell(
                            title = stringResource(Res.string.sign_message_title),
                            arrowPainter = painterResource(Res.drawable.ic_arrow_right),
                            onClick = onClick
                        )
                    }
                )
            }
            if (creationBlockVisible) {
                VSpacer(24.dp)
                CellUniversalLawrenceSection(
                    listOfNotNull<@Composable () -> Unit>(
                        {
                            HsSettingCell(
                                title = stringResource(Res.string.Restore_BirthdayHeight),
                                arrowPainter = painterResource(Res.drawable.ic_arrow_right),
                                value = currentHeightText,
                                onClick = onCreationBlockClick
                            )
                        },
                        addressSearchRow,
                    )
                )
            }
            VSpacer(32.dp)
        }
    }

    if (showAmlInfoSheet) {
        AmlCheckInfoBottomSheet(
            onPremiumSettingsClick = {
                showAmlInfoSheet = false
                navigation.slideFromRight(PremiumSettingsPage())
            },
            onLaterClick = { showAmlInfoSheet = false },
            onDismiss = { showAmlInfoSheet = false }
        )
    }

    if (showPeriodSelector) {
        AlertGroup(
            title = Res.string.display_options_price_period,
            select = Select(pricePeriod, DisplayPricePeriod.entries),
            onSelect = { selected ->
                onPricePeriodChange(selected)
                showPeriodSelector = false
            },
            onDismiss = { showPeriodSelector = false }
        )
    }

    if (showOfflineInfoSheet) {
        OfflineModeInfoBottomSheet(onDismiss = { showOfflineInfoSheet = false })
    }

    if (showOfflineConfirmSheet) {
        OfflineModeConfirmationBottomSheet(
            blockchainName = offlineUiState.blockchainName,
            isZcash = offlineUiState.isZcash,
            members = offlineUiState.members,
            inProgress = offlineUiState.inProgress,
            onConfirm = onConfirmOffline,
            onDismiss = { showOfflineConfirmSheet = false }
        )
    }
}

@Composable
internal fun HistoryRescanSection(
    row: HistoryRescanRowState,
    blockchainName: String,
    onClick: () -> Unit,
) {
    InfoText(text = stringResource(Res.string.rescan_data_section).uppercase(), paddingBottom = 8.dp)
    CellUniversalLawrenceSection {
        if (row == HistoryRescanRowState.Running) {
            HsSettingCell(
                title = Res.string.rescan_in_progress,
                icon = Res.drawable.ic_rescan_24,
                trailing = { CellSpinner() },
            )
        } else {
            val available = row == HistoryRescanRowState.Available
            HsSettingCell(
                title = Res.string.rescan_history,
                icon = Res.drawable.ic_rescan_24,
                onClick = onClick.takeIf { available },
                enabled = available,
            )
        }
    }
    InfoText(
        text = when (row) {
            HistoryRescanRowState.Available, HistoryRescanRowState.Running ->
                stringResource(Res.string.rescan_history_description, blockchainName)
            HistoryRescanRowState.AwaitingSync -> stringResource(Res.string.rescan_history_awaiting_sync)
            HistoryRescanRowState.Offline -> stringResource(Res.string.rescan_offline)
        }
    )
}

@Preview
@Composable
private fun HistoryRescanSectionPreview() {
    ComposeAppTheme {
        Column {
            HistoryRescanRowState.entries.forEach {
                HistoryRescanSection(row = it, blockchainName = "Ethereum", onClick = {})
            }
        }
    }
}
