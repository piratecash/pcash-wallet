package cash.p.terminal.modules.emergencytransfer.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import cash.p.terminal.feature.wallet.WalletPlatformPages
import cash.p.terminal.feature.wallet.rememberSecretAction
import cash.p.terminal.modules.manageaccount.backupkey.BackupKeyPage
import cash.p.terminal.modules.moneroconfigure.ScreenBackHandler
import cash.p.terminal.modules.send.SendResult
import cash.p.terminal.modules.send.SendResultHud
import cash.p.terminal.modules.transactionInfo.TransactionInfoPage
import cash.p.terminal.modules.transactions.TransactionsViewModel
import cash.p.terminal.navigation.BackupKeyInput
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.navigateUpFrom
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.navigation.rememberResultLauncher
import cash.p.terminal.navigation.removeLastUntilSafely
import cash.p.terminal.navigation.slideFromBottom
import cash.p.terminal.navigation.viewModelStoreOwnerForPage
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Send_Sending
import cash.p.terminal.resources.Send_Success
import cash.p.terminal.resources.emergency_transfer_high_fee
import cash.p.terminal.resources.emergency_transfer_high_fee_info
import cash.p.terminal.resources.emergency_transfer_tx_not_found
import cash.p.terminal.ui_compose.components.InfoBottomSheet
import cash.p.terminal.ui_compose.components.rememberHudMessenger
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import kotlin.reflect.KClass

/** The pages of one run of the flow share the ViewModel stored on [owner], the flow's first page. */
class EmergencyTransferFlow(val input: EmergencyTransferInput, val owner: KClass<out HSPage>)

@Composable
private fun HSNavigation.emergencyTransferViewModel(flow: EmergencyTransferFlow): EmergencyTransferViewModel {
    val viewModel: EmergencyTransferViewModel =
        koinViewModel(viewModelStoreOwner = viewModelStoreOwnerForPage(flow.owner)) { parametersOf(flow.input) }
    val closed = viewModel.uiState.closed
    LaunchedEffect(closed) {
        if (closed) removeLastUntil(flow.owner, inclusive = true)
    }
    return viewModel
}

/** Entry of the flow for [sourceAccountId]; open it authorized. */
class EmergencyDestinationPage(sourceAccountId: String) : HSPage(requiresUnlockedWallet = true) {
    private val flow = EmergencyTransferFlow(EmergencyTransferInput(sourceAccountId), EmergencyDestinationPage::class)

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel = navigation.emergencyTransferViewModel(flow)
        EmergencyDestinationScreen(
            uiState = viewModel.uiState,
            onSelect = viewModel::selectDestination,
            onContinue = {
                if (viewModel.uiState.termsRequired) {
                    navigation.slideFromRight(EmergencyTermsPage(flow))
                } else {
                    viewModel.loadPlan()
                    navigation.slideFromRight(EmergencyConfirmPage(flow))
                }
            },
            onCancel = navigation::navigateUpSafely,
        )
    }
}

class EmergencyTermsPage(private val flow: EmergencyTransferFlow) : HSPage(requiresUnlockedWallet = true) {
    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel = navigation.emergencyTransferViewModel(flow)
        EmergencyTermsScreen(
            uiState = viewModel.uiState,
            onToggle = viewModel::toggleTerm,
            onAgree = {
                viewModel.loadPlan()
                navigation.slideFromRight(EmergencyConfirmPage(flow))
            },
            onBack = navigation::navigateUpSafely,
            onCancel = { navigation.removeLastUntilSafely(flow.owner, inclusive = true) },
        )
    }
}

class EmergencyConfirmPage(private val flow: EmergencyTransferFlow) : HSPage(requiresUnlockedWallet = true) {
    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel = navigation.emergencyTransferViewModel(flow)
        val uiState = viewModel.uiState
        var highFeeInfo by remember { mutableStateOf(false) }
        val onBack: () -> Unit = {
            if (navigation.navigateUpSafely()) viewModel.stopPlanning()
        }
        ScreenBackHandler(onBack = onBack)
        EmergencyConfirmScreen(
            uiState = uiState,
            onHighFeeChange = viewModel::setHighFee,
            onHighFeeInfo = { highFeeInfo = true },
            onFeeInfo = { navigation.slideFromBottom(EmergencyFeeSheet(uiState.fee, uiState.currency)) },
            onStart = { if (viewModel.start()) navigation.slideFromRight(EmergencyProgressPage(flow)) },
            onBack = onBack,
            onClose = {
                viewModel.finishEmpty()
                navigation.removeLastUntilSafely(flow.owner, inclusive = true)
            },
        )
        if (highFeeInfo) {
            InfoBottomSheet(
                title = stringResource(Res.string.emergency_transfer_high_fee),
                text = stringResource(Res.string.emergency_transfer_high_fee_info),
                onDismiss = { highFeeInfo = false },
            )
        }
    }

    companion object {
        /** Sends what is left of an earlier transfer: the flow starts at this step. */
        fun retry(input: EmergencyTransferInput) =
            EmergencyConfirmPage(EmergencyTransferFlow(input, EmergencyConfirmPage::class))
    }
}

