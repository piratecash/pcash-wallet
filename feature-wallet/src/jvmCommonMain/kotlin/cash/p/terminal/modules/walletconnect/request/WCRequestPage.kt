package cash.p.terminal.modules.walletconnect.request

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.core.isEvm
import cash.p.terminal.core.managers.EvmKitWrapper
import cash.p.terminal.core.userMessage
import cash.p.terminal.modules.evmfee.ButtonsGroupWithShade
import cash.p.terminal.modules.send.signingErrorText
import cash.p.terminal.modules.sendevmtransaction.TitleValue
import cash.p.terminal.modules.sendevmtransaction.ValueType
import cash.p.terminal.modules.sendevmtransaction.ViewItem
import cash.p.terminal.modules.walletconnect.WCSessionManager.RequestDataError
import cash.p.terminal.modules.walletconnect.WCVerifyAlertCard
import cash.p.terminal.modules.walletconnect.closeOnceOnTop
import cash.p.terminal.modules.walletconnect.request.sendtransaction.WCSendEthRequestScreen
import cash.p.terminal.modules.walletconnect.request.signtransaction.WCSignEthereumTransactionRequestScreen
import cash.p.terminal.modules.walletconnect.session.ui.BlockchainCell
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.navigateUpFrom
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.resources.Button_Close
import cash.p.terminal.resources.Button_Reject
import cash.p.terminal.resources.Error
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.WalletConnect_SignMessageRequest_ButtonSign
import cash.p.terminal.resources.WalletConnect_SignMessageRequest_Title
import cash.p.terminal.resources.WalletConnect_SignMessageRequest_dApp
import cash.p.terminal.resources.ic_close_24
import cash.p.terminal.resources.ic_error_48
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.ui.compose.components.MessageToSign
import cash.p.terminal.ui.compose.components.ScreenMessageWithAction
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.ButtonPrimaryDefault
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.HudMessenger
import cash.p.terminal.ui_compose.components.Loading
import cash.p.terminal.ui_compose.components.MenuItem
import cash.p.terminal.ui_compose.components.SectionUniversalLawrence
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.rememberHudMessenger
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.logger.AppLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

class WCRequestPage : HSPage(requiresUnlockedWallet = true) {
    private val logger = AppLogger("wallet-connect request")

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel: WCRequestRouterViewModel = koinViewModel()
        val request = viewModel.uiState.request
        val blockchainType = viewModel.uiState.blockchainType
        val closeError = viewModel.uiState.closeError
        // By the time the request is answered, Close/Back or a newer request may have changed the top entry.
        val onFinish = { navigation.navigateUpFrom(this); Unit }

        if (closeError != null) {
            CloseWithErrorEffect(navigation, closeError)
        } else if (request == null || blockchainType == null) {
            WcRequestError(navigation)
        } else if (!viewModel.uiState.checked) {
            Loading()
        } else if (blockchainType.isEvm) {
            WcRequestEvm(navigation, logger, request, this)
        } else if (blockchainType is BlockchainType.Stellar) {
            WcRequestPreScreen(navigation, request, onFinish)
        } else {
            WcRequestError(navigation)
        }
    }

    @Composable
    private fun CloseWithErrorEffect(navigation: HSNavigation, error: RequestDataError) {
        val hud = rememberHudMessenger()
        LaunchedEffect(error) {
            hud.showError(error.userMessage)
            navigation.closeOnceOnTop(this@WCRequestPage)
        }
    }
}

private fun HudMessenger.showSigningError(e: Throwable) {
    e.signingErrorText(e.userMessage)?.let { showError(it) }
}

@Composable
private fun WcRequestEvm(
    navigation: HSNavigation,
    logger: AppLogger,
    request: WCRequest,
    page: HSPage,
    viewModel: WCRequestEvmViewModel = koinViewModel { parametersOf(request) },
) {
    val responded = (viewModel.sessionRequestUi as? SessionRequestUI.Content)?.status == RequestStatus.Responded
    LaunchedEffect(responded) {
        if (responded) navigation.navigateUpFrom(page)
    }
    when (val sessionRequestUI = viewModel.sessionRequestUi) {
        is SessionRequestUI.Content -> WcRequestEvmContent(
            navigation = navigation,
            logger = logger,
            sessionRequestUI = sessionRequestUI,
            evmKitWrapper = viewModel.evmKitWrapper,
            onAllow = viewModel::allow,
            onDecline = viewModel::reject,
            page = page,
        )

        is SessionRequestUI.Loading -> Loading()

        is SessionRequestUI.Initial -> WcRequestError(navigation)
    }
}

