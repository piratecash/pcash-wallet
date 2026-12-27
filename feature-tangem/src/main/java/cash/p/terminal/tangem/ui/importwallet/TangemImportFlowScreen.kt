package cash.p.terminal.tangem.ui.importwallet

import android.content.Intent
import android.provider.Settings
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import cash.p.terminal.core.tryOrNull
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.navigateUpFrom
import cash.p.terminal.navigation.slideFromRight
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.icon_add_to_wallet_24
import cash.p.terminal.resources.tangem_import_error_attestation_failed
import cash.p.terminal.resources.tangem_import_error_generic
import cash.p.terminal.resources.tangem_import_incomplete_derivation_message
import cash.p.terminal.resources.tangem_import_primary_card_empty_restarted
import cash.p.terminal.resources.tangem_import_risks_title
import cash.p.terminal.resources.tangem_import_success_snackbar
import cash.p.terminal.resources.tangem_import_success_source_deletion_failed
import cash.p.terminal.resources.tangem_import_supported_chains_changed
import cash.p.terminal.resources.tangem_import_title
import cash.p.terminal.resources.tangem_import_unsupported_assets_changed
import cash.p.terminal.tangem.domain.usecase.ITangemImportNavigationFactory
import cash.p.terminal.tangem.domain.usecase.UnsupportedAssetItem
import cash.p.terminal.tangem.ui.HardwareWalletOnboardingPage
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.HsBackButton
import cash.p.terminal.ui_compose.components.HudHelper
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.amount.CoinAmountFormatter
import cash.p.terminal.wallet.entities.TokenQuery
import io.horizontalsystems.core.IPinComponent
import kotlinx.coroutines.flow.Flow
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import java.math.BigDecimal

internal data class TangemImportAccessCodeCallbacks(
    val onCodeChange: (String) -> Unit,
    val onConfirmationChange: (String) -> Unit,
    val onConfirmClick: () -> Unit,
    val onReset: () -> Unit,
)

@Composable
internal fun TangemImportFlowScreen(
    page: HSPage,
    uiState: TangemImportUiState,
    accessCodeState: TangemImportAccessCodeUiState,
    events: Flow<TangemImportEvent>,
    navigation: HSNavigation,
    onAction: (TangemImportAction) -> Unit,
    accessCodeCallbacks: TangemImportAccessCodeCallbacks,
    modifier: Modifier = Modifier,
) {
    val navigationFactory = koinInject<ITangemImportNavigationFactory>()
    val formatter = koinInject<CoinAmountFormatter>()
    val pinComponent = koinInject<IPinComponent>()
    val isAppLocked by pinComponent.isLockedFlow.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val view = LocalView.current

    BackHandler(enabled = true) {
        onAction(TangemImportAction.BackPressed)
    }

    LaunchedEffect(isAppLocked) {
        if (isAppLocked) accessCodeCallbacks.onReset()
    }

    LaunchedEffect(uiState.step) {
        if (uiState.step != TangemImportStep.CREATE_ACCESS_CODE) accessCodeCallbacks.onReset()
    }

    TangemImportInvalidationEffect(
        isInvalidated = uiState.isInvalidated,
        page = page,
        navigation = navigation,
    )

    TangemImportEventsEffect(
        page = page,
        events = events,
        navigation = navigation,
        navigationFactory = navigationFactory,
        view = view,
    )

    TangemImportScaffold(
        uiState = uiState,
        accessCodeState = accessCodeState,
        isAppLocked = isAppLocked,
        formatBalance = { amount, item ->
            val blockchainType = TokenQuery.fromId(item.tokenQueryId)?.blockchainType
            formatter.short(amount, formatter.unit(blockchainType, item.coinCode, MAX_COIN_DECIMALS))
        },
        onAction = onAction,
        accessCodeCallbacks = accessCodeCallbacks,
        onOpenNfcSettings = {
            onAction(TangemImportAction.DismissSheet)
            tryOrNull { context.startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) }
                ?: tryOrNull { context.startActivity(Intent(Settings.ACTION_SETTINGS)) }
        },
        modifier = modifier,
    )
}

@Composable
private fun TangemImportInvalidationEffect(
    isInvalidated: Boolean,
    page: HSPage,
    navigation: HSNavigation,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, isInvalidated, page) {
        if (!isInvalidated) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            navigation.navigateUpFrom(page)
        }
    }
}

@Composable
private fun TangemImportEventsEffect(
    page: HSPage,
    events: Flow<TangemImportEvent>,
    navigation: HSNavigation,
    navigationFactory: ITangemImportNavigationFactory,
    view: View,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, events, page) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            events.collect { event ->
                when (event) {
                    TangemImportEvent.Close -> navigation.navigateUpFrom(page)
                    is TangemImportEvent.NavigateToPage -> navigation.slideFromRight(event.page)
                    is TangemImportEvent.NavigateToHardwareOnboarding -> {
                        navigation.slideFromRight(
                            HardwareWalletOnboardingPage(HardwareWalletOnboardingPage.Input(event.accountName)),
                        )
                    }
                    is TangemImportEvent.FinishToBalance -> {
                        handleFinishToBalance(event.sourceDeletionWarning, navigation, navigationFactory, view)
                    }
                    is TangemImportEvent.ShowError -> {
                        val message = event.detailMessage?.takeIf { it.isNotBlank() }
                            ?: getString(event.reason.toStringResource())
                        HudHelper.showErrorMessage(view, message)
                    }
                    is TangemImportEvent.ShowInfo -> {
                        HudHelper.showWarningMessage(view, getString(event.reason.toStringResource()))
                    }
                }
            }
        }
    }
}

