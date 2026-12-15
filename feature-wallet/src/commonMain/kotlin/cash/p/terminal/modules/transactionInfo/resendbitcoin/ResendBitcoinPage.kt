package cash.p.terminal.modules.transactionInfo.resendbitcoin

import cash.p.terminal.resources.ic_arrow_up_right_12
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.FeeSettings_FeeRate_Info
import cash.p.terminal.resources.Send_Confirmation_YouSend
import cash.p.terminal.resources.Send_Sending
import cash.p.terminal.resources.Send_Success
import cash.p.terminal.resources.TransactionInfoOptions_Rbf_FeeTitle
import cash.p.terminal.resources.TransactionInfoOptions_Rbf_ReplacedTransactions
import cash.p.terminal.resources.send_success_queued
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import cash.p.terminal.ui_compose.components.rememberHudMessenger
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.Translator
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import cash.p.terminal.core.HSCaution
import cash.p.terminal.entities.transactionrecords.bitcoin.BitcoinTransactionRecord
import cash.p.terminal.modules.amount.AmountInputType
import cash.p.terminal.modules.evmfee.EvmSettingsInput
import cash.p.terminal.modules.fee.HSFeeRaw
import cash.p.terminal.modules.hodler.HSHodler
import cash.p.terminal.modules.send.ConfirmAmountCell
import cash.p.terminal.modules.send.SendResult
import cash.p.terminal.modules.send.sentButtonTitle
import cash.p.terminal.modules.send.bitcoin.advanced.FeeRateCaution
import cash.p.terminal.modules.transactionInfo.TransactionInfoPage
import cash.p.terminal.modules.transactionInfo.TransactionInfoViewModel
import cash.p.terminal.modules.transactionInfo.options.SpeedUpCancelType
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.HSPage
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.navigation.viewModelStoreOwnerForPage
import cash.p.terminal.ui.compose.components.SectionTitleCell
import cash.p.terminal.ui.compose.components.TransactionInfoAddressCell
import cash.p.terminal.ui.compose.components.TransactionInfoContactCell
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.CellUniversalLawrenceSection
import cash.p.terminal.ui_compose.components.HsBackButton
import cash.p.terminal.ui_compose.components.SnackbarDuration
import cash.p.terminal.ui_compose.components.TitleAndValueCell
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import kotlinx.coroutines.delay

class ResendBitcoinPage(val input: Input) : HSPage() {

    data class Input(val optionType: SpeedUpCancelType)

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        // Guards against the rare race of TransactionInfoPage having left the back stack
        // (e.g. app closed) while this screen is still showing.
        val transactionInfoPageOnBackStack = remember(navigation.lastOrNull()) {
            navigation.backStack.any { it is TransactionInfoPage }
        }
        if (!transactionInfoPageOnBackStack) {
            navigation.navigateUpSafely()
            return
        }

        val transactionInfoViewModel = koinViewModel<TransactionInfoViewModel>(
            viewModelStoreOwner = navigation.viewModelStoreOwnerForPage(TransactionInfoPage::class)
        )
        val resendViewModel = koinViewModel<ResendBitcoinViewModel> {
            parametersOf(
                input.optionType,
                transactionInfoViewModel.transactionRecord as BitcoinTransactionRecord,
                transactionInfoViewModel.source
            )
        }

