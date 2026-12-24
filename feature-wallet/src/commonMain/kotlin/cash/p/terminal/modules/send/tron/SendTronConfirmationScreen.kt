package cash.p.terminal.modules.send.tron

import cash.p.terminal.resources.ic_arrow_up_right_12
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import cash.p.terminal.wallet.amount.CoinAmountFormatter
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import cash.p.terminal.core.HSCaution
import cash.p.terminal.modules.amount.AmountInputModeViewModel

import cash.p.terminal.modules.fee.FeeInfoSection
import cash.p.terminal.modules.fee.HSFeeRaw
import cash.p.terminal.modules.send.ConfirmAmountCell
import cash.p.terminal.modules.send.MemoCell
import cash.p.terminal.modules.send.SendFailedOfflineSignPrompt
import cash.p.terminal.modules.send.SendPage
import cash.p.terminal.modules.send.SendButton
import cash.p.terminal.modules.send.SendResult
import cash.p.terminal.modules.send.SendResultHud
import cash.p.terminal.modules.send.fee.NetworkFeeWarningOverlay
import cash.p.terminal.modules.send.offline.OfflineSignableConfirmationHost
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.ui.compose.components.SectionTitleCell
import cash.p.terminal.ui.compose.components.TransactionInfoAddressCell
import cash.p.terminal.ui.compose.components.TransactionInfoContactCell
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.ButtonPrimaryDefault
import cash.p.terminal.ui_compose.components.CellUniversalLawrenceSection
import cash.p.terminal.ui_compose.components.HsBackButton
import cash.p.terminal.ui_compose.components.TextImportantError
import cash.p.terminal.ui_compose.components.TextImportantWarning
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.strings.helpers.TranslatableString
import androidx.compose.ui.tooling.preview.Preview
import kotlinx.coroutines.delay
import kotlin.reflect.KClass
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ic_attention_20
import cash.p.terminal.resources.Alert_TitleWarning
import cash.p.terminal.resources.Button_Retry
import cash.p.terminal.resources.Error
import cash.p.terminal.resources.FeeInfo_TronActivationFee_Description
import cash.p.terminal.resources.FeeInfo_TronActivationFee_Title
import cash.p.terminal.resources.FeeInfo_TronFee_Title
import cash.p.terminal.resources.Send_Confirmation_Title
import cash.p.terminal.resources.Send_Confirmation_To
import cash.p.terminal.resources.Send_Confirmation_YouSend
import cash.p.terminal.resources.Send_Sending
import cash.p.terminal.resources.Send_Success
import cash.p.terminal.resources.send_confirmation_sync_error_warning
import cash.p.terminal.resources.send_confirmation_syncing_warning
import cash.p.terminal.core.getKoinInstance
import io.horizontalsystems.core.IAppNumberFormatter
import cash.p.terminal.modules.send.rememberBalanceToggle
import org.koin.compose.koinInject

@Composable
fun SendTronConfirmationScreen(
    navigation: HSNavigation,
    sendViewModel: SendTronViewModel,
    amountInputModeViewModel: AmountInputModeViewModel,
    sendEntryPoint: KClass<out HSPage>?
) {
    OfflineSignableConfirmationHost(
        navigation = navigation,
        sendViewModel = sendViewModel,
        sourceChangeable = false,
        onChangeSourceClick = {},
    ) { onRequestOfflineSign ->
        TronOnlineConfirmation(
            navigation = navigation,
            sendViewModel = sendViewModel,
            amountInputModeViewModel = amountInputModeViewModel,
            sendEntryPoint = sendEntryPoint,
            onRequestOfflineSign = onRequestOfflineSign,
        )
    }
}

