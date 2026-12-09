package cash.p.terminal.modules.send.ton

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import io.horizontalsystems.tonkit.core.TonKit
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import cash.p.terminal.entities.Address
import cash.p.terminal.modules.address.AddressParserViewModel
import cash.p.terminal.modules.address.AddressInputState
import cash.p.terminal.modules.address.AmountUnique
import cash.p.terminal.modules.address.HSAddressInput
import cash.p.terminal.modules.address.MemoPrefill
import cash.p.terminal.modules.amount.AmountInputModeViewModel
import cash.p.terminal.modules.amount.AmountInputType
import cash.p.terminal.modules.amount.HSAmountInput
import cash.p.terminal.modules.fee.FeeInfoSection
import cash.p.terminal.modules.memo.HSMemoInput
import cash.p.terminal.modules.send.SendConfirmationPage
import cash.p.terminal.modules.send.SendPage.ProceedActionData
import cash.p.terminal.modules.send.SendScreen
import cash.p.terminal.modules.send.SendSuggestionsBar
import cash.p.terminal.modules.send.address.AddressCheckerControl
import cash.p.terminal.modules.send.fee.insufficientRequiredBalanceText
import cash.p.terminal.modules.send.address.SmartContractCheckSection
import cash.p.terminal.modules.send.offline.OfflineSignActionCell
import cash.p.terminal.modules.send.offline.OfflineSignPage
import cash.p.terminal.modules.sendtokenselect.PrefilledData
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.ui.compose.components.PoisonAddressRiskSection
import cash.p.terminal.ui.compose.components.PoisonWarningCell
import cash.p.terminal.ui.compose.components.TextPreprocessor
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.SectionUniversalLawrence
import cash.p.terminal.ui_compose.components.SwitchWithText
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.Token
import io.horizontalsystems.core.entities.CurrencyValue
import java.math.BigDecimal
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Send_DialogProceed
import cash.p.terminal.resources.SettingsAddressChecker_RecipientCheck
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import cash.p.terminal.modules.send.rememberBalanceToggle

@Composable
fun SendTonPageContent(
    title: String,
    navigation: HSNavigation,
    viewModel: SendTonViewModel,
    amountInputModeViewModel: AmountInputModeViewModel,
    prefilledData: PrefilledData?,
    addressCheckerControl: AddressCheckerControl,
    onNextClick: (ProceedActionData) -> Unit,
) {
    val requiredTon = viewModel.uiState.requiredTon
    SendTonScreen(
        navigation = navigation,
        prefilledData = prefilledData,
        addressCheckerControl = addressCheckerControl,
        state = SendTonScreenState(
            title = title,
            wallet = viewModel.wallet,
            uiState = viewModel.uiState,
            amountInputType = amountInputModeViewModel.inputType,
            coinMaxAllowedDecimals = viewModel.coinMaxAllowedDecimals,
            fiatMaxAllowedDecimals = viewModel.fiatMaxAllowedDecimals,
            coinRate = viewModel.coinRate,
            displayBalance = viewModel.displayBalance,
            balanceHidden = viewModel.balanceHidden,
            feeToken = viewModel.feeToken,
            feeCoinBalance = viewModel.feeCoinBalance,
            feePrimary = viewModel.formatFeePrimary(viewModel.uiState.fee),
            feeSecondary = viewModel.formatFeeSecondary(viewModel.uiState.fee, viewModel.feeCoinRate),
            insufficientFeeBalance = viewModel.isInsufficientFeeBalance(requiredTon),
            insufficientFeeText = viewModel.insufficientRequiredTonText(requiredTon),
            offlineSignSupported = viewModel.offlineSignSupported,
        ),
        callbacks = SendTonScreenCallbacks(
            onOfflineSignClick = { navigation.slideFromRight(OfflineSignPage(SendTonViewModel::class)) },
            onNextClick = onNextClick,
            onEnterAddress = viewModel::onEnterAddress,
            onEnterAmount = viewModel::onEnterAmount,
            onEnterMemo = viewModel::onEnterMemo,
            onEncryptCommentChange = viewModel::onEncryptCommentChange,
            onRetryEncryptCommentCheck = viewModel::onRetryEncryptCommentCheck,
            onToggleAmountInputType = amountInputModeViewModel::onToggleInputType,
            onToggleHideBalance = rememberBalanceToggle(viewModel::toggleHideBalance),
            onRiskAcceptedChange = viewModel::onRiskAcceptedChange,
        ),
    )
}

@Composable
private fun SendTonScreen(
    navigation: HSNavigation,
    prefilledData: PrefilledData?,
    addressCheckerControl: AddressCheckerControl,
    state: SendTonScreenState,
    callbacks: SendTonScreenCallbacks,
) {
    val paymentAddressViewModel: AddressParserViewModel = koinViewModel {
        parametersOf(state.wallet.token, prefilledData)
    }
    ComposeAppTheme {
        SendTonContent(
            navigation = navigation,
            prefilledData = prefilledData,
            addressCheckerControl = addressCheckerControl,
            state = state,
            callbacks = callbacks,
            addressInputState = paymentAddressViewModel.addressInputState,
        )
    }
}

