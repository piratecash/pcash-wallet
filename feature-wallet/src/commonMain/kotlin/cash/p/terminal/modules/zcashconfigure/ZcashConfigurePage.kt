package cash.p.terminal.modules.zcashconfigure

import cash.p.terminal.ui_compose.components.SheetButtons
import io.horizontalsystems.core.common.CommonParcelable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import cash.p.terminal.modules.enablecoin.restoresettings.TokenConfig
import cash.p.terminal.modules.moneroconfigure.BirthdayHeightAppBar
import cash.p.terminal.modules.moneroconfigure.ScreenBackHandler
import cash.p.terminal.navigation.DesktopPresentation
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.ui.compose.components.RestoreHeightInput
import cash.p.terminal.ui.compose.components.SelectDateBottomSheet
import cash.p.terminal.ui.compose.components.restoreGenesisDateMillis
import cash.p.terminal.ui.compose.components.restoreMaxDateMillis
import cash.p.terminal.ui_compose.BottomSheetHeader
import cash.p.terminal.ui_compose.TransparentModalBottomSheet
import cash.p.terminal.ui_compose.components.ButtonPrimaryTransparent
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.HeaderText
import cash.p.terminal.ui_compose.components.InfoText
import cash.p.terminal.ui_compose.components.RestoreHeightMode
import cash.p.terminal.ui_compose.components.RestoreHeightPage
import cash.p.terminal.ui_compose.components.TextImportantWarning
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import io.horizontalsystems.core.entities.BlockchainType
import kotlinx.coroutines.launch
import io.horizontalsystems.core.common.CommonParcelize
import org.koin.compose.viewmodel.koinViewModel
import cash.p.terminal.resources.Alert_TitleWarning
import cash.p.terminal.resources.Button_Cancel
import cash.p.terminal.resources.Button_Continue
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Restore_ZCash
import cash.p.terminal.resources.Restore_ZCash_BirthdayHeight_Hint
import cash.p.terminal.resources.Restore_ZCash_SlowSyncWarningText
import cash.p.terminal.resources.ic_attention_24
import cash.p.terminal.resources.restore_birthday_height_or_date
import cash.p.terminal.resources.restoreheight_hint

