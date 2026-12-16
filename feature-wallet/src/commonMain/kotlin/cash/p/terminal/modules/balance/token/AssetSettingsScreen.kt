package cash.p.terminal.modules.balance.token

import cash.p.terminal.resources.ic_arrow_right
import androidx.compose.foundation.layout.PaddingValues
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
import cash.p.terminal.resources.asset_settings_include_in_total
import cash.p.terminal.resources.asset_settings_include_in_total_description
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

data class AssetSettingsUiState(
    val coinCode: String,
    val includedInTotalBalance: Boolean,
    val amlCheckEnabled: Boolean,
    val pricePeriod: DisplayPricePeriod,
    val displayDiffOptionType: DisplayDiffOptionType,
    val isRoundingAmount: Boolean,
    val transactionFiltersEnabled: Boolean,
    val offlineUiState: OfflineModeToggleUiState,
    val creationBlockVisible: Boolean,
    val currentHeightText: String?,
    val includeInTotalEnabled: Boolean = true,
)

data class AssetSettingsCallbacks(
    val onIncludedInTotalBalanceChange: (Boolean) -> Unit,
    val onAmlCheckChange: (Boolean) -> Unit,
    val onPricePeriodChange: (DisplayPricePeriod) -> Unit,
    val onDisplayDiffOptionTypeChange: (DisplayDiffOptionType) -> Unit,
    val onRoundingAmountChange: (Boolean) -> Unit,
    val onAddressPoisoningViewClick: () -> Unit,
    val onTransactionFiltersChange: (Boolean) -> Unit,
    val onConfirmOffline: () -> Unit,
    val onGoOnline: () -> Unit,
    val onOfflineSheetDismiss: () -> Unit,
    val onBack: () -> Unit,
    val onCreationBlockClick: () -> Unit,
    val onSignMessageClick: (() -> Unit)? = null,
)

private enum class AssetSettingsModal {
    AmlInfo,
    PeriodSelector,
    OfflineInfo,
    OfflineConfirm,
}

@Composable
fun AssetSettingsScreen(
    uiState: AssetSettingsUiState,
    callbacks: AssetSettingsCallbacks,
    navigation: HSNavigation,
    modifier: Modifier = Modifier,
    addressSearchRow: (@Composable () -> Unit)? = null,
    historyRescanSection: (@Composable () -> Unit)? = null,
) {
    var activeModal by remember { mutableStateOf<AssetSettingsModal?>(null) }
    val sheetDismiss by rememberUpdatedState(callbacks.onOfflineSheetDismiss)

    LaunchedEffect(uiState.offlineUiState.closeSheet) {
        if (uiState.offlineUiState.closeSheet) {
            if (activeModal == AssetSettingsModal.OfflineConfirm) {
                activeModal = null
            }
            sheetDismiss()
        }
    }

    Scaffold(
        modifier = modifier,
        containerColor = ComposeAppTheme.colors.backgroundBase,
        topBar = {
            AppBar(
                title = stringResource(Res.string.Settings_Title),
                navigationIcon = { HsBackButton(onClick = callbacks.onBack) }
            )
        }
    ) { paddingValues ->
        AssetSettingsBody(
            uiState = uiState,
            callbacks = callbacks,
            paddingValues = paddingValues,
            onOpenModal = { activeModal = it },
            addressSearchRow = addressSearchRow,
            historyRescanSection = historyRescanSection,
        )
    }

    AssetSettingsSheets(
        activeModal = activeModal,
        uiState = uiState,
        callbacks = callbacks,
        navigation = navigation,
        onDismiss = { activeModal = null },
    )
}

@Composable
private fun AssetSettingsBody(
    uiState: AssetSettingsUiState,
    callbacks: AssetSettingsCallbacks,
    paddingValues: PaddingValues,
    onOpenModal: (AssetSettingsModal) -> Unit,
    addressSearchRow: (@Composable () -> Unit)?,
    historyRescanSection: (@Composable () -> Unit)?,
) {
    Column(
        Modifier
            .padding(paddingValues)
            .verticalScroll(rememberScrollState())
            .padding(bottom = 16.dp)
    ) {
        VSpacer(12.dp)
        IncludeInTotalSection(
            coinCode = uiState.coinCode,
            includedInTotalBalance = uiState.includedInTotalBalance,
            enabled = uiState.includeInTotalEnabled,
            onCheckedChange = callbacks.onIncludedInTotalBalanceChange,
        )
        AmlCheckRow(
            enabled = uiState.amlCheckEnabled,
            onToggleChange = callbacks.onAmlCheckChange,
            onInfoClick = { onOpenModal(AssetSettingsModal.AmlInfo) }
        )
        VSpacer(16.dp)
        AssetSettingsPriceSection(uiState, callbacks, onShowPeriodSelector = {
            onOpenModal(AssetSettingsModal.PeriodSelector)
        })
        VSpacer(24.dp)
        CellUniversalLawrenceSection(
            listOf {
                SwitchWithText(
                    text = stringResource(Res.string.transaction_filter),
                    checked = uiState.transactionFiltersEnabled,
                    onCheckedChange = callbacks.onTransactionFiltersChange
                )
            }
        )
        AssetSettingsOfflineAndExtraSections(
            uiState = uiState,
            callbacks = callbacks,
            onOpenModal = onOpenModal,
            addressSearchRow = addressSearchRow,
            historyRescanSection = historyRescanSection,
        )
        VSpacer(32.dp)
    }
}