private suspend fun handleFinishToBalance(
    sourceDeletionWarning: Boolean,
    navigation: HSNavigation,
    navigationFactory: ITangemImportNavigationFactory,
    view: View,
) {
    navigationFactory.navigateToBalanceAfterImport(navigation)
    if (sourceDeletionWarning) {
        HudHelper.showWarningMessage(
            contentView = view,
            text = getString(Res.string.tangem_import_success_source_deletion_failed),
        )
    } else {
        HudHelper.showSuccessMessage(
            contentView = view,
            text = getString(Res.string.tangem_import_success_snackbar),
            icon = Res.drawable.icon_add_to_wallet_24,
        )
    }
}

@Composable
private fun TangemImportScaffold(
    uiState: TangemImportUiState,
    accessCodeState: TangemImportAccessCodeUiState,
    isAppLocked: Boolean,
    formatBalance: (BigDecimal, UnsupportedAssetItem) -> String,
    onAction: (TangemImportAction) -> Unit,
    accessCodeCallbacks: TangemImportAccessCodeCallbacks,
    onOpenNfcSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val title = if (uiState.step == TangemImportStep.RISKS) {
        stringResource(Res.string.tangem_import_risks_title)
    } else {
        stringResource(Res.string.tangem_import_title)
    }

    Scaffold(
        modifier = modifier,
        containerColor = ComposeAppTheme.colors.backgroundBase,
        topBar = {
            AppBar(
                title = title,
                navigationIcon = { HsBackButton(onClick = { onAction(TangemImportAction.BackPressed) }) },
            )
        },
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
        ) {
            if (uiState.isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center),
                    color = ComposeAppTheme.colors.brandDefault,
                )
            } else {
                TangemImportStepHost(
                    uiState = uiState,
                    formatBalance = formatBalance,
                    onAction = onAction,
                )
            }

            if (!isAppLocked) {
                TangemImportSheetOverlays(
                    uiState = uiState,
                    accessCodeState = accessCodeState,
                    onAction = onAction,
                    accessCodeCallbacks = accessCodeCallbacks,
                    onOpenNfcSettings = onOpenNfcSettings,
                )
            }
        }
    }
}

@Composable
private fun TangemImportSheetOverlays(
    uiState: TangemImportUiState,
    accessCodeState: TangemImportAccessCodeUiState,
    onAction: (TangemImportAction) -> Unit,
    accessCodeCallbacks: TangemImportAccessCodeCallbacks,
    onOpenNfcSettings: () -> Unit,
) {
    if (uiState.step == TangemImportStep.CREATE_ACCESS_CODE && uiState.activeSheet == null) {
        TangemImportAccessCodeSheet(
            uiState = accessCodeState,
            isBusy = uiState.isBusy,
            onCodeChange = accessCodeCallbacks.onCodeChange,
            onConfirmationChange = accessCodeCallbacks.onConfirmationChange,
            onConfirmClick = accessCodeCallbacks.onConfirmClick,
            onDismiss = {
                accessCodeCallbacks.onReset()
                onAction(TangemImportAction.BackFromAccessCode)
            },
        )
    }

    uiState.activeSheet?.let { sheet ->
        key(sheet) {
            TangemImportErrorSheet(
                sheet = sheet,
                callbacks = TangemImportSheetCallbacks(
                    onDismiss = { onAction(TangemImportAction.DismissSheet) },
                    onOpenNfcSettings = onOpenNfcSettings,
                    onCreateNewWallet = { onAction(TangemImportAction.CreateNewWalletFromSheet) },
                    onResetPrimaryCard = { onAction(TangemImportAction.ResetPrimaryCard(it)) },
                    onResetBackupCard = { onAction(TangemImportAction.ResetBackupCard(it)) },
                    onRetryNoInternet = { onAction(TangemImportAction.RetryNoInternet(it)) },
                    onContinueIncompleteTransfer = { onAction(TangemImportAction.ContinueIncompleteTransfer) },
                    onCancelIncompleteTransfer = { onAction(TangemImportAction.CancelIncompleteTransfer) },
                ),
            )
        }
    }
}

@Composable
private fun TangemImportStepHost(
    uiState: TangemImportUiState,
    formatBalance: (BigDecimal, UnsupportedAssetItem) -> String,
    onAction: (TangemImportAction) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        if (uiState.step.progressSegments > 0) {
            TangemImportProgressBar(activeSegments = uiState.step.progressSegments)
        }
        AnimatedContent(
            modifier = Modifier.weight(1f),
            targetState = uiState.step,
            transitionSpec = {
                slideInHorizontally { it } + fadeIn() togetherWith
                    slideOutHorizontally { -it } + fadeOut()
            },
            label = "tangem_import_step",
        ) { step ->
            TangemImportStepContent(
                step = step,
                uiState = uiState,
                formatBalance = formatBalance,
                onAction = onAction,
            )
        }
    }
}