@Composable
private fun TronOnlineConfirmation(
    navigation: HSNavigation,
    sendViewModel: SendTronViewModel,
    amountInputModeViewModel: AmountInputModeViewModel,
    sendEntryPoint: KClass<out HSPage>?,
    onRequestOfflineSign: (() -> Unit)?,
) {
    val closeUntil = sendEntryPoint ?: SendPage::class
    val confirmationData = sendViewModel.confirmationData ?: return

    val uiState = sendViewModel.uiState
    val sendEnabled = uiState.sendEnabled
    val feeViewState = uiState.feeViewState
    val cautions = uiState.cautions

    val coinMaxAllowedDecimals = sendViewModel.coinMaxAllowedDecimals
    val feeCoinMaxAllowedDecimals = sendViewModel.feeTokenMaxAllowedDecimals
    val amountInputType = amountInputModeViewModel.inputType
    val rate = sendViewModel.coinRate
    val feeCoinRate = sendViewModel.feeCoinRate
    val sendResult = sendViewModel.sendResult
    val coin = confirmationData.coin
    val blockchainType = sendViewModel.blockchainType
    val feeCoin = confirmationData.feeCoin
    val amount = confirmationData.amount
    val address = confirmationData.address
    val contact = confirmationData.contact
    val fee = confirmationData.fee
    val feeBreakdown = confirmationData.feeBreakdown
    val memo = confirmationData.memo

    SendResultHud(sendResult, Res.string.Send_Sending, Res.string.Send_Success)

    LaunchedEffect(sendResult) {
        if (sendResult is SendResult.Sent) {
            delay(1200)
            navigation.removeLastUntil(closeUntil, true)
        }
    }

    LifecycleEventEffect(event = Lifecycle.Event.ON_RESUME) {
        //additional close for cases when user closes app immediately after sending
        if (sendResult is SendResult.Sent) {
            navigation.removeLastUntil(closeUntil, true)
        }
    }

    Column(Modifier.background(color = ComposeAppTheme.colors.backgroundBase)) {
        AppBar(
            title = stringResource(Res.string.Send_Confirmation_Title),
            navigationIcon = {
                HsBackButton(onClick = navigation::navigateUpSafely)
            },
            menuItems = listOf()
        )
        Box(
            modifier = Modifier.fillMaxSize()
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 16.dp)
                ) {
                    Spacer(modifier = Modifier.height(12.dp))
                    val topSectionItems = buildList<@Composable () -> Unit> {
                        add {
                            SectionTitleCell(
                                stringResource(Res.string.Send_Confirmation_YouSend),
                                coin.name,
                                Res.drawable.ic_arrow_up_right_12
                            )
                        }
                        add {
                            val coinAmount = getKoinInstance<IAppNumberFormatter>().formatCoinFull(
                                amount,
                                coin.code,
                                coinMaxAllowedDecimals
                            )

                            val currencyAmount = rate?.let { rate ->
                                rate.copy(value = amount.times(rate.value))
                                    .getFormattedFull()
                            }

                            ConfirmAmountCell(currencyAmount, coinAmount, coin)
                        }
                        add {
                            TransactionInfoAddressCell(
                                title = stringResource(Res.string.Send_Confirmation_To),
                                value = address.hex,
                                showAdd = contact == null,
                                blockchainType = blockchainType,
                                navigation = navigation,
                                onCopy = {
                                },
                                onAddToExisting = {
                                },
                                onAddToNew = {
                                }
                            )
                        }
                        contact?.let {
                            add {
                                TransactionInfoContactCell(name = contact.name)
                            }
                        }
                    }

                    CellUniversalLawrenceSection(topSectionItems)

                    VSpacer(height = 16.dp)
                    TronResourcesSection(uiState.resources, sendViewModel.balanceHidden)

                    val feePrimary = if (fee != null) {
                        getKoinInstance<IAppNumberFormatter>()
                            .formatCoinFull(fee, feeCoin.code, feeCoinMaxAllowedDecimals)
                    } else {
                        "---"
                    }
                    val feeSecondary = if (fee != null && feeCoinRate != null) {
                        feeCoinRate.copy(value = fee.times(feeCoinRate.value)).getFormattedFull()
                    } else {
                        ""
                    }

                    FeeInfoSection(
                        tokenIn = sendViewModel.wallet.token,
                        displayBalance = sendViewModel.displayBalance,
                        balanceHidden = sendViewModel.balanceHidden,
                        feeToken = sendViewModel.feeToken,
                        feeCoinBalance = sendViewModel.feeCoinBalance,
                        feePrimary = feePrimary,
                        feeSecondary = feeSecondary,
                        insufficientFeeBalance = sendViewModel.isInsufficientFeeBalance(fee),
                        onBalanceClicked = rememberBalanceToggle(sendViewModel::toggleHideBalance),
                        feeTitle = stringResource(Res.string.FeeInfo_TronFee_Title),
                        feeWarningData = sendViewModel.inlineFeeWarningData,
                        feeDetails = { TronFeeBreakdownRows(feeBreakdown, feeCoin.code, feeCoinMaxAllowedDecimals) },
                    )

                    val additionalItems = buildList<@Composable () -> Unit> {
                        feeBreakdown?.activationFee?.let {
                            add {
                                HSFeeRaw(
                                    title = stringResource(Res.string.FeeInfo_TronActivationFee_Title),
                                    info = stringResource(Res.string.FeeInfo_TronActivationFee_Description),
                                    unit = koinInject<CoinAmountFormatter>().unit(sendViewModel.feeToken),
                                    fee = it,
                                    amountInputType = amountInputType,
                                    rate = feeCoinRate,
                                    navigation = navigation
                                )
                            }
                        }
                        if (!memo.isNullOrBlank()) {
                            add {
                                MemoCell(memo)
                            }
                        }
                    }
                    if (additionalItems.isNotEmpty()) {
                        VSpacer(height = 12.dp)
                        CellUniversalLawrenceSection(additionalItems)
                    }

                    if (cautions.isNotEmpty()) {
                        Cautions(cautions)
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp)
                        .navigationBarsPadding()
                        .padding(bottom = 16.dp)
                ) {
                    when {
                        sendViewModel.hasAdapterError -> {
                            TextImportantWarning(
                                modifier = Modifier.padding(bottom = 12.dp),
                                text = stringResource(Res.string.send_confirmation_sync_error_warning)
                            )
                            ButtonPrimaryDefault(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 12.dp),
                                title = stringResource(Res.string.Button_Retry),
                                onClick = sendViewModel::retryAdapterSync
                            )
                        }
                        !sendViewModel.isSynced -> {
                            TextImportantWarning(
                                modifier = Modifier.padding(bottom = 12.dp),
                                text = stringResource(Res.string.send_confirmation_syncing_warning)
                            )
                        }
                    }
                    SendButton(
                        modifier = Modifier.fillMaxWidth(),
                        sendResult = sendResult,
                        onClickSend = sendViewModel::onClickSendWithWarningCheck,
                        enabled = sendEnabled && sendViewModel.isEffectivelySynced
                    )
                }
            }

            NetworkFeeWarningOverlay(
                feeWarningData = sendViewModel.feeWarningData,
                onConfirm = sendViewModel::onFeeWarningConfirmed,
                onCancel = sendViewModel::onFeeWarningCancelled,
            )
        }
    }

    SendFailedOfflineSignPrompt(sendResult = sendResult, onSignOffline = onRequestOfflineSign)
}

