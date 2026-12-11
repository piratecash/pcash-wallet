package cash.p.terminal.modules.send.evm

import cash.p.terminal.modules.premium.PremiumAmountHint
import cash.p.terminal.modules.premium.rememberPremiumLossCheck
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
import cash.p.terminal.modules.address.AddressParserViewModel
import cash.p.terminal.modules.address.AmountUnique
import cash.p.terminal.modules.address.HSAddressInput
import cash.p.terminal.modules.amount.AmountInputModeViewModel
import cash.p.terminal.modules.amount.HSAmountInput
import cash.p.terminal.modules.fee.FeeInfoSection
import cash.p.terminal.modules.evmfee.Cautions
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
import cash.p.terminal.navigation.PageResumeEffect
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.ui.compose.components.PoisonAddressRiskSection
import cash.p.terminal.ui.compose.components.PoisonWarningCell
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.SectionUniversalLawrence
import cash.p.terminal.ui_compose.components.SwitchWithText
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.Wallet
import java.math.BigDecimal
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Send_DialogProceed
import cash.p.terminal.resources.SettingsAddressChecker_RecipientCheck
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import cash.p.terminal.modules.send.rememberBalanceToggle

@Composable
internal fun SendEvmPageContent(
    title: String,
    navigation: HSNavigation,
    viewModel: SendEvmViewModel,
    amountInputModeViewModel: AmountInputModeViewModel,
    wallet: Wallet,
    amount: BigDecimal?,
    addressCheckerControl: AddressCheckerControl,
    onNextClick: (ProceedActionData) -> Unit,
) {
    SendEvmScreen(
        title = title,
        navigation = navigation,
        viewModel = viewModel,
        amountInputModeViewModel = amountInputModeViewModel,
        wallet = wallet,
        amount = amount,
        addressCheckerControl = addressCheckerControl,
        actions = SendEvmScreenActions(
            onNextClick = onNextClick,
            onOfflineSignClick = { navigation.slideFromRight(OfflineSignPage(SendEvmViewModel::class)) },
        ),
    )
}

private data class SendEvmScreenActions(
    val onNextClick: (ProceedActionData) -> Unit,
    val onOfflineSignClick: () -> Unit,
)

@Composable
private fun SendEvmScreen(
    title: String,
    navigation: HSNavigation,
    viewModel: SendEvmViewModel,
    amountInputModeViewModel: AmountInputModeViewModel,
    wallet: Wallet,
    amount: BigDecimal?,
    addressCheckerControl: AddressCheckerControl,
    actions: SendEvmScreenActions,
) {
    val uiState = viewModel.uiState

    val availableBalance = uiState.availableBalance
    val addressError = uiState.addressError
    val amountCaution = uiState.amountCaution
    val proceedEnabled = uiState.canBeSend
    val amountInputType = amountInputModeViewModel.inputType

    val paymentAddressViewModel = koinViewModel<AddressParserViewModel> {
        parametersOf(wallet.token, PrefilledData(uiState.address?.hex.orEmpty(), amount))
    }
    val amountUnique = paymentAddressViewModel.amountUnique

    ComposeAppTheme {
        val focusRequester = remember { FocusRequester() }
        var percentageAmountUnique by remember { mutableStateOf<AmountUnique?>(null) }
        var coinAmount by remember { mutableStateOf<BigDecimal?>(null) }
        val maxAmount = viewModel.spendableForMax(availableBalance)
        val premiumLossCheck = navigation.rememberPremiumLossCheck { free ->
            percentageAmountUnique = AmountUnique(free)
            coinAmount = free
            viewModel.onEnterAmount(free)
        }
        // The check and the confirmation must see one draft: an edit while the check runs drops the proceed.
        fun checkedProceed(proceed: (recipient: String?) -> Unit) {
            val draft = viewModel.premiumDraft()
            premiumLossCheck.run({ viewModel.premiumLossSheet(draft) }, viewModel.balanceHidden) {
                if (viewModel.isCurrent(draft)) proceed(draft.recipient)
            }
        }
        val onProceed = {
            checkedProceed { recipient ->
                actions.onNextClick(
                    ProceedActionData(
                        address = recipient,
                        wallet = wallet,
                        type = SendConfirmationPage.Type.Evm,
                    )
                )
            }
        }

        LaunchedEffect(Unit) {
            focusRequester.requestFocus()
        }

        val maxAmountUnique = viewModel.maxAmountUnique
        LaunchedEffect(maxAmountUnique) {
            maxAmountUnique?.let {
                // Otherwise the older percentage pick replays once the correction is consumed.
                percentageAmountUnique = null
                coinAmount = it.amount
            }
        }

        PageResumeEffect(onResume = viewModel::onAmountScreenResumed, onPause = {})

        SendScreen(
            title = title,
            proceedEnabled = proceedEnabled,
            onCloseClick = { navigation.navigateUpSafely() },
            onSendClick = onProceed,
            bottomOverlay = {
                SendSuggestionsBar(
                    availableBalance = maxAmount,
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
                    initial = uiState.address,
                    tokenQuery = wallet.token.tokenQuery,
                    coinCode = wallet.coin.code,
                    error = addressError,
                    textPreprocessor = paymentAddressViewModel,
                    navigation = navigation,
                    onValueChange = { viewModel.onEnterAddress(it) },
                    isPoisonAddress = uiState.isPoisonAddress,
                )
                Spacer(modifier = Modifier.height(12.dp))
            }

            HSAmountInput(
                modifier = Modifier.padding(horizontal = 16.dp),
                focusRequester = focusRequester,
                availableBalance = maxAmount,
                caution = amountCaution,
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
                // Read straight from the ViewModel: a local copy could outlive a newer manual input.
                percentageAmountUnique = maxAmountUnique ?: percentageAmountUnique,
            )
            viewModel.premiumHint()?.let { PremiumAmountHint(it, viewModel.balanceHidden) }

            VSpacer(height = 12.dp)
            FeeInfoSection(
                tokenIn = wallet.token,
                displayBalance = viewModel.displayBalance,
                balanceHidden = viewModel.balanceHidden,
                feeToken = viewModel.feeToken,
                feeCoinBalance = viewModel.feeCoinBalance,
                feePrimary = viewModel.formatFeePrimary(uiState.fee),
                feeSecondary = viewModel.formatFeeSecondary(uiState.fee, viewModel.feeCoinRate),
                insufficientFeeBalance = viewModel.isInsufficientFeeBalance(uiState.fee),
                onBalanceClicked = rememberBalanceToggle(viewModel::toggleHideBalance),
                feeLoading = uiState.feeLoading,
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

            if (uiState.cautions.isNotEmpty() && amountCaution == null && addressError == null) {
                Cautions(uiState.cautions)
            }

            PoisonAddressRiskSection(
                isPoisonAddress = uiState.isPoisonAddress,
                riskAccepted = uiState.riskAccepted,
                onRiskAcceptedChange = { viewModel.onRiskAcceptedChange(it) },
            )

            OfflineSignActionCell(
                supported = viewModel.offlineSignSupported,
                enabled = proceedEnabled,
                onClick = { checkedProceed { actions.onOfflineSignClick() } },
            )

            ButtonPrimaryYellow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 24.dp),
                title = stringResource(Res.string.Send_DialogProceed),
                onClick = onProceed,
                enabled = proceedEnabled && !premiumLossCheck.checking,
                loadingIndicator = premiumLossCheck.checking,
            )
        }
    }
}