@Composable
private fun IncludeInTotalSection(
    coinCode: String,
    includedInTotalBalance: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    CellUniversalLawrenceSection(
        listOf {
            SwitchWithText(
                text = stringResource(Res.string.asset_settings_include_in_total),
                checked = includedInTotalBalance,
                enabled = enabled,
                onCheckedChange = onCheckedChange,
            )
        }
    )
    InfoText(
        text = stringResource(
            Res.string.asset_settings_include_in_total_description,
            coinCode,
        ),
    )
    VSpacer(16.dp)
}

@Composable
private fun AssetSettingsPriceSection(
    uiState: AssetSettingsUiState,
    callbacks: AssetSettingsCallbacks,
    onShowPeriodSelector: () -> Unit,
) {
    PriceParametersSection(
        pricePeriod = uiState.pricePeriod,
        displayDiffOptionType = uiState.displayDiffOptionType,
        isRoundingAmount = uiState.isRoundingAmount,
        onPricePeriodClick = onShowPeriodSelector,
        onPercentChangeToggled = { enabled ->
            callbacks.onDisplayDiffOptionTypeChange(
                DisplayDiffOptionType.fromFlags(
                    priceChange = uiState.displayDiffOptionType.hasPriceChange,
                    percentChange = enabled
                )
            )
        },
        onPriceChangeToggled = { enabled ->
            callbacks.onDisplayDiffOptionTypeChange(
                DisplayDiffOptionType.fromFlags(
                    priceChange = enabled,
                    percentChange = uiState.displayDiffOptionType.hasPercentChange
                )
            )
        },
        onRoundingAmountToggled = callbacks.onRoundingAmountChange,
    )
}

@Composable
private fun AssetSettingsOfflineAndExtraSections(
    uiState: AssetSettingsUiState,
    callbacks: AssetSettingsCallbacks,
    onOpenModal: (AssetSettingsModal) -> Unit,
    addressSearchRow: (@Composable () -> Unit)?,
    historyRescanSection: (@Composable () -> Unit)?,
) {
    Column {
        AssetSettingsOfflineSection(
            offlineUiState = uiState.offlineUiState,
            onGoOnline = callbacks.onGoOnline,
            onConfirmOffline = callbacks.onConfirmOffline,
            onOpenModal = onOpenModal,
        )
        VSpacer(24.dp)
        CellUniversalLawrenceSection(
            listOf {
                HsSettingCell(
                    title = stringResource(Res.string.address_poisoning_view),
                    arrowPainter = painterResource(Res.drawable.ic_arrow_right),
                    leadingPainter = painterResource(Res.drawable.ic_flask_20),
                    onClick = callbacks.onAddressPoisoningViewClick
                )
            }
        )
        historyRescanSection?.let { section ->
            VSpacer(12.dp)
            section()
        }
        callbacks.onSignMessageClick?.let { onClick ->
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
        if (uiState.creationBlockVisible) {
            AssetSettingsCreationBlockSection(
                currentHeightText = uiState.currentHeightText,
                onCreationBlockClick = callbacks.onCreationBlockClick,
                addressSearchRow = addressSearchRow,
            )
        }
    }
}

@Composable
private fun AssetSettingsOfflineSection(
    offlineUiState: OfflineModeToggleUiState,
    onGoOnline: () -> Unit,
    onConfirmOffline: () -> Unit,
    onOpenModal: (AssetSettingsModal) -> Unit,
) {
    Column {
        VSpacer(24.dp)
        CellUniversalLawrenceSection(
            listOf {
                SwitchWithText(
                    text = stringResource(Res.string.offline_mode_title),
                    checked = offlineUiState.offline,
                    onCheckedChange = { checked ->
                        when {
                            !checked -> onGoOnline()
                            offlineUiState.confirmationRequired -> onOpenModal(AssetSettingsModal.OfflineConfirm)
                            else -> onConfirmOffline()
                        }
                    },
                    extraIcon = {
                        InfoIconButton(
                            onClick = { onOpenModal(AssetSettingsModal.OfflineInfo) },
                            modifier = Modifier.padding(end = 8.dp),
                        )
                    }
                )
            }
        )
        InfoText(text = offlineUiState.description)
    }
}

@Composable
private fun AssetSettingsCreationBlockSection(
    currentHeightText: String?,
    onCreationBlockClick: () -> Unit,
    addressSearchRow: (@Composable () -> Unit)?,
) {
    Column {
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
}

@Composable
private fun AssetSettingsSheets(
    activeModal: AssetSettingsModal?,
    uiState: AssetSettingsUiState,
    callbacks: AssetSettingsCallbacks,
    navigation: HSNavigation,
    onDismiss: () -> Unit,
) {
    when (activeModal) {
        AssetSettingsModal.AmlInfo -> AmlCheckInfoBottomSheet(
            onPremiumSettingsClick = {
                onDismiss()
                navigation.slideFromRight(PremiumSettingsPage())
            },
            onLaterClick = onDismiss,
            onDismiss = onDismiss
        )

        AssetSettingsModal.PeriodSelector -> AlertGroup(
            title = Res.string.display_options_price_period,
            select = Select(uiState.pricePeriod, DisplayPricePeriod.entries),
            onSelect = { selected ->
                callbacks.onPricePeriodChange(selected)
                onDismiss()
            },
            onDismiss = onDismiss
        )

        AssetSettingsModal.OfflineInfo -> OfflineModeInfoBottomSheet(onDismiss = onDismiss)

        AssetSettingsModal.OfflineConfirm -> OfflineModeConfirmationBottomSheet(
            blockchainName = uiState.offlineUiState.blockchainName,
            isZcash = uiState.offlineUiState.isZcash,
            members = uiState.offlineUiState.members,
            inProgress = uiState.offlineUiState.inProgress,
            onConfirm = callbacks.onConfirmOffline,
            onDismiss = onDismiss
        )

        null -> Unit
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
