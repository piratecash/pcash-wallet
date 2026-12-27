package cash.p.terminal.tangem.ui.importwallet

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.resources.Button_Done
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.coin_placeholder
import cash.p.terminal.resources.ic_check_24
import cash.p.terminal.resources.tangem_import_finish_delete
import cash.p.terminal.resources.tangem_import_list_last_separator
import cash.p.terminal.resources.tangem_import_verify_backup_cards_count
import cash.p.terminal.resources.tangem_import_verify_delete_checkbox
import cash.p.terminal.resources.tangem_import_verify_delete_checkbox_passphrase
import cash.p.terminal.resources.tangem_import_verify_delete_subtitle
import cash.p.terminal.resources.tangem_import_verify_delete_title
import cash.p.terminal.resources.tangem_import_verify_delete_warning_all_supported
import cash.p.terminal.resources.tangem_import_verify_delete_warning_passphrase
import cash.p.terminal.resources.tangem_import_verify_delete_warning_passphrase_with_unsupported
import cash.p.terminal.resources.tangem_import_verify_delete_warning_with_unsupported
import cash.p.terminal.resources.tangem_import_verify_keep_subtitle_all_supported
import cash.p.terminal.resources.tangem_import_verify_keep_subtitle_with_unsupported
import cash.p.terminal.resources.tangem_import_verify_keep_title
import cash.p.terminal.resources.tangem_import_verify_matched_subtitle
import cash.p.terminal.resources.tangem_import_verify_matched_title
import cash.p.terminal.resources.tangem_import_verify_networks_count
import cash.p.terminal.resources.tangem_import_verify_section_header
import cash.p.terminal.resources.tangem_import_verify_software_wallet_header
import cash.p.terminal.resources.tangem_import_verify_unsupported_header
import cash.p.terminal.resources.tangem_import_verify_unsupported_helper
import cash.p.terminal.resources.tangem_import_warning_title
import cash.p.terminal.tangem.domain.usecase.UnsupportedAssetItem
import cash.p.terminal.ui_compose.components.BadgeBase
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.ButtonsGroupWithShade
import cash.p.terminal.ui_compose.components.CellUniversalLawrenceSection
import cash.p.terminal.ui_compose.components.HSpacer
import cash.p.terminal.ui_compose.components.HeaderText
import cash.p.terminal.ui_compose.components.HsCheckbox
import cash.p.terminal.ui_compose.components.HsImageCircle
import cash.p.terminal.ui_compose.components.HsRadioButton
import cash.p.terminal.ui_compose.components.InfoText
import cash.p.terminal.ui_compose.components.RowUniversal
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.body_leah
import cash.p.terminal.ui_compose.components.micro_grey
import cash.p.terminal.ui_compose.components.subhead1_grey
import cash.p.terminal.ui_compose.components.subhead2_grey
import cash.p.terminal.ui_compose.components.subhead2_leah
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.coinImageUrl
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import java.math.BigDecimal

@Composable
internal fun TangemImportVerifyScreen(
    uiState: TangemImportUiState,
    formatBalance: (BigDecimal, UnsupportedAssetItem) -> String,
    onDeleteSourceWalletSelect: (Boolean) -> Unit,
    onSeedBackedUpConfirmedChange: (Boolean) -> Unit,
    onFinishClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val unsupportedNames = formatUnsupportedNames(
        items = uiState.unsupportedAssets,
        lastSeparator = stringResource(Res.string.tangem_import_list_last_separator),
    )

    Column(modifier = modifier.fillMaxSize()) {
        TangemImportVerifyScrollBody(
            uiState = uiState,
            unsupportedNames = unsupportedNames,
            formatBalance = formatBalance,
            onDeleteSourceWalletSelect = onDeleteSourceWalletSelect,
            onSeedBackedUpConfirmedChange = onSeedBackedUpConfirmedChange,
            modifier = Modifier.weight(1f),
        )

        ButtonsGroupWithShade {
            ButtonPrimaryYellow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                title = if (uiState.deleteSourceWallet) {
                    stringResource(Res.string.tangem_import_finish_delete)
                } else {
                    stringResource(Res.string.Button_Done)
                },
                enabled = uiState.finishEnabled,
                loadingIndicator = uiState.isBusy,
                onClick = onFinishClick,
            )
        }
    }
}

