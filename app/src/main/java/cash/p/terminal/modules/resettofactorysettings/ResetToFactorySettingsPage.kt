package cash.p.terminal.modules.resettofactorysettings

import android.os.Parcelable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavBackStack
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.resources.RateApp_Button_NotNow
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.reset
import cash.p.terminal.resources.reset_backup_card
import cash.p.terminal.resources.reset_card_to_factory_condition_1
import cash.p.terminal.resources.reset_card_to_factory_condition_2
import cash.p.terminal.resources.reset_card_with_backup_to_factory_message
import cash.p.terminal.resources.reset_cards_backup_done_title
import cash.p.terminal.resources.reset_cards_continue_message
import cash.p.terminal.resources.reset_cards_continue_next_message
import cash.p.terminal.resources.reset_cards_interrupted_message
import cash.p.terminal.resources.reset_cards_interrupted_message_last_left
import cash.p.terminal.resources.reset_cards_interrupted_message_two_left
import cash.p.terminal.resources.reset_cards_interrupted_title
import cash.p.terminal.resources.reset_cards_primary_done_title
import cash.p.terminal.resources.reset_to_factory_settings
import cash.p.terminal.resources.skip_and_finish
import cash.p.terminal.resources.unknown_error
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.tangem.ui.HardwareWalletError
import cash.p.terminal.modules.manageaccount.AccountDeletionError
import cash.p.terminal.ui_compose.components.HsCheckbox
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.ButtonPrimaryDefault
import cash.p.terminal.ui_compose.components.ButtonPrimaryRed
import cash.p.terminal.ui_compose.components.CellUniversalLawrenceSection
import cash.p.terminal.ui_compose.components.HsBackButton
import cash.p.terminal.ui_compose.components.RowUniversal
import cash.p.terminal.ui_compose.components.TextImportantWarning
import cash.p.terminal.ui_compose.components.subhead2_leah
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.Account
import cash.p.terminal.feature.wallet.ResetToFactoryResult
import cash.p.terminal.ui_compose.components.rememberHudMessenger
import io.horizontalsystems.core.ui.dialogs.ConfirmationDialogBottomSheet
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.parcelize.Parcelize
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

class ResetToFactorySettingsPage(val input: Input) : HSPage() {
    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel = koinViewModel<ResetToFactorySettingsViewModel>()
        viewModel.account = input.account

        val hudMessenger = rememberHudMessenger()
        AccountDeletionError(viewModel.deletionState)
        LaunchedEffect(Unit) {
            viewModel.errorEvents.collect { error ->
                when (error) {
                    HardwareWalletError.UnknownError -> {
                        hudMessenger.showError(getString(Res.string.unknown_error))
                    }

                    HardwareWalletError.AttestationFailed,
                    HardwareWalletError.CardNotActivated,
                    HardwareWalletError.ErrorInBackupCard,
                    is HardwareWalletError.NeedFactoryReset,
                    HardwareWalletError.WalletsNotCreated -> Unit
                }
            }
        }

        LaunchedEffect(viewModel.closeScreen) {
            if (viewModel.closeScreen) {
                delay(1000)
                navigation.navigateUp()
            }
        }

        LaunchedEffect(viewModel.uiState.value.primaryCardWasReset) {
            if (viewModel.uiState.value.primaryCardWasReset) {
                navigation.setResult(this@ResetToFactorySettingsPage, ResetToFactoryResult(true))
            }
        }

        LaunchedEffect(viewModel.uiState.value.success) {
            if (viewModel.uiState.value.success) {
                viewModel.deleteAccount()
            }
        }

        ResetToFactorySettingsScreen(
            uiState = viewModel.uiState.value,
            navigation = navigation,
            onResetCardClick = viewModel::resetCards
        )

