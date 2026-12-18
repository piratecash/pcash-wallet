package cash.p.terminal.modules.send.monero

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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cash.p.terminal.core.MoneroSpendReadiness
import cash.p.terminal.core.requiresTrezorPreparation
import cash.p.terminal.core.ISendMoneroAdapter
import cash.p.terminal.core.isEligibleForMoneroFullWalletRecovery
import cash.p.terminal.entities.Address
import cash.p.terminal.modules.address.AddressParserViewModel
import cash.p.terminal.modules.address.AddressInputState
import cash.p.terminal.modules.address.AmountUnique
import cash.p.terminal.modules.address.HSAddressInput
import cash.p.terminal.modules.amount.AmountInputModeViewModel
import cash.p.terminal.modules.amount.AmountInputType
import cash.p.terminal.modules.amount.HSAmountInput
import cash.p.terminal.modules.evmfee.Cautions
import cash.p.terminal.modules.balance.monero.MoneroAwaitingAmounts
import cash.p.terminal.modules.balance.monero.MoneroAwaitingBalance
import cash.p.terminal.modules.balance.monero.MoneroAwaitingInfo
import cash.p.terminal.modules.fee.FeeInfoSection
import cash.p.terminal.modules.memo.HSMemoInput
import cash.p.terminal.modules.balance.token.MoneroSendPreparationBottomSheet
import cash.p.terminal.modules.send.SendConfirmationPage
import cash.p.terminal.modules.send.SendPage.ProceedActionData
import cash.p.terminal.modules.send.SendScreen
import cash.p.terminal.modules.send.SendSuggestionsBar
import cash.p.terminal.modules.send.SendUiState
import cash.p.terminal.modules.send.address.AddressCheckerControl
import cash.p.terminal.modules.send.address.SmartContractCheckSection
import cash.p.terminal.modules.send.offline.OfflineSignActionCell
import cash.p.terminal.modules.send.offline.OfflineSignPage
import cash.p.terminal.modules.sendtokenselect.PrefilledData
import cash.p.terminal.modules.send.hardwareWalletUserMessageRes
import cash.p.terminal.modules.send.isHardwareWalletCancelled
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.ui.compose.components.PoisonAddressRiskSection
import cash.p.terminal.ui.compose.components.PoisonWarningCell
import cash.p.terminal.ui.compose.components.TextPreprocessor
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.SectionUniversalLawrence
import cash.p.terminal.ui_compose.components.SwitchWithText
import cash.p.terminal.ui_compose.components.TextImportantWarning
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.Wallet
import io.horizontalsystems.core.entities.CurrencyValue
import java.math.BigDecimal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import co.touchlab.kermit.Logger
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Send_DialogProceed
import cash.p.terminal.resources.SettingsAddressChecker_RecipientCheck
import cash.p.terminal.resources.monero_prepare_trezor_description
import cash.p.terminal.resources.send_confirmation_syncing_warning
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import cash.p.terminal.modules.send.rememberBalanceToggle

private val logger = Logger.withTag("SendMoneroScreen")

@Composable
fun SendMoneroPageContent(
    title: String,
    navigation: HSNavigation,
    viewModel: SendMoneroViewModel,
    amountInputModeViewModel: AmountInputModeViewModel,
    prefilledData: PrefilledData?,
    addressCheckerControl: AddressCheckerControl,
    onNextClick: (ProceedActionData) -> Unit,
) {
    val spendReadiness by viewModel.adapter.spendReadiness.collectAsStateWithLifecycle()
    SendMoneroScreen(
        navigation = navigation,
        prefilledData = prefilledData,
        addressCheckerControl = addressCheckerControl,
        state = SendMoneroScreenState(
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
            feePrimary = viewModel.formatFeePrimary(viewModel.fee),
            feeSecondary = viewModel.formatFeeSecondary(viewModel.fee, viewModel.feeCoinRate),
            insufficientFeeBalance = viewModel.isInsufficientFeeBalance(viewModel.fee),
            offlineSignSupported = viewModel.offlineSignSupported,
            spendReadiness = spendReadiness,
            adapter = viewModel.adapter,
            moneroAwaiting = viewModel.moneroAwaiting,
            moneroAwaitingAmounts = viewModel.moneroAwaitingAmounts,
        ),
        callbacks = SendMoneroScreenCallbacks(
            onOfflineSignClick = { navigation.slideFromRight(OfflineSignPage(SendMoneroViewModel::class)) },
            onNextClick = onNextClick,
            onEnterAddress = viewModel::onEnterAddress,
            onEnterAmount = viewModel::onEnterAmount,
            onEnterMemo = viewModel::onEnterMemo,
            onToggleAmountInputType = amountInputModeViewModel::onToggleInputType,
            onToggleHideBalance = rememberBalanceToggle(viewModel::toggleHideBalance),
            onRiskAcceptedChange = viewModel::onRiskAcceptedChange,
        ),
    )
}