@Composable
private fun TangemImportVerifyScrollBody(
    uiState: TangemImportUiState,
    unsupportedNames: String,
    formatBalance: (BigDecimal, UnsupportedAssetItem) -> String,
    onDeleteSourceWalletSelect: (Boolean) -> Unit,
    onSeedBackedUpConfirmedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()),
    ) {
        VerificationSummarySection(
            verifiedNetworksCount = uiState.verifiedNetworksCount,
            verifiedBackupCardsCount = uiState.verifiedBackupCardsCount,
        )
        if (uiState.unsupportedAssets.isNotEmpty()) {
            VSpacer(16.dp)
            UnsupportedAssetsSection(
                items = uiState.unsupportedAssets,
                formatBalance = formatBalance,
            )
        } else {
            VSpacer(20.dp)
        }
        SourceWalletChoiceSection(
            accountName = uiState.accountName,
            unsupportedNames = unsupportedNames,
            deleteSourceWallet = uiState.deleteSourceWallet,
            onDeleteSourceWalletSelect = onDeleteSourceWalletSelect,
        )
        if (uiState.deleteSourceWallet) {
            VSpacer(12.dp)
            DeleteConfirmationSection(
                hasPassphrase = uiState.hasPassphrase,
                unsupportedNames = unsupportedNames,
                confirmed = uiState.seedBackedUpConfirmed,
                onConfirmedChange = onSeedBackedUpConfirmedChange,
            )
        }
        VSpacer(36.dp)
    }
}

@Composable
private fun VerificationSummarySection(
    verifiedNetworksCount: Int,
    verifiedBackupCardsCount: Int,
) {
    val networksText = pluralStringResource(
        Res.plurals.tangem_import_verify_networks_count,
        verifiedNetworksCount,
        verifiedNetworksCount,
    )
    val backupsText = pluralStringResource(
        Res.plurals.tangem_import_verify_backup_cards_count,
        verifiedBackupCardsCount,
        verifiedBackupCardsCount,
    )

    HeaderText(text = stringResource(Res.string.tangem_import_verify_section_header))
    CellUniversalLawrenceSection {
        RowUniversal(modifier = Modifier.padding(horizontal = 16.dp)) {
            Icon(
                painter = painterResource(Res.drawable.ic_check_24),
                contentDescription = null,
                tint = ComposeAppTheme.colors.statusSuccess,
                modifier = Modifier.size(24.dp),
            )
            HSpacer(16.dp)
            Column {
                body_leah(text = stringResource(Res.string.tangem_import_verify_matched_title))
                VSpacer(2.dp)
                subhead2_grey(
                    text = stringResource(
                        Res.string.tangem_import_verify_matched_subtitle,
                        networksText,
                        backupsText,
                    ),
                )
            }
        }
    }
}