        val isAppLocked by viewModel.isAppLockedFlow.collectAsStateWithLifecycle()
        // The sheet has its own window, which would cover the lock screen.
        if (!isAppLocked) {
            rememberDialogAfterFocus(viewModel.uiState.value.dialog)?.let { dialog ->
                ResetCardsDialogSheet(
                    dialog = dialog,
                    uiState = viewModel.uiState.value,
                    onResetBackupCardClick = viewModel::resetCards,
                    onInterrupt = viewModel::onResetInterrupted,
                    onDismiss = viewModel::onDialogDismissed,
                    onFinishClick = {
                        viewModel.onDialogDismissed()
                        navigation.navigateUpSafely()
                    }
                )
            }
        }
    }

    @Parcelize
    data class Input(val account: Account) : Parcelable
}

@Composable
private fun ResetToFactorySettingsScreen(
    uiState: ResetToFactorySettingsViewUIState,
    navigation: HSNavigation,
    onResetCardClick: () -> Unit
) {
    val confirmations = remember {
        listOf(
            TranslatableString.ResString(Res.string.reset_card_to_factory_condition_1),
            TranslatableString.ResString(Res.string.reset_card_to_factory_condition_2)
        )
    }
    var checkedItems by remember { mutableStateOf(setOf<StringResource>()) }
    Scaffold(
        topBar = {
            AppBar(
                title = stringResource(Res.string.reset_to_factory_settings),
                navigationIcon = { HsBackButton(onClick = { navigation.navigateUpSafely() }) }
            )
        },
        containerColor = ComposeAppTheme.colors.backgroundBase,
    ) {
        Column(
            modifier = Modifier
                .padding(it)
                .fillMaxHeight()
        ) {
            Spacer(Modifier.height(12.dp))
            CellUniversalLawrenceSection(confirmations, showFrame = true) { item ->
                val itemId = item.id
                RowUniversal(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    onClick = {
                        if (!uiState.primaryCardWasReset) {
                            checkedItems = if (itemId in checkedItems) {
                                checkedItems - itemId
                            } else {
                                checkedItems + itemId
                            }
                        }
                    }
                ) {
                    HsCheckbox(
                        checked = itemId in checkedItems,
                        enabled = !uiState.primaryCardWasReset,
                        onCheckedChange = { checked ->
                            checkedItems = if (checked) {
                                checkedItems + itemId
                            } else {
                                checkedItems - itemId
                            }
                        },
                    )
                    Spacer(Modifier.width(16.dp))
                    subhead2_leah(
                        text = item.getString()
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            TextImportantWarning(
                modifier = Modifier.padding(horizontal = 16.dp),
                text = stringResource(Res.string.reset_card_with_backup_to_factory_message)
            )

            val showFinishButton = uiState.primaryCardWasReset
            Spacer(Modifier.weight(1f))
            ButtonPrimaryRed(
                modifier = Modifier
                    .padding(horizontal = 24.dp)
                    .fillMaxWidth(),
                title = stringResource(
                    if (!showFinishButton) {
                        Res.string.reset
                    } else {
                        Res.string.reset_backup_card
                    }
                ),
                onClick = onResetCardClick,
                enabled = uiState.primaryCardWasReset || checkedItems.size == 2
            )
            if (showFinishButton) {
                Spacer(Modifier.height(8.dp))
                ButtonPrimaryDefault(
                    modifier = Modifier
                        .padding(horizontal = 24.dp)
                        .fillMaxWidth(),
                    title = stringResource(Res.string.skip_and_finish),
                    onClick = {
                        navigation.navigateUpSafely()
                    }
                )
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}

/** The SDK keeps its error window open until the user closes it, so wait until this window has the focus again. */
@Composable
private fun rememberDialogAfterFocus(dialog: ResetCardsDialog?): ResetCardsDialog? {
    val windowInfo = LocalWindowInfo.current
    var shownDialog by remember { mutableStateOf<ResetCardsDialog?>(null) }
    LaunchedEffect(dialog, windowInfo) {
        // The previous sheet holds the focus itself, so it has to go first.
        shownDialog = null
        if (dialog != null) {
            snapshotFlow { windowInfo.isWindowFocused }.first { it }
            shownDialog = dialog
        }
    }
    return shownDialog
}

@Composable
private fun ResetCardsDialogSheet(
    dialog: ResetCardsDialog,
    uiState: ResetToFactorySettingsViewUIState,
    onResetBackupCardClick: () -> Unit,
    onInterrupt: () -> Unit,
    onDismiss: () -> Unit,
    onFinishClick: () -> Unit
) {
    val noBackupCardReset = uiState.currentBackupCard == 1
    when (dialog) {
        ResetCardsDialog.ContinueReset -> ConfirmationDialogBottomSheet(
            title = stringResource(
                if (noBackupCardReset) {
                    Res.string.reset_cards_primary_done_title
                } else {
                    Res.string.reset_cards_backup_done_title
                }
            ),
            iconPainter = null,
            warningTitle = null,
            warningText = stringResource(
                if (noBackupCardReset) {
                    Res.string.reset_cards_continue_message
                } else {
                    Res.string.reset_cards_continue_next_message
                }
            ),
            actionButtonTitle = stringResource(Res.string.reset_backup_card),
            transparentButtonTitle = stringResource(Res.string.RateApp_Button_NotNow),
            onCloseClick = onInterrupt,
            onActionButtonClick = onResetBackupCardClick,
            onTransparentButtonClick = onInterrupt
        )

        ResetCardsDialog.InterruptedReset -> ConfirmationDialogBottomSheet(
            title = stringResource(Res.string.reset_cards_interrupted_title),
            iconPainter = null,
            warningTitle = null,
            warningText = stringResource(
                when {
                    !noBackupCardReset -> Res.string.reset_cards_interrupted_message_last_left
                    uiState.backupCards > 1 -> Res.string.reset_cards_interrupted_message_two_left
                    else -> Res.string.reset_cards_interrupted_message
                }
            ),
            actionButtonTitle = stringResource(Res.string.reset_backup_card),
            transparentButtonTitle = stringResource(Res.string.skip_and_finish),
            onCloseClick = onDismiss,
            onActionButtonClick = onResetBackupCardClick,
            onTransparentButtonClick = onFinishClick
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun ResetToFactorySettingsScreenPreview() {
    ComposeAppTheme {
        ResetToFactorySettingsScreen(
            uiState = ResetToFactorySettingsViewUIState(),
            navigation = HSNavigation(NavBackStack()),
            onResetCardClick = {}
        )
    }
}

@Composable
private fun ResetCardsDialogPreview(dialog: ResetCardsDialog, currentBackupCard: Int, backupCards: Int) {
    ComposeAppTheme {
        ResetCardsDialogSheet(
            dialog = dialog,
            uiState = ResetToFactorySettingsViewUIState(
                primaryCardWasReset = true,
                currentBackupCard = currentBackupCard,
                backupCards = backupCards
            ),
            onResetBackupCardClick = {},
            onInterrupt = {},
            onDismiss = {},
            onFinishClick = {}
        )
    }
}

@Preview
@Composable
private fun ContinueResetPrimaryDonePreview() {
    ResetCardsDialogPreview(ResetCardsDialog.ContinueReset, currentBackupCard = 1, backupCards = 1)
}

@Preview
@Composable
private fun ContinueResetBackupDonePreview() {
    ResetCardsDialogPreview(ResetCardsDialog.ContinueReset, currentBackupCard = 2, backupCards = 2)
}

@Preview
@Composable
private fun InterruptedResetOneBackupPreview() {
    ResetCardsDialogPreview(ResetCardsDialog.InterruptedReset, currentBackupCard = 1, backupCards = 1)
}

@Preview
@Composable
private fun InterruptedResetTwoLeftPreview() {
    ResetCardsDialogPreview(ResetCardsDialog.InterruptedReset, currentBackupCard = 1, backupCards = 2)
}

@Preview
@Composable
private fun InterruptedResetLastLeftPreview() {
    ResetCardsDialogPreview(ResetCardsDialog.InterruptedReset, currentBackupCard = 2, backupCards = 2)
}