class EmergencyProgressPage(private val flow: EmergencyTransferFlow) : HSPage(requiresUnlockedWallet = true) {
    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel = navigation.emergencyTransferViewModel(flow)
        val uiState = viewModel.uiState
        val leaveLauncher = navigation.rememberResultLauncher<EmergencyLeaveSheet.LeaveConfirmed> {
            navigation.removeLastUntil(flow.owner, inclusive = true)
        }
        val onBack = {
            if (uiState.sending) {
                leaveLauncher.slideFromBottom(EmergencyLeaveSheet())
            } else {
                navigation.removeLastUntilSafely(flow.owner, inclusive = true)
            }
        }
        ScreenBackHandler(onBack = { onBack() })
        SendResultHud(
            sendResult = if (uiState.sending) SendResult.Sending else null,
            sendingTextRes = Res.string.Send_Sending,
            successTextRes = Res.string.Send_Success,
        )
        LaunchedEffect(uiState.report) {
            uiState.report?.let { navigation.openReport(flow.owner, it) }
        }
        LaunchedEffect(uiState.preparationFailed) {
            if (uiState.preparationFailed) navigation.navigateUpFrom(this@EmergencyProgressPage)
        }
        EmergencyProgressScreen(
            uiState = uiState,
            onFeeInfo = { navigation.slideFromBottom(EmergencyFeeSheet(uiState.fee, uiState.currency)) },
            onBack = { onBack() },
        )
    }
}

/** The flow's pages give way to the report; a report the retry was opened from is replaced too. */
private fun HSNavigation.openReport(owner: KClass<out HSPage>, input: EmergencyReportInput) {
    removeLastUntil(owner, inclusive = true)
    if (lastOrNull() is EmergencyReportPage) navigateUp()
    slideFromRight(EmergencyReportPage(input))
}

/** The report of one transfer; leaving it activates the destination, unless opened from the source's banner. */
class EmergencyReportPage(private val input: EmergencyReportInput) : HSPage(requiresUnlockedWallet = true) {
    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel: EmergencyReportViewModel = koinViewModel { parametersOf(input) }
        val transactionsViewModel: TransactionsViewModel = koinViewModel(
            viewModelStoreOwner = navigation.viewModelStoreOwnerForPage(koinInject<WalletPlatformPages>().mainPage),
        )
        val uiState = viewModel.uiState
        val coroutineScope = rememberCoroutineScope()
        val hud = rememberHudMessenger()
        val openAuthorized = navigation.rememberSecretAction<HSPage>(navigation::slideFromRight)
        ScreenBackHandler(onBack = viewModel::leave)
        LaunchedEffect(uiState.closed) {
            if (uiState.closed) navigation.navigateUpFrom(this@EmergencyReportPage)
        }
        EmergencyReportScreen(
            uiState = uiState,
            onFeeInfo = { navigation.slideFromBottom(EmergencyFeeSheet(uiState.fee, uiState.currency)) },
            onBackup = {
                viewModel.openBackup()
                openAuthorized(BackupKeyPage(BackupKeyInput(input.destinationAccountId)))
            },
            onRetry = { uiState.retry?.let { openAuthorized(EmergencyConfirmPage.retry(it)) } },
            onLeave = viewModel::leave,
            onHide = viewModel::hide,
            onTransaction = { item ->
                coroutineScope.launch {
                    val transaction = viewModel.transaction(item)
                    if (transaction == null) {
                        hud.showWarning(getString(Res.string.emergency_transfer_tx_not_found))
                    } else {
                        transactionsViewModel.tmpItemToShow = transaction
                        navigation.slideFromBottom(TransactionInfoPage())
                    }
                }
            },
        )
    }
}