        ResendBitcoinScreen(
            navigation = navigation,
            resendViewModel = resendViewModel
        )
    }

    @Composable
    private fun ResendBitcoinScreen(
        navigation: HSNavigation,
        resendViewModel: ResendBitcoinViewModel
    ) {
        val uiState = resendViewModel.uiState

        val hud = rememberHudMessenger()
        when (uiState.sendResult) {
            SendResult.Sending -> {
                hud.showInProgress(
                    Translator.getString(Res.string.Send_Sending),
                    SnackbarDuration.INDEFINITE
                )
            }

            is SendResult.Sent -> {
                hud.showSuccess(
                    Translator.getString(Res.string.Send_Success),
                    SnackbarDuration.MEDIUM
                )
            }

            is SendResult.SentButQueued -> {
                hud.showWarning(
                    Translator.getString(Res.string.send_success_queued),
                    SnackbarDuration.LONG
                )
            }

            is SendResult.Failed -> {
                hud.showError(uiState.sendResult.caution.getString())
            }

            is SendResult.MaybeSent,
            null -> Unit
        }

        LaunchedEffect(uiState.sendResult) {
            if (uiState.sendResult is SendResult.Sent || uiState.sendResult is SendResult.SentButQueued) {
                delay(1200)
                navigation.removeLastUntil(TransactionInfoPage::class, true)
            }
        }

        LifecycleEventEffect(event = Lifecycle.Event.ON_RESUME) {
            //additional close for cases when user closes app immediately after sending
            if (uiState.sendResult is SendResult.Sent || uiState.sendResult is SendResult.SentButQueued) {
                navigation.removeLastUntil(TransactionInfoPage::class, true)
            }
        }

        val numberFormatter = koinInject<IAppNumberFormatter>()
        Column(Modifier.background(color = ComposeAppTheme.colors.backgroundBase)) {
            AppBar(
                title = stringResource(uiState.titleResId),
                navigationIcon = {
                    HsBackButton(onClick = navigation::navigateUpSafely)
                },
                menuItems = listOf()
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 106.dp)
            ) {
                VSpacer(height = 12.dp)
                val topSectionItems = buildList<@Composable () -> Unit> {
                    add {
                        SectionTitleCell(
                            stringResource(Res.string.Send_Confirmation_YouSend),
                            uiState.coin.name,
                            Res.drawable.ic_arrow_up_right_12
                        )
                    }
                    add {
                        val coinAmount = numberFormatter.formatCoinFull(
                            uiState.amount,
                            uiState.coin.code,
                            uiState.coinMaxAllowedDecimals
                        )

                        val currencyAmount = uiState.coinRate?.let { rate ->
                            rate.copy(value = uiState.amount.times(rate.value))
                                .getFormattedFull()
                        }

                        ConfirmAmountCell(currencyAmount, coinAmount, uiState.coin)
                    }
                    add {
                        TransactionInfoAddressCell(
                            title = stringResource(uiState.addressTitleResId),
                            value = uiState.address.hex,
                            showAdd = uiState.contact == null,
                            blockchainType = uiState.blockchainType,
                            navigation = navigation,
                            onCopy = {
                            },
                            onAddToExisting = {
                            },
                            onAddToNew = {
                            }
                        )
                    }
                    uiState.contact?.let {
                        add {
                            TransactionInfoContactCell(name = it.name)
                        }
                    }
                    if (uiState.lockTimeInterval != null) {
                        add {
                            HSHodler(lockTimeInterval = uiState.lockTimeInterval)
                        }
                    }

                    add {
                        TitleAndValueCell(
                            title = stringResource(Res.string.TransactionInfoOptions_Rbf_ReplacedTransactions),
                            value = uiState.replacedTransactionHashes.size.toString()
                        )
                    }

                }

                CellUniversalLawrenceSection(topSectionItems)

                Spacer(modifier = Modifier.height(16.dp))

                val bottomSectionItems = buildList<@Composable () -> Unit> {
                    add {
                        HSFeeRaw(
                            coinCode = uiState.feeCoin.code,
                            coinDecimal = uiState.coinMaxAllowedDecimals,
                            fee = uiState.fee,
                            amountInputType = AmountInputType.COIN,
                            rate = uiState.coinRate,
                            navigation = navigation
                        )
                    }
                }

                CellUniversalLawrenceSection(bottomSectionItems)

                Spacer(modifier = Modifier.height(24.dp))
                EvmSettingsInput(
                    title = stringResource(Res.string.TransactionInfoOptions_Rbf_FeeTitle),
                    info = stringResource(Res.string.FeeSettings_FeeRate_Info),
                    value = uiState.minFee.toBigDecimal(),
                    decimals = 0,
                    caution = uiState.feeCaution,
                    navigation = navigation,
                    onValueChange = {
                        resendViewModel.setMinFee(it.toLong())
                    },
                    onClickIncrement = {
                        resendViewModel.incrementMinFee()
                    },
                    onClickDecrement = {
                        resendViewModel.decrementMinFee()
                    }
                )

                listOfNotNull(uiState.feeCaution, uiState.ledgerTaprootCaution).forEach {
                    FeeRateCaution(
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp),
                        feeRateCaution = it
                    )
                }
            }

            ResendButton(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp)
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp),
                titleResId = uiState.sendButtonTitleResId,
                error =  uiState.feeCaution?.type == HSCaution.Type.Error,
                sendResult = uiState.sendResult,
                onClickSend = resendViewModel::onClickSend
            )
        }
    }

    @Composable
    private fun ResendButton(
        modifier: Modifier,
        titleResId: StringResource,
        error: Boolean,
        sendResult: SendResult?,
        onClickSend: () -> Unit
    ) {
        when (sendResult) {
            SendResult.Sending -> {
                ButtonPrimaryYellow(
                    modifier = modifier,
                    title = stringResource(Res.string.Send_Sending),
                    onClick = { },
                    enabled = false
                )
            }

            is SendResult.Sent,
            is SendResult.SentButQueued -> {
                ButtonPrimaryYellow(
                    modifier = modifier,
                    title = stringResource(sendResult.sentButtonTitle()),
                    onClick = { },
                    enabled = false
                )
            }

            else -> {
                ButtonPrimaryYellow(
                    modifier = modifier,
                    title = stringResource(titleResId),
                    onClick = onClickSend,
                    enabled = !error
                )
            }
        }
    }
}