@Composable
private fun UnsupportedAssetsSection(
    items: List<UnsupportedAssetItem>,
    formatBalance: (BigDecimal, UnsupportedAssetItem) -> String,
) {
    HeaderText(text = stringResource(Res.string.tangem_import_verify_unsupported_header))
    CellUniversalLawrenceSection(items = items) { item ->
        RowUniversal(modifier = Modifier.padding(horizontal = 16.dp)) {
            HsImageCircle(
                modifier = Modifier.size(32.dp),
                url = coinImageUrl(item.coinUid),
                placeholder = Res.drawable.coin_placeholder,
            )
            HSpacer(16.dp)
            Column(modifier = Modifier.weight(1f)) {
                body_leah(
                    text = item.coinName,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                item.badge?.takeIf { it.isNotBlank() }?.let { badge ->
                    VSpacer(2.dp)
                    BadgeBase(
                        background = ComposeAppTheme.colors.badgeBackground,
                        content = { micro_grey(text = badge) },
                    )
                }
            }
            HSpacer(12.dp)
            val balanceText = item.balanceTotal?.let { formatBalance(it, item) } ?: item.coinCode
            subhead1_grey(
                text = balanceText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
    InfoText(text = stringResource(Res.string.tangem_import_verify_unsupported_helper))
}

@Composable
private fun SourceWalletChoiceSection(
    accountName: String,
    unsupportedNames: String,
    deleteSourceWallet: Boolean,
    onDeleteSourceWalletSelect: (Boolean) -> Unit,
) {
    HeaderText(
        text = stringResource(Res.string.tangem_import_verify_software_wallet_header, accountName),
    )
    CellUniversalLawrenceSection(
        listOf(
            {
                RadioChoiceRow(
                    selected = !deleteSourceWallet,
                    title = stringResource(Res.string.tangem_import_verify_keep_title),
                    subtitle = if (unsupportedNames.isNotEmpty()) {
                        stringResource(
                            Res.string.tangem_import_verify_keep_subtitle_with_unsupported,
                            unsupportedNames,
                        )
                    } else {
                        stringResource(Res.string.tangem_import_verify_keep_subtitle_all_supported)
                    },
                    onClick = { onDeleteSourceWalletSelect(false) },
                )
            },
            {
                RadioChoiceRow(
                    selected = deleteSourceWallet,
                    title = stringResource(Res.string.tangem_import_verify_delete_title),
                    subtitle = stringResource(Res.string.tangem_import_verify_delete_subtitle),
                    onClick = { onDeleteSourceWalletSelect(true) },
                )
            },
        ),
    )
}

@Composable
private fun RadioChoiceRow(
    selected: Boolean,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    RowUniversal(
        modifier = Modifier.padding(horizontal = 16.dp),
        onClick = onClick,
    ) {
        HsRadioButton(
            modifier = Modifier.size(24.dp),
            selected = selected,
            onClick = onClick,
        )
        HSpacer(16.dp)
        Column {
            body_leah(text = title)
            VSpacer(4.dp)
            subhead2_grey(text = subtitle)
        }
    }
}

@Composable
private fun DeleteConfirmationSection(
    hasPassphrase: Boolean,
    unsupportedNames: String,
    confirmed: Boolean,
    onConfirmedChange: (Boolean) -> Unit,
) {
    val warningText = when {
        hasPassphrase && unsupportedNames.isNotEmpty() -> {
            stringResource(
                Res.string.tangem_import_verify_delete_warning_passphrase_with_unsupported,
                unsupportedNames,
            )
        }

        hasPassphrase -> {
            stringResource(Res.string.tangem_import_verify_delete_warning_passphrase)
        }

        unsupportedNames.isNotEmpty() -> {
            stringResource(
                Res.string.tangem_import_verify_delete_warning_with_unsupported,
                unsupportedNames,
            )
        }

        else -> {
            stringResource(Res.string.tangem_import_verify_delete_warning_all_supported)
        }
    }
    val checkboxText = if (hasPassphrase) {
        stringResource(Res.string.tangem_import_verify_delete_checkbox_passphrase)
    } else {
        stringResource(Res.string.tangem_import_verify_delete_checkbox)
    }
    val checkboxShape = RoundedCornerShape(12.dp)

    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
        TangemImportAttentionCallout(
            title = stringResource(Res.string.tangem_import_warning_title),
            text = warningText,
            isError = hasPassphrase,
        )
        VSpacer(12.dp)
        RowUniversal(
            modifier = Modifier
                .fillMaxWidth()
                .clip(checkboxShape)
                .border(1.dp, ComposeAppTheme.colors.borderDefault, checkboxShape)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            onClick = { onConfirmedChange(!confirmed) },
        ) {
            HsCheckbox(
                checked = confirmed,
                onCheckedChange = onConfirmedChange,
            )
            HSpacer(12.dp)
            subhead2_leah(text = checkboxText)
        }
    }
}

internal fun formatUnsupportedNames(
    items: List<UnsupportedAssetItem>,
    lastSeparator: String,
): String {
    val distinctNames = items.map { item ->
        val variant = item.badge?.takeIf { it.isNotBlank() }
        if (variant != null) "${item.blockchainName} ($variant)" else item.blockchainName
    }.distinct()
    return when (distinctNames.size) {
        0 -> ""
        1 -> distinctNames.first()
        2 -> "${distinctNames[0]}$lastSeparator${distinctNames[1]}"
        else -> "${distinctNames.dropLast(1).joinToString(", ")}$lastSeparator${distinctNames.last()}"
    }
}

@Preview(showBackground = true)
@Composable
private fun TangemImportVerifyWithUnsupportedPreview() {
    ComposeAppTheme(darkTheme = true) {
        Box(modifier = Modifier.background(ComposeAppTheme.colors.backgroundBase)) {
            TangemImportVerifyScreen(
                uiState = TangemImportUiState(
                    isLoading = false,
                    step = TangemImportStep.VERIFY_AND_CHOOSE,
                    accountName = "Кошелёк 1",
                    hasPassphrase = true,
                    verifiedNetworksCount = 11,
                    verifiedBackupCardsCount = 1,
                    unsupportedAssets = listOf(
                        UnsupportedAssetItem(
                            tokenQueryId = "monero|native",
                            blockchainName = "Monero",
                            coinName = "Monero",
                            coinCode = "XMR",
                            coinUid = "monero",
                            badge = null,
                            balanceTotal = BigDecimal("1.2"),
                        ),
                        UnsupportedAssetItem(
                            tokenQueryId = "solana|native",
                            blockchainName = "Solana",
                            coinName = "Solana",
                            coinCode = "SOL",
                            coinUid = "solana",
                            badge = null,
                            balanceTotal = BigDecimal("2.1"),
                        ),
                    ),
                    deleteSourceWallet = true,
                ),
                formatBalance = { amount, item -> "${amount.toPlainString()} ${item.coinCode}" },
                onDeleteSourceWalletSelect = {},
                onSeedBackedUpConfirmedChange = {},
                onFinishClick = {},
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun TangemImportVerifyAllSupportedPreview() {
    ComposeAppTheme(darkTheme = true) {
        Box(modifier = Modifier.background(ComposeAppTheme.colors.backgroundBase)) {
            TangemImportVerifyScreen(
                uiState = TangemImportUiState(
                    isLoading = false,
                    step = TangemImportStep.VERIFY_AND_CHOOSE,
                    accountName = "Кошелёк 1",
                    verifiedNetworksCount = 11,
                    verifiedBackupCardsCount = 1,
                    unsupportedAssets = emptyList(),
                    deleteSourceWallet = false,
                ),
                formatBalance = { amount, item -> "${amount.toPlainString()} ${item.coinCode}" },
                onDeleteSourceWalletSelect = {},
                onSeedBackedUpConfirmedChange = {},
                onFinishClick = {},
            )
        }
    }
}