@Composable
private fun SendMoneroScreen(
    navigation: HSNavigation,
    prefilledData: PrefilledData?,
    addressCheckerControl: AddressCheckerControl,
    state: SendMoneroScreenState,
    callbacks: SendMoneroScreenCallbacks,
) {
    val paymentAddressViewModel: AddressParserViewModel = koinViewModel {
        parametersOf(state.wallet.token, prefilledData)
    }
    ComposeAppTheme {
        SendMoneroContent(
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
private fun SendMoneroContent(
    navigation: HSNavigation,
    prefilledData: PrefilledData?,
    addressCheckerControl: AddressCheckerControl,
    state: SendMoneroScreenState,
    callbacks: SendMoneroScreenCallbacks,
    addressInputState: AddressInputState,
) {
    val focusRequester = remember { FocusRequester() }
    var percentageAmountUnique by remember { mutableStateOf<AmountUnique?>(null) }
    var coinAmount by remember { mutableStateOf<BigDecimal?>(null) }
    val onProceed = { callbacks.onNextClick(state.uiState.proceedActionData(state.wallet)) }

    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    SendScreen(
        title = state.title,
        onCloseClick = { navigation.navigateUpSafely() },
        proceedEnabled = state.uiState.canBeSend,
        onSendClick = onProceed,
        bottomOverlay = {
            MoneroSuggestionsBar(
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
        MoneroAddressSection(
            state = state,
            prefilledData = prefilledData,
            textPreprocessor = addressInputState.textPreprocessor,
            navigation = navigation,
            onValueChange = callbacks.onEnterAddress,
        )
        MoneroAmountSection(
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
        VSpacer(12.dp)
        HSMemoInput(120, addressInputState.memoPrefill, callbacks.onEnterMemo)
        VSpacer(12.dp)
        MoneroFeeAndRiskSections(
            state = state,
            navigation = navigation,
            addressCheckerControl = addressCheckerControl,
            onBalanceClick = callbacks.onToggleHideBalance,
            onRiskAcceptedChange = callbacks.onRiskAcceptedChange,
        )
        MoneroProceedButtons(state, callbacks, onProceed)
    }
}

private data class SendMoneroScreenState(
    val title: String,
    val wallet: Wallet,
    val uiState: SendUiState,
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
    val offlineSignSupported: Boolean,
    val spendReadiness: MoneroSpendReadiness,
    val adapter: ISendMoneroAdapter,
    val moneroAwaiting: MoneroAwaitingInfo?,
    val moneroAwaitingAmounts: MoneroAwaitingAmounts?,
)

private data class SendMoneroScreenCallbacks(
    val onOfflineSignClick: () -> Unit,
    val onNextClick: (ProceedActionData) -> Unit,
    val onEnterAddress: (Address?) -> Unit,
    val onEnterAmount: (BigDecimal?) -> Unit,
    val onEnterMemo: (String) -> Unit,
    val onToggleAmountInputType: () -> Unit,
    val onToggleHideBalance: () -> Unit,
    val onRiskAcceptedChange: (Boolean) -> Unit,
)

@Composable
private fun BoxScope.MoneroSuggestionsBar(
    state: SendMoneroScreenState,
    coinAmount: BigDecimal?,
    onAmountChange: (BigDecimal?) -> Unit,
    onPercentageAmountUnique: (AmountUnique?) -> Unit,
) {
    SendSuggestionsBar(
        availableBalance = state.uiState.availableBalance,
        coinDecimal = state.coinMaxAllowedDecimals,
        coinAmount = coinAmount,
        onAmountChange = onAmountChange,
        onPercentageAmountUnique = onPercentageAmountUnique,
    )
}

@Composable
private fun MoneroAddressSection(
    state: SendMoneroScreenState,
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
private fun MoneroAmountSection(
    state: SendMoneroScreenState,
    focusRequester: FocusRequester,
    amountUnique: AmountUnique?,
    percentageAmountUnique: AmountUnique?,
    onAmountChange: (BigDecimal?) -> Unit,
    onToggleInputType: () -> Unit,
) {
    HSAmountInput(
        modifier = Modifier.padding(horizontal = 16.dp),
        focusRequester = focusRequester,
        availableBalance = state.uiState.availableBalance,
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
private fun MoneroFeeAndRiskSections(
    state: SendMoneroScreenState,
    navigation: HSNavigation,
    addressCheckerControl: AddressCheckerControl,
    onBalanceClick: () -> Unit,
    onRiskAcceptedChange: (Boolean) -> Unit,
) {
    Column {
        MoneroAwaitingBalance(state.moneroAwaiting, state.moneroAwaitingAmounts, state.balanceHidden) { awaitingRow ->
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
                awaitingBalance = awaitingRow,
            )
        }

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
        if (state.uiState.cautions.isNotEmpty() &&
            state.uiState.amountCaution == null &&
            state.uiState.addressError == null
        ) {
            Cautions(state.uiState.cautions)
        }
        PoisonAddressRiskSection(
            isPoisonAddress = state.uiState.isPoisonAddress,
            riskAccepted = state.uiState.riskAccepted,
            onRiskAcceptedChange = onRiskAcceptedChange,
        )
    }
}

@Composable
private fun MoneroProceedButtons(
    state: SendMoneroScreenState,
    callbacks: SendMoneroScreenCallbacks,
    onProceed: () -> Unit,
) {
    MoneroLiveRefreshPreparation(state.adapter, state.spendReadiness)
    Column {
        when {
            state.spendReadiness.requiresTrezorPreparation() -> {
                TextImportantWarning(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    text = stringResource(Res.string.monero_prepare_trezor_description),
                )
            }

            state.spendReadiness == MoneroSpendReadiness.Ready -> Unit
            else -> {
                TextImportantWarning(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    text = stringResource(Res.string.send_confirmation_syncing_warning),
                )
            }
        }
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
            onClick = onProceed,
            enabled =
                state.uiState.canBeSend &&
                    state.spendReadiness == MoneroSpendReadiness.Ready,
        )
    }
}

@Composable
private fun MoneroLiveRefreshPreparation(
    adapter: ISendMoneroAdapter,
    spendReadiness: MoneroSpendReadiness,
) {
    var preparationJob by remember { mutableStateOf<Job?>(null) }
    var preparationInProgress by remember { mutableStateOf(false) }
    var preparationError by remember { mutableStateOf<StringResource?>(null) }
    var fullWalletRecoveryAvailable by remember { mutableStateOf(false) }
    var showPreparation by remember { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()
    fun startPreparation(fullWalletRecovery: Boolean = false) {
        if (preparationInProgress) return
        preparationError = null
        fullWalletRecoveryAvailable = false
        preparationInProgress = true
        preparationJob = coroutineScope.launch {
            try {
                if (fullWalletRecovery) {
                    adapter.fullWalletRecovery()
                } else {
                    adapter.refreshHardwareKeyImages()
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (!error.isHardwareWalletCancelled()) {
                    logger.e(error) { "Monero Live Refresh failed" }
                    preparationError = error.hardwareWalletUserMessageRes()
                    fullWalletRecoveryAvailable =
                        !fullWalletRecovery && error.isEligibleForMoneroFullWalletRecovery()
                }
            } finally {
                preparationInProgress = false
            }
        }
    }

    LaunchedEffect(spendReadiness) {
        if (!spendReadiness.requiresTrezorPreparation() || preparationInProgress) {
            return@LaunchedEffect
        }
        showPreparation = true
        startPreparation()
    }

    if (showPreparation && spendReadiness.requiresTrezorPreparation()) {
        // Only Trezor readiness needs this preparation.
        MoneroSendPreparationBottomSheet(
            ledgerWallet = false,
            syncInProgress = preparationInProgress,
            error = preparationError,
            fullWalletRecoveryAvailable = fullWalletRecoveryAvailable,
            onSync = {
                startPreparation()
            },
            onFullWalletRecovery = {
                startPreparation(fullWalletRecovery = true)
            },
            onDismiss = {
                preparationJob?.cancel()
                preparationInProgress = false
                preparationError = null
                showPreparation = false
            },
        )
    }
}

private fun SendUiState.proceedActionData(wallet: Wallet) =
    ProceedActionData(
        address = address?.hex,
        wallet = wallet,
        type = SendConfirmationPage.Type.Monero,
    )