@Composable
private fun TangemImportStepContent(
    step: TangemImportStep,
    uiState: TangemImportUiState,
    formatBalance: (BigDecimal, UnsupportedAssetItem) -> String,
    onAction: (TangemImportAction) -> Unit,
) {
    when (step) {
        TangemImportStep.INTRO -> TangemImportIntroScreen(
            onContinueClick = { onAction(TangemImportAction.IntroContinue) },
        )
        TangemImportStep.RISKS -> TangemImportRisksScreen(
            acknowledgements = uiState.riskAcknowledgements,
            confirmEnabled = uiState.allRisksAccepted,
            onRiskToggle = { onAction(TangemImportAction.ToggleRisk(it)) },
            onConfirmClick = { onAction(TangemImportAction.ConfirmRisks) },
        )
        TangemImportStep.PRIMARY_CARD,
        TangemImportStep.RESUME_PRIMARY_SCAN,
        -> TangemImportPrimaryCardScreen(
            isResumeMode = step == TangemImportStep.RESUME_PRIMARY_SCAN,
            accountName = uiState.accountName,
            primaryCardLast4 = uiState.primaryCardLast4,
            isBusy = uiState.isBusy,
            onScanClick = { onAction(TangemImportAction.ScanPrimaryCard) },
        )
        TangemImportStep.ADD_BACKUP,
        TangemImportStep.MORE_BACKUP,
        -> TangemImportBackupCardScreen(
            isMoreBackupMode = step == TangemImportStep.MORE_BACKUP,
            primaryCardLast4 = uiState.primaryCardLast4,
            isBusy = uiState.isBusy,
            onAddBackupClick = { onAction(TangemImportAction.AddBackup) },
            onFinishBackupAddingClick = { onAction(TangemImportAction.FinishBackupAdding) },
        )
        TangemImportStep.CREATE_ACCESS_CODE -> TangemImportAccessCodeBackground()
        TangemImportStep.FINALIZE_CARDS -> TangemImportFinalizeScreen(
            finalizeState = uiState.finalizeState,
            isBusy = uiState.isBusy,
            onScanClick = { onAction(TangemImportAction.WriteFinalData) },
        )
        TangemImportStep.VERIFY_AND_CHOOSE -> TangemImportVerifyScreen(
            uiState = uiState,
            formatBalance = formatBalance,
            onDeleteSourceWalletSelect = { onAction(TangemImportAction.SelectDeleteSourceWallet(it)) },
            onSeedBackedUpConfirmedChange = { onAction(TangemImportAction.SetSeedBackedUpConfirmed(it)) },
            onFinishClick = { onAction(TangemImportAction.Finish) },
        )
    }
}

@Composable
private fun TangemImportProgressBar(
    activeSegments: Int,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for (segment in 1..PROGRESS_SEGMENTS) {
            val color = if (segment <= activeSegments) {
                ComposeAppTheme.colors.brandDefault
            } else {
                ComposeAppTheme.colors.controlTrack
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(color),
            )
        }
    }
}

private fun TangemImportErrorReason.toStringResource() = when (this) {
    TangemImportErrorReason.GENERIC -> Res.string.tangem_import_error_generic
    TangemImportErrorReason.ATTESTATION_FAILED -> Res.string.tangem_import_error_attestation_failed
    TangemImportErrorReason.INCOMPLETE_DERIVATION -> Res.string.tangem_import_incomplete_derivation_message
}

private fun TangemImportInfoReason.toStringResource() = when (this) {
    TangemImportInfoReason.PRIMARY_CARD_EMPTY_RESTARTED -> Res.string.tangem_import_primary_card_empty_restarted
    TangemImportInfoReason.INCOMPLETE_DERIVATION -> Res.string.tangem_import_incomplete_derivation_message
    TangemImportInfoReason.UNSUPPORTED_ASSETS_CHANGED -> Res.string.tangem_import_unsupported_assets_changed
    TangemImportInfoReason.SUPPORTED_CHAINS_CHANGED -> Res.string.tangem_import_supported_chains_changed
}

private const val PROGRESS_SEGMENTS = 4
private const val MAX_COIN_DECIMALS = 8

@Preview(showBackground = true)
@Composable
private fun TangemImportFlowScreenPreview() {
    ComposeAppTheme(darkTheme = true) {
        TangemImportScaffold(
            uiState = TangemImportUiState(
                isLoading = false,
                step = TangemImportStep.PRIMARY_CARD,
                accountName = "Кошелёк 1",
            ),
            accessCodeState = TangemImportAccessCodeUiState(),
            isAppLocked = false,
            formatBalance = { amount, item -> "${amount.toPlainString()} ${item.coinCode}" },
            onAction = {},
            accessCodeCallbacks = TangemImportAccessCodeCallbacks({}, {}, {}, {}),
            onOpenNfcSettings = {},
        )
    }
}