@Composable
private fun Cautions(cautions: List<HSCaution>) {
    Spacer(modifier = Modifier.height(32.dp))

    val modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp)

    Column(
        modifier = Modifier
            .fillMaxSize()
    ) {
        cautions.forEach { caution ->

            when (caution.type) {
                HSCaution.Type.Error -> {
                    TextImportantError(
                        modifier = modifier,
                        text = caution.getString(),
                        title = stringResource(Res.string.Error),
                        icon = Res.drawable.ic_attention_20
                    )
                }

                HSCaution.Type.Warning -> {
                    val description = caution.getDescription()
                    val title = if (description != null) {
                        caution.getString()
                    } else {
                        stringResource(Res.string.Alert_TitleWarning)
                    }
                    TextImportantWarning(
                        modifier = modifier,
                        text = description ?: caution.getString(),
                        title = title,
                        icon = Res.drawable.ic_attention_20
                    )
                }
            }
        }
    }
}

@Preview
@Composable
private fun CautionsMaybeSentPreview() {
    ComposeAppTheme {
        Cautions(
            listOf(
                HSCaution(
                    s = TranslatableString.PlainString("Transfer may have been sent"),
                    type = HSCaution.Type.Warning,
                    description = TranslatableString.PlainString(
                        "The network did not confirm the transfer, but it may have gone out. " +
                            "Check the transaction history before sending again.\nNetwork response: SERVER_BUSY"
                    ),
                )
            )
        )
    }
}