class ZcashConfigurePage(val input: Input) : HSPage(
    desktopPresentation = DesktopPresentation.Window(closeOnClickOutside = false),
) {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        ScreenBackHandler(onBack = { close(navigation) })
        ZcashConfigureScreen(
            initialConfig = input.initialConfig,
            onCloseWithResult = { closeWithConfig(it, navigation) },
            onCloseClick = { close(navigation) }
        )
    }

    private fun closeWithConfig(config: TokenConfig, navigation: HSNavigation) {
        navigation.setResult(this, Result(config))
        navigation.navigateUpSafely()
    }

    private fun close(navigation: HSNavigation) {
        navigation.setResult(this, Result(null))
        navigation.navigateUpSafely()
    }

    @CommonParcelize
    data class Result(val config: TokenConfig?) : CommonParcelable

    @CommonParcelize
    data class Input(val initialConfig: TokenConfig?) : CommonParcelable
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ZcashConfigureScreen(
    onCloseClick: () -> Unit,
    onCloseWithResult: (TokenConfig) -> Unit,
    initialConfig: TokenConfig? = null,
    windowInsets: WindowInsets = NavigationBarDefaults.windowInsets
) {
    val viewModel: ZcashConfigureViewModel = koinViewModel()

    val uiState = viewModel.uiState
    var showSlowSyncWarning by remember { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(initialConfig) {
        viewModel.setInitialConfig(initialConfig)
    }

    LaunchedEffect(uiState.closeWithResult) {
        val result = uiState.closeWithResult ?: return@LaunchedEffect
        viewModel.onClosed()
        keyboardController?.hide()
        onCloseWithResult.invoke(result)
    }

    if (showSlowSyncWarning) {
        TransparentModalBottomSheet(
            sheetState = sheetState,
            onDismissRequest = {
                showSlowSyncWarning = false
            }
        ) {
            SlowSyncWarningBottomSheet(
                text = stringResource(Res.string.Restore_ZCash_SlowSyncWarningText),
                onContinueClick = {
                    scope.launch { sheetState.hide() }.invokeOnCompletion {
                        if (!sheetState.isVisible) {
                            showSlowSyncWarning = false
                        }
                    }
                    viewModel.onModeSelect(RestoreHeightMode.ExistingWallet)
                },
                onCloseClick = {
                    scope.launch { sheetState.hide() }.invokeOnCompletion {
                        if (!sheetState.isVisible) {
                            showSlowSyncWarning = false
                        }
                    }
                },
            )
        }
    }

    if (showDatePicker) {
        SelectDateBottomSheet(
            initialDateMillis = null,
            minDateMillis = restoreGenesisDateMillis(BlockchainType.Zcash),
            maxDateMillis = restoreMaxDateMillis(),
            onDateSelect = viewModel::onDatePicked,
            onDismiss = { showDatePicker = false }
        )
    }

    val title = stringResource(Res.string.Restore_ZCash)
    RestoreHeightPage(
        title = title,
        onClose = onCloseClick,
        mode = uiState.mode,
        onModeSelect = { mode ->
            when (mode) {
                RestoreHeightMode.NewWallet -> viewModel.onModeSelect(mode)
                RestoreHeightMode.ExistingWallet -> showSlowSyncWarning = true
            }
            focusManager.clearFocus()
        },
        doneEnabled = uiState.doneEnabled,
        onDoneClick = viewModel::onDoneClick,
        topBar = {
            BirthdayHeightAppBar(
                title = title,
                blockchainType = BlockchainType.Zcash,
                onCloseClick = onCloseClick,
            )
        },
        loading = uiState.loading,
        contentWindowInsets = windowInsets,
        existingWalletContent = {
            Spacer(Modifier.height(24.dp))
            HeaderText(text = stringResource(Res.string.restore_birthday_height_or_date))

            RestoreHeightInput(
                modifier = Modifier.padding(horizontal = 16.dp),
                initial = uiState.birthdayHeight,
                hint = stringResource(Res.string.restoreheight_hint),
                error = uiState.errorHeight,
                pasteEnabled = false,
                onValueChange = viewModel::setBirthdayHeight,
                onCalendarClick = { showDatePicker = true },
            )

            InfoText(
                text = stringResource(Res.string.Restore_ZCash_BirthdayHeight_Hint),
            )
        },
        additionalContent = {
            Spacer(Modifier.height(24.dp))
        },
    )
}

@Composable
private fun SlowSyncWarningBottomSheet(
    text: String,
    onContinueClick: () -> Unit,
    onCloseClick: () -> Unit,
) {
    BottomSheetHeader(
        iconPainter = painterResource(Res.drawable.ic_attention_24),
        title = stringResource(Res.string.Alert_TitleWarning),
        iconTint = ColorFilter.tint(ComposeAppTheme.colors.statusWarning),
        onCloseClick = onCloseClick
    ) {
        TextImportantWarning(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            text = text
        )

        SheetButtons(
            primaryModifier = Modifier
                .fillMaxWidth()
                .padding(start = 24.dp, end = 24.dp, top = 20.dp),
            secondaryModifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 12.dp),
            primary = {
                ButtonPrimaryYellow(
                    modifier = it,
                    title = stringResource(Res.string.Button_Continue),
                    onClick = onContinueClick
                )
            },
            secondary = {
                ButtonPrimaryTransparent(
                    modifier = it,
                    title = stringResource(Res.string.Button_Cancel),
                    onClick = onCloseClick
                )
            },
        )
        Spacer(modifier = Modifier.height(20.dp))
    }
}