@Composable
private fun SendTonContent(
    navigation: HSNavigation,
    prefilledData: PrefilledData?,
    addressCheckerControl: AddressCheckerControl,
    state: SendTonScreenState,
    callbacks: SendTonScreenCallbacks,
    addressInputState: AddressInputState,
) {
    val focusRequester = remember { FocusRequester() }
    var percentageAmountUnique by remember { mutableStateOf<AmountUnique?>(null) }
    var coinAmount by remember { mutableStateOf<BigDecimal?>(null) }

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    SendScreen(
        title = state.title,
        onCloseClick = { navigation.navigateUpSafely() },
        proceedEnabled = state.onlineSendEnabled,
        onSendClick = { callbacks.onNextClick(state.uiState.proceedActionData(state.wallet)) },
        bottomOverlay = {
            TonSuggestionsBar(
                state = state,
                coinAmount = coinAmount,
                onAmountChange = { amount ->
                    coinAmount = amount
                    callbacks.onEnterAmount(amount)
                },
                onPercentageAmountUnique = { percentageAmountUnique = it },
            )
        }
    ) {
        TonAddressSection(
            state = state,
            prefilledData = prefilledData,
            textPreprocessor = addressInputState.textPreprocessor,
            navigation = navigation,
            onValueChange = callbacks.onEnterAddress,
        )
        TonAmountSection(
            state = state,
            focusRequester = focusRequester,
            amountUnique = addressInputState.amountUnique,
            percentageAmountUnique = percentageAmountUnique,
            onAmountChange = { amount ->
                coinAmount = amount
                callbacks.onEnterAmount(amount)
            },
            onToggleInputType = callbacks.onToggleAmountInputType,
        )
        TonCommentSection(state, callbacks, addressInputState.memoPrefill)
        TonFeeAndRiskSections(
            state = state,
            navigation = navigation,
            addressCheckerControl = addressCheckerControl,
            onBalanceClick = callbacks.onToggleHideBalance,
            onRiskAcceptedChange = callbacks.onRiskAcceptedChange,
        )
        TonProceedButtons(state, callbacks)
    }
}

private data class SendTonScreenState(
    val title: String,
    val wallet: Wallet,
    val uiState: SendTonUiState,
    val amountInputType: AmountInputType,
    val coinMaxAllowedDecimals: Int,
    val fiatMaxAllowedDecimals: Int,
    val coinRate: CurrencyValue?,
    val displayBalance: BigDecimal?,
    val balanceHidden: Boolean,
    val feeToken: Token?,
    val feeCoinBalance: BigDecimal?,
    val feePrimary: String,
    val feeSecondary: String,
    val insufficientFeeBalance: Boolean,
    val insufficientFeeText: String?,
    val offlineSignSupported: Boolean,
) {
    // Offline signing is not gated on the TON balance; only online sending is.
    val onlineSendEnabled: Boolean
        get() = uiState.canBeSend && !insufficientFeeBalance
}

@Composable
private fun TonCommentSection(state: SendTonScreenState, callbacks: SendTonScreenCallbacks, memoPrefill: MemoPrefill) {
    VSpacer(12.dp)
    HSMemoInput(TonKit.MAX_COMMENT_BYTES, memoPrefill, callbacks.onEnterMemo, maxBytes = TonKit.MAX_COMMENT_BYTES)
    VSpacer(12.dp)
    EncryptCommentSection(
        state.uiState.encryptComment,
        callbacks.onEncryptCommentChange,
        callbacks.onRetryEncryptCommentCheck,
    )
}

private data class SendTonScreenCallbacks(
    val onOfflineSignClick: () -> Unit,
    val onNextClick: (ProceedActionData) -> Unit,
    val onEnterAddress: (Address?) -> Unit,
    val onEnterAmount: (BigDecimal?) -> Unit,
    val onEnterMemo: (String) -> Unit,
    val onEncryptCommentChange: (Boolean) -> Unit,
    val onRetryEncryptCommentCheck: () -> Unit,
    val onToggleAmountInputType: () -> Unit,
    val onToggleHideBalance: () -> Unit,
    val onRiskAcceptedChange: (Boolean) -> Unit,
)

@Composable
private fun BoxScope.TonSuggestionsBar(
    state: SendTonScreenState,
    coinAmount: BigDecimal?,
    onAmountChange: (BigDecimal?) -> Unit,
    onPercentageAmountUnique: (AmountUnique?) -> Unit,
) {
    SendSuggestionsBar(
        availableBalance = state.uiState.availableBalance ?: BigDecimal.ZERO,
        coinDecimal = state.coinMaxAllowedDecimals,
        coinAmount = coinAmount,
        onAmountChange = onAmountChange,
        onPercentageAmountUnique = onPercentageAmountUnique,
    )
}

