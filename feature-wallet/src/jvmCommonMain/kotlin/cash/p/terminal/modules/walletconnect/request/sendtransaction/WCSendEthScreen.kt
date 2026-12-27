package cash.p.terminal.modules.walletconnect.request.sendtransaction

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavBackStack
import cash.p.terminal.core.managers.EvmKitWrapper
import cash.p.terminal.modules.confirm.ConfirmTransactionScreen
import cash.p.terminal.modules.sendevmtransaction.SectionViewItem
import cash.p.terminal.modules.sendevmtransaction.SendEvmTransactionView
import cash.p.terminal.modules.sendevmtransaction.ValueType
import cash.p.terminal.modules.sendevmtransaction.ViewItem
import cash.p.terminal.modules.walletconnect.WCVerifyAlert
import cash.p.terminal.modules.walletconnect.WCVerifyAlertCard
import cash.p.terminal.modules.walletconnect.closeOnceOnTop
import cash.p.terminal.modules.walletconnect.request.SessionRequestUI
import cash.p.terminal.modules.walletconnect.request.WCEvmTransactionSettingsPage
import cash.p.terminal.modules.walletconnect.request.WCRequestPage
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.navigateUpFrom
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.navigation.viewModelStoreOwnerForPage
import cash.p.terminal.resources.Button_Close
import cash.p.terminal.resources.Button_Confirm
import cash.p.terminal.resources.Button_Reject
import cash.p.terminal.resources.Button_Retry
import cash.p.terminal.resources.Hud_Text_Done
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Send_Sending
import cash.p.terminal.resources.wallet_connect_answer_not_delivered
import cash.p.terminal.resources.wallet_connect_request_before_update
import cash.p.terminal.resources.wallet_connect_transaction_status_unknown
import cash.p.terminal.ui_compose.components.ButtonPrimaryDefault
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.SnackbarDuration
import cash.p.terminal.ui_compose.components.TextImportantWarning
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.rememberHudMessenger
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import io.horizontalsystems.core.logger.AppLogger
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
internal fun WCSendEthRequestScreen(
    navigation: HSNavigation,
    logger: AppLogger,
    transaction: WalletConnectTransaction,
    evmKitWrapper: EvmKitWrapper,
    request: SessionRequestUI.Content,
    page: HSPage,
    viewModel: WCSendEthereumTransactionRequestViewModel = koinViewModel(
        viewModelStoreOwner = navigation.viewModelStoreOwnerForPage(WCRequestPage::class)
    ) { parametersOf(transaction, evmKitWrapper, request) },
) {
    val uiState = viewModel.uiState

    WCSendEthOutcome(navigation, page, uiState, clearError = viewModel::onErrorShown)
    WCSendEthRequestContent(
        navigation = navigation,
        uiState = uiState,
        verifyAlert = request.verifyAlert,
        onRetryEstimate = viewModel::retry,
        onSubmit = {
            logger.info("click confirm button")
            viewModel.submit()
        },
        onReject = {
            viewModel.reject()
            navigation.navigateUpFrom(page)
        },
    )
}

/** Driven by the state, so that leaving the page and coming back neither loses nor repeats the outcome. */
@Composable
private fun WCSendEthOutcome(
    navigation: HSNavigation,
    page: HSPage,
    uiState: WCSendEthereumTransactionRequestUiState,
    clearError: () -> Unit,
) {
    val currentClearError by rememberUpdatedState(clearError)
    val hud = rememberHudMessenger()
    val sendingText = stringResource(Res.string.Send_Sending)
    val doneText = stringResource(Res.string.Hud_Text_Done)
    val completed = uiState.stage == WCSendStage.Completed

    DisposableEffect(uiState.inProgress) {
        if (uiState.inProgress) hud.showInProgress(sendingText, SnackbarDuration.INDEFINITE)
        onDispose { if (uiState.inProgress) hud.dismiss() }
    }
    LaunchedEffect(uiState.errorText) {
        uiState.errorText?.let {
            hud.showError(it)
            currentClearError()
        }
    }
    LaunchedEffect(completed) {
        if (completed) {
            hud.showSuccess(doneText)
            delay(1200)
            navigation.closeOnceOnTop(page)
        }
    }
}

