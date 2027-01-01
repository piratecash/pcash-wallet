package cash.p.terminal.modules.send.zcash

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
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import cash.p.terminal.entities.Address
import cash.p.terminal.modules.address.AddressParserViewModel
import cash.p.terminal.modules.address.HSAddressInput
import cash.p.terminal.modules.address.AmountUnique
import cash.p.terminal.modules.amount.AmountInputModeViewModel
import cash.p.terminal.modules.amount.HSAmountInput
import cash.p.terminal.modules.fee.FeeInfoSection
import cash.p.terminal.modules.memo.HSMemoInput
import cash.p.terminal.modules.send.SendConfirmationPage
import cash.p.terminal.modules.send.SendPage.ProceedActionData
import cash.p.terminal.modules.send.SendScreen
import cash.p.terminal.modules.send.SendSuggestionsBar
import cash.p.terminal.modules.send.address.AddressCheckerControl
import cash.p.terminal.modules.send.address.SmartContractCheckSection
import cash.p.terminal.modules.send.offline.OfflineSignActionCell
import cash.p.terminal.modules.send.offline.OfflineSignPage
import cash.p.terminal.modules.sendtokenselect.PrefilledData
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.ui.compose.components.PoisonAddressRiskSection
import cash.p.terminal.ui.compose.components.PoisonWarningCell
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.InfoText
import cash.p.terminal.ui_compose.components.SectionUniversalLawrence
import cash.p.terminal.ui_compose.components.SwitchWithText
import cash.p.terminal.ui_compose.components.TextImportantWarning
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import java.math.BigDecimal
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Send_DialogProceed
import cash.p.terminal.resources.send_encrypt_comment_private
import cash.p.terminal.resources.send_zcash_memo_rejected
import cash.p.terminal.resources.send_zcash_public_transfer
import cash.p.terminal.resources.SettingsAddressChecker_RecipientCheck
import cash.p.terminal.resources.zcash_receive_post_quantum_server_unsupported
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import cash.p.terminal.modules.send.rememberBalanceToggle

@Composable
fun SendZCashPageContent(
    title: String,
    navigation: HSNavigation,
    viewModel: SendZCashViewModel,
    amountInputModeViewModel: AmountInputModeViewModel,
    prefilledData: PrefilledData?,
    addressCheckerControl: AddressCheckerControl,
    onNextClick: (ProceedActionData) -> Unit,
) {
    SendZCashScreen(
        title = title,
        navigation = navigation,
        viewModel = viewModel,
        amountInputModeViewModel = amountInputModeViewModel,
        prefilledData = prefilledData,
        addressCheckerControl = addressCheckerControl,
        onNextClick = onNextClick,
        onOfflineSignClick = { navigation.slideFromRight(OfflineSignPage(SendZCashViewModel::class)) },
    )
}

