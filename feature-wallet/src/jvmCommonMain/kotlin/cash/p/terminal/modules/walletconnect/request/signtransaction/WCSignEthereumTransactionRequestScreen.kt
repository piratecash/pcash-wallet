package cash.p.terminal.modules.walletconnect.request.signtransaction

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cash.p.terminal.core.ethereum.evmSendErrorMessage
import cash.p.terminal.core.managers.EvmKitWrapper
import cash.p.terminal.modules.confirm.ConfirmTransactionScreen
import cash.p.terminal.modules.send.signingErrorText
import cash.p.terminal.modules.sendevmtransaction.SendEvmTransactionView
import cash.p.terminal.modules.walletconnect.WCVerifyAlertCard
import cash.p.terminal.modules.walletconnect.request.SessionRequestUI
import cash.p.terminal.modules.walletconnect.request.WCRequestPage
import cash.p.terminal.modules.walletconnect.request.sendtransaction.WalletConnectTransaction
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.navigation.viewModelStoreOwnerForPage
import cash.p.terminal.resources.Button_Reject
import cash.p.terminal.resources.Button_Sign
import cash.p.terminal.resources.Hud_Text_Done
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.WalletConnect_SignMessageRequest_Title
import cash.p.terminal.ui_compose.components.ButtonPrimaryDefault
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.rememberHudMessenger
import io.horizontalsystems.core.logger.AppLogger
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
internal fun WCSignEthereumTransactionRequestScreen(
    navigation: HSNavigation,
    logger: AppLogger,
    transaction: WalletConnectTransaction,
    evmKitWrapper: EvmKitWrapper,
    request: SessionRequestUI.Content,
    onFinish: () -> Unit,
    viewModel: WCSignEthereumTransactionRequestViewModel = koinViewModel(
        viewModelStoreOwner = navigation.viewModelStoreOwnerForPage(WCRequestPage::class)
    ) { parametersOf(transaction, evmKitWrapper, request) },
) {
    val uiState = viewModel.uiState

    ConfirmTransactionScreen(
        title = stringResource(Res.string.WalletConnect_SignMessageRequest_Title),
        onClickBack = navigation::navigateUpSafely,
        onClickSettings = null,
        onClickClose = navigation::navigateUpSafely,
        buttonsSlot = {
            val coroutineScope = rememberCoroutineScope()
            val hud = rememberHudMessenger()
            val doneText = stringResource(Res.string.Hud_Text_Done)
            var buttonsEnabled by remember { mutableStateOf(true) }

            ButtonPrimaryYellow(
                modifier = Modifier.fillMaxWidth(),
                title = stringResource(Res.string.Button_Sign),
                enabled = buttonsEnabled,
                onClick = {
                    coroutineScope.launch {
                        buttonsEnabled = false
                        try {
                            logger.info("click sign button")
                            viewModel.sign()
                            logger.info("success")

                            hud.showSuccess(doneText)
                            delay(1200)
                        } catch (t: Throwable) {
                            logger.warning("failed: ${t::class.simpleName}")
                            t.signingErrorText(t.evmSendErrorMessage())?.let { hud.showError(it) }
                        }

                        onFinish()
                    }
                }
            )
            VSpacer(16.dp)
            ButtonPrimaryDefault(
                modifier = Modifier.fillMaxWidth(),
                title = stringResource(Res.string.Button_Reject),
                enabled = buttonsEnabled,
                onClick = {
                    viewModel.reject()
                    onFinish()
                }
            )
        }
    ) {
        WCVerifyAlertCard(request.verifyAlert, Modifier.padding(horizontal = 16.dp))
        SendEvmTransactionView(
            navigation,
            uiState.sectionViewItems,
            uiState.cautions,
            uiState.transactionFields,
            uiState.networkFee,
        )
    }
}