@Composable
private fun WCSendEthRequestContent(
    navigation: HSNavigation,
    uiState: WCSendEthereumTransactionRequestUiState,
    verifyAlert: WCVerifyAlert?,
    onRetryEstimate: () -> Unit,
    onSubmit: () -> Unit,
    onReject: () -> Unit,
) {
    val canEdit = uiState.stage == WCSendStage.Ready && !uiState.inProgress
    ConfirmTransactionScreen(
        onClickBack = navigation::navigateUpSafely,
        onClickSettings = if (canEdit) {
            { navigation.slideFromBottom(WCEvmTransactionSettingsPage()) }
        } else {
            null
        },
        onClickClose = null,
        buttonsSlot = {
            WCSendEthButtons(uiState, onRetryEstimate, onSubmit, onReject, onClose = { navigation.navigateUpSafely() })
        }
    ) {
        uiState.stage.notice?.let {
            TextImportantWarning(
                modifier = Modifier.padding(horizontal = 16.dp),
                text = stringResource(it),
            )
            VSpacer(16.dp)
        }
        WCVerifyAlertCard(verifyAlert, Modifier.padding(horizontal = 16.dp))
        SendEvmTransactionView(
            navigation,
            uiState.sectionViewItems,
            uiState.cautions,
            uiState.transactionFields,
            uiState.networkFee,
        )
    }
}

private val WCSendStage.notice: StringResource?
    get() = when (this) {
        WCSendStage.StatusUnknown -> Res.string.wallet_connect_transaction_status_unknown
        WCSendStage.AnswerNotDelivered -> Res.string.wallet_connect_answer_not_delivered
        WCSendStage.Outdated -> Res.string.wallet_connect_request_before_update
        WCSendStage.Checking, WCSendStage.Ready, WCSendStage.Completed -> null
    }

@Composable
private fun WCSendEthButtons(
    uiState: WCSendEthereumTransactionRequestUiState,
    onRetryEstimate: () -> Unit,
    onSubmit: () -> Unit,
    onReject: () -> Unit,
    onClose: () -> Unit,
) {
    val idle = !uiState.inProgress
    when (uiState.stage) {
        WCSendStage.Checking, WCSendStage.Completed -> MainButton(Res.string.Button_Confirm, enabled = false, onSubmit)

        WCSendStage.Ready -> {
            if (uiState.retryAvailable) {
                MainButton(Res.string.Button_Retry, idle, onRetryEstimate)
            } else {
                MainButton(Res.string.Button_Confirm, idle && uiState.sendEnabled, onSubmit)
            }
            SecondaryButton(Res.string.Button_Reject, idle, onReject)
        }

        WCSendStage.StatusUnknown, WCSendStage.AnswerNotDelivered -> {
            if (uiState.expired) {
                MainButton(Res.string.Button_Close, enabled = true, onClose)
            } else {
                MainButton(Res.string.Button_Retry, idle, onSubmit)
                SecondaryButton(Res.string.Button_Close, enabled = true, onClose)
            }
        }

        WCSendStage.Outdated -> {
            MainButton(Res.string.Button_Close, enabled = true, onClose)
            SecondaryButton(Res.string.Button_Reject, enabled = true, onReject)
        }
    }
}

@Composable
private fun MainButton(title: StringResource, enabled: Boolean, onClick: () -> Unit) {
    ButtonPrimaryYellow(
        modifier = Modifier.fillMaxWidth(),
        title = stringResource(title),
        enabled = enabled,
        onClick = onClick
    )
}

@Composable
private fun SecondaryButton(title: StringResource, enabled: Boolean, onClick: () -> Unit) {
    VSpacer(16.dp)
    ButtonPrimaryDefault(
        modifier = Modifier.fillMaxWidth(),
        title = stringResource(title),
        enabled = enabled,
        onClick = onClick
    )
}

@Preview
@Composable
private fun WCSendEthReadyPreview() = WCSendEthPreview(WCSendStage.Ready)

@Preview
@Composable
private fun WCSendEthSendingPreview() = WCSendEthPreview(WCSendStage.Ready, inProgress = true)

@Preview
@Composable
private fun WCSendEthStatusUnknownPreview() = WCSendEthPreview(WCSendStage.StatusUnknown)

@Preview
@Composable
private fun WCSendEthAnswerNotDeliveredPreview() = WCSendEthPreview(WCSendStage.AnswerNotDelivered)

@Preview
@Composable
private fun WCSendEthOutdatedPreview() = WCSendEthPreview(WCSendStage.Outdated)

@Composable
private fun WCSendEthPreview(stage: WCSendStage, inProgress: Boolean = false) {
    ComposeAppTheme {
        WCSendEthRequestContent(
            navigation = HSNavigation(NavBackStack()),
            uiState = WCSendEthereumTransactionRequestUiState(
                networkFee = null,
                cautions = emptyList(),
                sendEnabled = true,
                transactionFields = emptyList(),
                sectionViewItems = listOf(
                    SectionViewItem(listOf(ViewItem.Value("dApp", "Uniswap", ValueType.Regular)))
                ),
                retryAvailable = false,
                stage = stage,
                inProgress = inProgress,
            ),
            verifyAlert = null,
            onRetryEstimate = {},
            onSubmit = {},
            onReject = {},
        )
    }
}