@Composable
private fun SendZCashScreen(
    title: String,
    navigation: HSNavigation,
    viewModel: SendZCashViewModel,
    amountInputModeViewModel: AmountInputModeViewModel,
    prefilledData: PrefilledData?,
    addressCheckerControl: AddressCheckerControl,
    onNextClick: (ProceedActionData) -> Unit,
    onOfflineSignClick: () -> Unit,
) {
    val wallet = viewModel.wallet
    val uiState = viewModel.uiState

    val availableBalance = uiState.availableBalance
    val amountCaution = uiState.amountCaution
    val fee = uiState.fee
    val proceedEnabled = uiState.canBeSend
    val memoIsAllowed = uiState.memoIsAllowed
    val memoIsVisible = memoIsAllowed || uiState.memoRejected
    val amountInputType = amountInputModeViewModel.inputType

    val paymentAddressViewModel = koinViewModel<AddressParserViewModel> { parametersOf(wallet.token, prefilledData) }
    val amountUnique = paymentAddressViewModel.amountUnique

    ComposeAppTheme {
        val focusRequester = remember { FocusRequester() }
        var percentageAmountUnique by remember { mutableStateOf<AmountUnique?>(null) }
        var coinAmount by remember { mutableStateOf<BigDecimal?>(null) }

        LaunchedEffect(Unit) {
            focusRequester.requestFocus()
        }

        SendScreen(
            title = title,
            onCloseClick = { navigation.navigateUpSafely() },
            proceedEnabled = proceedEnabled,
            onSendClick = {
                onNextClick(
                    ProceedActionData(
                        address = uiState.address?.hex,
                        wallet = wallet,
                        type = SendConfirmationPage.Type.ZCash,
                    )
                )
            },
            bottomOverlay = {
                SendSuggestionsBar(
                    availableBalance = availableBalance,
                    coinDecimal = viewModel.coinMaxAllowedDecimals,
                    coinAmount = coinAmount,
                    onAmountChange = { amount ->
                        coinAmount = amount
                        viewModel.onEnterAmount(amount)
                    },
                    onPercentageAmountUnique = { percentageAmountUnique = it },
                )
            }
        ) {
            if (uiState.isPoisonAddress) {
                PoisonWarningCell()
                Spacer(modifier = Modifier.height(12.dp))
            }

            if (uiState.showAddressInput) {
                HSAddressInput(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    initial = prefilledData?.address?.let { Address(it) },
                    tokenQuery = wallet.token.tokenQuery,
                    coinCode = wallet.coin.code,
                    error = uiState.addressError,
                    textPreprocessor = paymentAddressViewModel,
                    navigation = navigation,
                    isPoisonAddress = uiState.isPoisonAddress,
                    onValueChange = { viewModel.onEnterAddress(it) },
                )
                Spacer(modifier = Modifier.height(12.dp))
            }

            if (uiState.postQuantumRecipientUnseen) {
                TextImportantWarning(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    text = stringResource(Res.string.zcash_receive_post_quantum_server_unsupported),
                )
                Spacer(modifier = Modifier.height(12.dp))
            }

            if (uiState.paysPublicly) {
                TextImportantWarning(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    text = stringResource(Res.string.send_zcash_public_transfer),
                )
                Spacer(modifier = Modifier.height(12.dp))
            }

            val displayedAmountCaution = if (uiState.showAddressInput) {
                amountCaution
            } else {
                amountCaution ?: uiState.addressError?.let(::zcashSendCaution)
            }

            HSAmountInput(
                modifier = Modifier.padding(horizontal = 16.dp),
                focusRequester = focusRequester,
                availableBalance = availableBalance,
                caution = displayedAmountCaution,
                coinCode = wallet.coin.code,
                coinDecimal = viewModel.coinMaxAllowedDecimals,
                fiatDecimal = viewModel.fiatMaxAllowedDecimals,
                onClickHint = {
                    amountInputModeViewModel.onToggleInputType()
                },
                onValueChange = {
                    coinAmount = it
                    viewModel.onEnterAmount(it)
                },
                inputType = amountInputType,
                rate = viewModel.coinRate,
                amountUnique = amountUnique,
                percentageAmountUnique = percentageAmountUnique,
            )

            if (memoIsVisible) {
                VSpacer(12.dp)
            }
            HSMemoInput(
                maxLength = viewModel.memoMaxBytes,
                memoPrefill = paymentAddressViewModel.addressInputState.memoPrefill,
                onValueChange = viewModel::onEnterMemo,
                visible = memoIsVisible,
                maxBytes = viewModel.memoMaxBytes,
                reportWhenHidden = true,
                error = stringResource(Res.string.send_zcash_memo_rejected).takeIf { uiState.memoRejected },
            )
            if (memoIsAllowed) {
                InfoText(text = stringResource(Res.string.send_encrypt_comment_private), paddingBottom = 0.dp)
            }

            VSpacer(12.dp)
            FeeInfoSection(
                tokenIn = wallet.token,
                displayBalance = viewModel.displayBalance,
                balanceHidden = viewModel.balanceHidden,
                feeToken = viewModel.feeToken,
                feeCoinBalance = viewModel.feeCoinBalance,
                feePrimary = viewModel.formatFeePrimary(fee),
                feeSecondary = viewModel.formatFeeSecondary(fee, viewModel.coinRate),
                insufficientFeeBalance = viewModel.isInsufficientFeeBalance(fee),
                onBalanceClicked = rememberBalanceToggle(viewModel::toggleHideBalance),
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
                token = wallet.token,
                navigation = navigation,
                addressCheckerControl = addressCheckerControl,
                modifier = Modifier.padding(top = 8.dp)
            )

            PoisonAddressRiskSection(
                isPoisonAddress = uiState.isPoisonAddress,
                riskAccepted = uiState.riskAccepted,
                onRiskAcceptedChange = { viewModel.onRiskAcceptedChange(it) },
            )

            OfflineSignActionCell(
                supported = viewModel.offlineSignSupported,
                enabled = proceedEnabled,
                onClick = onOfflineSignClick,
            )

            ButtonPrimaryYellow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 24.dp),
                title = stringResource(Res.string.Send_DialogProceed),
                onClick = {
                    onNextClick(
                        ProceedActionData(
                            address = uiState.address?.hex,
                            wallet = wallet,
                            type = SendConfirmationPage.Type.ZCash,
                        )
                    )
                },
                enabled = proceedEnabled
            )
        }
    }
}