@Composable
private fun TonAddressSection(
    state: SendTonScreenState,
    prefilledData: PrefilledData?,
    textPreprocessor: TextPreprocessor,
    navigation: HSNavigation,
    onValueChange: (Address?) -> Unit,
) {
    Column {
        if (state.uiState.isPoisonAddress) {
            PoisonWarningCell()
            Spacer(modifier = Modifier.height(12.dp))
        }

        if (state.uiState.showAddressInput) {
            HSAddressInput(
                modifier = Modifier.padding(horizontal = 16.dp),
                initial = prefilledData?.address?.let { Address(it) },
                tokenQuery = state.wallet.token.tokenQuery,
                coinCode = state.wallet.coin.code,
                error = state.uiState.addressError,
                textPreprocessor = textPreprocessor,
                navigation = navigation,
                isPoisonAddress = state.uiState.isPoisonAddress,
                onValueChange = onValueChange,
            )
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun TonAmountSection(
    state: SendTonScreenState,
    focusRequester: FocusRequester,
    amountUnique: AmountUnique?,
    percentageAmountUnique: AmountUnique?,
    onAmountChange: (BigDecimal?) -> Unit,
    onToggleInputType: () -> Unit,
) {
    HSAmountInput(
        modifier = Modifier.padding(horizontal = 16.dp),
        focusRequester = focusRequester,
        availableBalance = state.uiState.availableBalance ?: BigDecimal.ZERO,
        caution = state.uiState.amountCaution,
        coinCode = state.wallet.coin.code,
        coinDecimal = state.coinMaxAllowedDecimals,
        fiatDecimal = state.fiatMaxAllowedDecimals,
        onClickHint = onToggleInputType,
        onValueChange = onAmountChange,
        inputType = state.amountInputType,
        rate = state.coinRate,
        amountUnique = amountUnique,
        percentageAmountUnique = percentageAmountUnique,
    )
}

@Composable
private fun TonFeeAndRiskSections(
    state: SendTonScreenState,
    navigation: HSNavigation,
    addressCheckerControl: AddressCheckerControl,
    onBalanceClick: () -> Unit,
    onRiskAcceptedChange: (Boolean) -> Unit,
) {
    Column {
        FeeInfoSection(
            tokenIn = state.wallet.token,
            displayBalance = state.displayBalance,
            balanceHidden = state.balanceHidden,
            feeToken = state.feeToken,
            feeCoinBalance = state.feeCoinBalance,
            feePrimary = state.feePrimary,
            feeSecondary = state.feeSecondary,
            insufficientFeeBalance = state.insufficientFeeBalance,
            onBalanceClicked = onBalanceClick,
            insufficientFeeText = state.insufficientFeeText,
        )

        Spacer(modifier = Modifier.height(12.dp))
        SectionUniversalLawrence {
            SwitchWithText(
                text = stringResource(Res.string.SettingsAddressChecker_RecipientCheck),
                checked = addressCheckerControl.uiState.addressCheckByBaseEnabled,
                onCheckedChange = addressCheckerControl::onCheckBaseAddressClick
            )
        }
        SmartContractCheckSection(
            token = state.wallet.token,
            navigation = navigation,
            addressCheckerControl = addressCheckerControl,
            modifier = Modifier.padding(top = 8.dp)
        )
        PoisonAddressRiskSection(
            isPoisonAddress = state.uiState.isPoisonAddress,
            riskAccepted = state.uiState.riskAccepted,
            onRiskAcceptedChange = onRiskAcceptedChange,
        )
    }
}

@Composable
private fun TonProceedButtons(
    state: SendTonScreenState,
    callbacks: SendTonScreenCallbacks,
) {
    Column {
        OfflineSignActionCell(
            supported = state.offlineSignSupported,
            enabled = state.uiState.canBeSend,
            onClick = callbacks.onOfflineSignClick,
        )

        ButtonPrimaryYellow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 24.dp),
            title = stringResource(Res.string.Send_DialogProceed),
            onClick = { callbacks.onNextClick(state.uiState.proceedActionData(state.wallet)) },
            enabled = state.onlineSendEnabled
        )
    }
}

@Composable
internal fun SendTonViewModel.insufficientRequiredTonText(requiredTon: BigDecimal?): String? {
    if (requiredTon == null || !isInsufficientFeeBalance(requiredTon)) return null
    return insufficientRequiredBalanceText(requiredTon, feeCoinBalance ?: BigDecimal.ZERO, feeToken).getString()
}

private fun SendTonUiState.proceedActionData(wallet: Wallet) =
    ProceedActionData(
        address = address?.hex,
        wallet = wallet,
        type = SendConfirmationPage.Type.Ton,
    )