@Composable
private fun WcRequestEvmContent(
    navigation: HSNavigation,
    logger: AppLogger,
    sessionRequestUI: SessionRequestUI.Content,
    evmKitWrapper: EvmKitWrapper?,
    onAllow: suspend () -> Unit,
    onDecline: suspend () -> Unit,
    page: HSPage,
) {
    if (evmKitWrapper == null) return

    when (val payload = sessionRequestUI.request.payload) {
        is WCRequestPayload.SendTransaction -> WCSendEthRequestScreen(
            navigation,
            logger,
            payload.transaction,
            evmKitWrapper,
            sessionRequestUI,
            page,
        )

        is WCRequestPayload.SignTransaction -> WCSignEthereumTransactionRequestScreen(
            navigation,
            logger,
            payload.transaction,
            evmKitWrapper,
            sessionRequestUI,
            onFinish = { navigation.navigateUpFrom(page) },
        )

        else -> {
            val coroutineScope = rememberCoroutineScope()
            val hud = rememberHudMessenger()
            WCNewSignRequestScreen(
                sessionRequestUI,
                navigation,
                onAllow = {
                    coroutineScope.launchShowingError(hud, onAllow)
                    logger.info("allow request")
                },
                onDecline = {
                    coroutineScope.launchShowingError(hud, onDecline)
                    logger.info("decline request")
                }
            )
        }
    }
}

private fun CoroutineScope.launchShowingError(hud: HudMessenger, action: suspend () -> Unit) {
    launch {
        try {
            action()
        } catch (e: Throwable) {
            hud.showSigningError(e)
        }
    }
}

@Composable
private fun WcRequestError(navigation: HSNavigation) {
    ScreenMessageWithAction(
        text = stringResource(Res.string.Error),
        icon = Res.drawable.ic_error_48
    ) {
        ButtonPrimaryYellow(
            modifier = Modifier
                .padding(horizontal = 48.dp)
                .fillMaxWidth(),
            title = stringResource(Res.string.Button_Close),
            onClick = navigation::navigateUpSafely
        )
    }
}

@Composable
private fun WCNewSignRequestScreen(
    sessionRequestUI: SessionRequestUI.Content,
    navigation: HSNavigation,
    onAllow: () -> Unit,
    onDecline: () -> Unit
) {
    Column(
        modifier = Modifier.background(color = ComposeAppTheme.colors.backgroundBase)
            .navigationBarsPadding()
    ) {
        AppBar(
            stringResource(Res.string.WalletConnect_SignMessageRequest_Title),
            menuItems = listOf(
                MenuItem(
                    title = TranslatableString.ResString(Res.string.Button_Close),
                    icon = Res.drawable.ic_close_24,
                    onClick = { navigation.navigateUpSafely() }
                )
            )
        )
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .weight(1f)
                .fillMaxWidth()
        ) {
            VSpacer(12.dp)

            WCVerifyAlertCard(sessionRequestUI.verifyAlert, Modifier.padding(horizontal = 16.dp))

            MessageContent(
                sessionRequestUI.message,
                sessionRequestUI.peerUI.peerName,
                sessionRequestUI.chainName,
                sessionRequestUI.chainAddress,
            )

            VSpacer(24.dp)
        }

        ActionButtons(
            onDecline = onDecline,
            onAllow = onAllow,
            enabled = sessionRequestUI.status == RequestStatus.Pending,
        )

    }

}

@Composable
private fun ActionButtons(
    onDecline: () -> Unit,
    onAllow: () -> Unit,
    enabled: Boolean,
) {
    ButtonsGroupWithShade {
        Column(Modifier.padding(horizontal = 24.dp)) {
            ButtonPrimaryYellow(
                modifier = Modifier.fillMaxWidth(),
                title = stringResource(Res.string.WalletConnect_SignMessageRequest_ButtonSign),
                onClick = onAllow,
                enabled = enabled,
            )
            VSpacer(16.dp)
            ButtonPrimaryDefault(
                modifier = Modifier.fillMaxWidth(),
                title = stringResource(Res.string.Button_Reject),
                onClick = onDecline,
                enabled = enabled,
            )
        }
    }
}

@Preview
@Composable
private fun ActionButtonsRespondingPreview() {
    ComposeAppTheme {
        ActionButtons(onDecline = {}, onAllow = {}, enabled = false)
    }
}

@Composable
private fun MessageContent(
    message: String,
    dAppName: String?,
    chainName: String?,
    chainAddress: String?,
) {
    SectionUniversalLawrence {
        dAppName?.let { dApp ->
            TitleValue(
                ViewItem.Value(
                    title = stringResource(Res.string.WalletConnect_SignMessageRequest_dApp),
                    value = dApp,
                    type = ValueType.Regular
                )
            )
        }
        chainName?.let {
            BlockchainCell(chainName, chainAddress)
        }
    }

    MessageToSign(message)

}
