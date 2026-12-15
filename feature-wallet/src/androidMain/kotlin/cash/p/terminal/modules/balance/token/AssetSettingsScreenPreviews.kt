package cash.p.terminal.modules.balance.token

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import androidx.navigation3.runtime.NavBackStack
import cash.p.terminal.modules.displayoptions.DisplayDiffOptionType
import cash.p.terminal.modules.displayoptions.DisplayPricePeriod
import cash.p.terminal.modules.offline.OfflineModeToggleUiState
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.ui_compose.theme.ComposeAppTheme

@Preview
@Composable
private fun AssetSettingsScreenPreview() {
    PreviewAssetSettingsScreen(includedInTotalBalance = true)
}

@Preview
@Composable
private fun AssetSettingsScreenExcludedPreview() {
    PreviewAssetSettingsScreen(includedInTotalBalance = false)
}

@Composable
private fun PreviewAssetSettingsScreen(includedInTotalBalance: Boolean) {
    ComposeAppTheme {
        AssetSettingsScreen(
            uiState = AssetSettingsUiState(
                coinCode = "ETH",
                includedInTotalBalance = includedInTotalBalance,
                amlCheckEnabled = true,
                pricePeriod = DisplayPricePeriod.ONE_DAY,
                displayDiffOptionType = DisplayDiffOptionType.BOTH,
                isRoundingAmount = false,
                transactionFiltersEnabled = false,
                offlineUiState = OfflineModeToggleUiState(description = "Ethereum, USDT"),
                creationBlockVisible = true,
                currentHeightText = "2477000",
            ),
            callbacks = AssetSettingsCallbacks(
                onIncludedInTotalBalanceChange = {},
                onAmlCheckChange = {},
                onPricePeriodChange = {},
                onDisplayDiffOptionTypeChange = {},
                onRoundingAmountChange = {},
                onAddressPoisoningViewClick = {},
                onTransactionFiltersChange = {},
                onConfirmOffline = {},
                onGoOnline = {},
                onOfflineSheetDismiss = {},
                onBack = {},
                onCreationBlockClick = {},
            ),
            navigation = HSNavigation(NavBackStack()),
        )
    }
}
