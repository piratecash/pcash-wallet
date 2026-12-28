package cash.p.terminal.modules.send.bitcoin

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import cash.p.terminal.entities.Address
import cash.p.terminal.modules.address.AddressParserViewModel
import cash.p.terminal.modules.address.AmountUnique
import cash.p.terminal.modules.address.HSAddressInput
import cash.p.terminal.modules.amount.AmountInputModeViewModel
import cash.p.terminal.modules.amount.rememberAmountUnit
import cash.p.terminal.modules.amount.HSAmountInput
import cash.p.terminal.modules.fee.FeeInfoSection
import cash.p.terminal.modules.fee.FeeSpeedCard
import cash.p.terminal.modules.memo.HSMemoInput
import cash.p.terminal.modules.send.SendBtcAdvancedSettingsPage
import cash.p.terminal.modules.send.SendConfirmationPage
import cash.p.terminal.modules.send.SendPage.ProceedActionData
import cash.p.terminal.modules.send.SendSuggestionsBar
import cash.p.terminal.modules.send.address.AddressCheckerControl
import cash.p.terminal.modules.send.address.SmartContractCheckSection
import cash.p.terminal.modules.send.bitcoin.advanced.FeeRateCaution
import cash.p.terminal.modules.send.UtxoExpertModePage
import cash.p.terminal.modules.send.offline.OfflineSignActionCell
import cash.p.terminal.modules.send.offline.OfflineSignPage
import cash.p.terminal.modules.sendtokenselect.PrefilledData
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.navigation.slideFromRightSafely
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.SendEvmSettings_Title
import cash.p.terminal.resources.Send_DialogProceed
import cash.p.terminal.resources.ic_manage_2
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.ui.compose.components.PoisonAddressRiskSection
import cash.p.terminal.ui.compose.components.PoisonWarningCell
import cash.p.terminal.ui.compose.components.SuggestionsBarHeight
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.CellUniversalLawrenceSection
import cash.p.terminal.ui_compose.components.HSpacer
import cash.p.terminal.ui_compose.components.HsBackButton
import cash.p.terminal.ui_compose.components.MenuItem
import cash.p.terminal.ui_compose.components.RowUniversal
import cash.p.terminal.ui_compose.components.SectionUniversalLawrence
import cash.p.terminal.ui_compose.components.SwitchWithText
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.subhead2_grey
import cash.p.terminal.ui_compose.components.subhead2_leah
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import java.math.BigDecimal
import cash.p.terminal.resources.Send_Utxos
import cash.p.terminal.resources.SettingsAddressChecker_RecipientCheck
import cash.p.terminal.resources.ic_arrow_right
import cash.p.terminal.resources.ic_edit_20
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import cash.p.terminal.modules.send.rememberBalanceToggle


@Composable
internal fun SendBitcoinScreen(
    title: String,
    navigation: HSNavigation,
    viewModel: SendBitcoinViewModel,
    amountInputModeViewModel: AmountInputModeViewModel,
    prefilledData: PrefilledData?,
    addressCheckerControl: AddressCheckerControl,
    onNextClick: (ProceedActionData) -> Unit,
) {
    val wallet = viewModel.wallet
    val uiState = viewModel.uiState

    val availableBalance = uiState.availableBalance
    val amountCaution = uiState.amountCaution
    val fee = uiState.fee
    val proceedEnabled = uiState.canBeSend
    val amountInputType = amountInputModeViewModel.inputType

    val rate = viewModel.coinRate

    val paymentAddressViewModel = koinViewModel<AddressParserViewModel> { parametersOf(wallet.token, prefilledData) }
    val amountUnique = paymentAddressViewModel.amountUnique

    ComposeAppTheme {
        val focusRequester = remember { FocusRequester() }
        var percentageAmountUnique by remember { mutableStateOf<AmountUnique?>(null) }
        var coinAmount by remember { mutableStateOf<BigDecimal?>(null) }

        LaunchedEffect(Unit) {
            focusRequester.requestFocus()
        }

        Column(modifier = Modifier.background(color = ComposeAppTheme.colors.backgroundBase)) {
            AppBar(
                title = title,
                navigationIcon = {
                    HsBackButton(onClick = { navigation.navigateUpSafely() })
                },
                menuItems = if (uiState.isAdvancedSettingsAvailable) {
                    listOf(
                        MenuItem(
                            title = TranslatableString.ResString(Res.string.SendEvmSettings_Title),
                            icon = Res.drawable.ic_manage_2,
                            tint = ComposeAppTheme.colors.brandDefault,
                            onClick = { navigation.slideFromRight(SendBtcAdvancedSettingsPage()) }
                        ),
                        MenuItem(
                            title = TranslatableString.ResString(Res.string.Send_DialogProceed),
                            tint = ComposeAppTheme.colors.brandDefault,
                            enabled = proceedEnabled,
                            onClick = {
                                onNextClick(
                                    ProceedActionData(
                                        address = uiState.address?.hex,
                                        wallet = wallet,
                                        type = SendConfirmationPage.Type.Bitcoin,
                                    )
                                )
                            }
                        ),
                    )
                } else {
                    emptyList()
                }
            )

            Box(modifier = Modifier.weight(1f)) {
                Column(
                    modifier = Modifier
                        .imePadding()
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = SuggestionsBarHeight)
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

                    HSAmountInput(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        focusRequester = focusRequester,
                        availableBalance = availableBalance ?: BigDecimal.ZERO,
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
                        rate = rate,
                        amountUnique = amountUnique,
                        percentageAmountUnique = percentageAmountUnique,
                        unit = rememberAmountUnit(wallet.token),
                    )

                    if (uiState.isMemoAvailable) {
                        VSpacer(12.dp)
                    }
                    HSMemoInput(
                        maxLength = viewModel.memoMaxBytes,
                        memoPrefill = paymentAddressViewModel.addressInputState.memoPrefill,
                        onValueChange = viewModel::onEnterMemo,
                        visible = uiState.isMemoAvailable,
                        maxBytes = viewModel.memoMaxBytes,
                    )

                    uiState.utxoData?.let { utxoData ->
                        Spacer(modifier = Modifier.height(12.dp))
                        CellUniversalLawrenceSection(listOf {
                            UtxoCell(
                                utxoData = utxoData,
                                onClick = { navigation.slideFromRight(UtxoExpertModePage()) }
                            )
                        })
                    }

                    VSpacer(height = 12.dp)
                    FeeInfoSection(
                        tokenIn = wallet.token,
                        displayBalance = viewModel.displayBalance,
                        balanceHidden = viewModel.balanceHidden,
                        feeToken = viewModel.feeToken,
                        feeCoinBalance = viewModel.feeCoinBalance,
                        feePrimary = viewModel.formatFeePrimary(fee),
                        feeSecondary = viewModel.formatFeeSecondary(fee, rate),
                        insufficientFeeBalance = viewModel.isInsufficientFeeBalance(fee),
                        onBalanceClicked = rememberBalanceToggle(viewModel::toggleHideBalance),
                        feeLoading = uiState.feeRate == null,
                        feeContent = uiState.feeSpeed?.let { feeSpeed ->
                            {
                                FeeSpeedCard(
                                    state = feeSpeed,
                                    balanceHidden = viewModel.balanceHidden,
                                    onToggle = viewModel::toggleFeeSpeed,
                                    onSelect = viewModel::selectFeeSpeed,
                                    onManualClick = { navigation.slideFromRightSafely(SendBtcAdvancedSettingsPage()) },
                                )
                            }
                        },
                    )

                    listOfNotNull(uiState.feeRateCaution, uiState.ledgerTaprootCaution).forEach {
                        FeeRateCaution(
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
                            feeRateCaution = it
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
                        onClick = { navigation.slideFromRight(OfflineSignPage(SendBitcoinViewModel::class)) },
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
                                    type = SendConfirmationPage.Type.Bitcoin,
                                )
                            )
                        },
                        enabled = proceedEnabled
                    )
                }
                SendSuggestionsBar(
                    availableBalance = availableBalance ?: BigDecimal.ZERO,
                    coinDecimal = viewModel.coinMaxAllowedDecimals,
                    coinAmount = coinAmount,
                    onAmountChange = { amount ->
                        coinAmount = amount
                        viewModel.onEnterAmount(amount)
                    },
                    onPercentageAmountUnique = { percentageAmountUnique = it },
                )
            }
        }
    }
}

@Composable
fun UtxoCell(
    utxoData: SendBitcoinModule.UtxoData,
    onClick: () -> Unit
) {
    RowUniversal(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        onClick = onClick
    ) {
        subhead2_grey(
            text = stringResource(Res.string.Send_Utxos),
            modifier = Modifier.weight(1f)
        )
        subhead2_leah(text = utxoData.value)
        HSpacer(8.dp)
        when (utxoData.type) {
            SendBitcoinModule.UtxoType.Auto -> {
                Icon(
                    painter = painterResource(Res.drawable.ic_edit_20),
                    contentDescription = null,
                    tint = ComposeAppTheme.colors.iconSecondary
                )
            }

            SendBitcoinModule.UtxoType.Manual -> {
                Icon(
                    painter = painterResource(Res.drawable.ic_edit_20),
                    contentDescription = null,
                    tint = ComposeAppTheme.colors.brandDefault
                )
            }

            null -> {
                Icon(
                    painter = painterResource(Res.drawable.ic_arrow_right),
                    contentDescription = null,
                    tint = ComposeAppTheme.colors.iconSecondary
                )
            }
        }
    }
}
