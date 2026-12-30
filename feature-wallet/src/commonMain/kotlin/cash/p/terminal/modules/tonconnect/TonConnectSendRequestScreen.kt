package cash.p.terminal.modules.tonconnect

import androidx.compose.animation.Crossfade
import cash.p.terminal.core.CautionWarningBlock
import cash.p.terminal.core.HSCaution
import cash.p.terminal.core.userMessage
import cash.p.terminal.resources.unknown_error
import cash.p.terminal.resources.Send_Sending
import cash.p.terminal.resources.Send_Confirmation_Action
import cash.p.terminal.resources.Hud_Text_Done
import cash.p.terminal.resources.Button_Reject
import cash.p.terminal.resources.Button_Confirm
import cash.p.terminal.resources.Button_Close
import cash.p.terminal.resources.Send_Confirmation_YouSend
import cash.p.terminal.resources.ton_connect_unknown_action_warning
import cash.p.terminal.resources.ton_connect_action_unknown
import cash.p.terminal.resources.send_maybe_sent_description
import cash.p.terminal.resources.send_maybe_sent_title
import cash.p.terminal.resources.Res
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import androidx.compose.ui.unit.dp
import cash.p.terminal.feature.wallet.rememberSecretAction
import cash.p.terminal.entities.transactionrecords.ton.TonTransactionRecord
import cash.p.terminal.entities.TransactionValue
import cash.p.terminal.modules.confirm.ConfirmTransactionScreen
import cash.p.terminal.modules.moneroconfigure.ScreenBackHandler
import cash.p.terminal.modules.send.SendResult
import cash.p.terminal.modules.send.SendResultHud
import cash.p.terminal.modules.xtransaction.cells.AmountCellTV
import cash.p.terminal.modules.xtransaction.cells.AmountColor
import cash.p.terminal.modules.xtransaction.cells.AmountSign
import cash.p.terminal.modules.xtransaction.cells.HeaderCell
import cash.p.terminal.modules.xtransaction.helpers.TransactionInfoHelper
import cash.p.terminal.modules.xtransaction.sections.BurnSection
import cash.p.terminal.modules.xtransaction.sections.FeeSection
import cash.p.terminal.modules.xtransaction.sections.MintSection
import cash.p.terminal.modules.xtransaction.sections.ReceiveCoinSection
import cash.p.terminal.modules.xtransaction.sections.SendCoinSection
import cash.p.terminal.modules.xtransaction.sections.SwapSection
import cash.p.terminal.modules.xtransaction.sections.ton.ContractCallSection
import cash.p.terminal.modules.xtransaction.sections.ton.ContractDeploySection
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.strings.helpers.TranslatableString
import cash.p.terminal.ui_compose.components.ButtonPrimaryDefault
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.SectionUniversalLawrence
import cash.p.terminal.ui_compose.components.TextImportantError
import cash.p.terminal.ui_compose.components.TextImportantWarning
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import io.horizontalsystems.core.entities.BlockchainType
import io.horizontalsystems.core.logger.AppLogger
import io.horizontalsystems.tonkit.models.Action
import kotlinx.coroutines.delay

@Composable
fun TonConnectSendRequestScreen(
    navigation: HSNavigation,
    viewModel: TonConnectSendRequestViewModel,
) {
    val logger = remember { AppLogger("ton-connect request") }
    val uiState = viewModel.uiState
    val sending = uiState.sendResult is SendResult.Sending
    val confirm = navigation.rememberSecretAction {
        try {
            logger.info("click confirm button")
            viewModel.confirm()
        } catch (t: TonConnectSendRequestError) {
            // The screen shows it as uiState.error.
            logger.warning("failed", t)
        }
    }

    SendResultHud(uiState.sendResult, Res.string.Send_Sending, Res.string.Hud_Text_Done)

    // The outcome must be seen, so the screen stays until it is known.
    ScreenBackHandler(onBack = {}, isBackEnabled = sending)

    LaunchedEffect(uiState.success) {
        if (uiState.success) {
            logger.info("success")
            delay(1200)
            navigation.navigateUp()
        }
    }

    ConfirmTransactionScreen(
        onClickBack = { if (!sending) navigation.navigateUpSafely() },
        onClickSettings = null,
        onClickClose = null,
        buttonsSlot = {
            TonConnectRequestButtons(
                uiState = uiState,
                onConfirm = confirm,
                onReject = {
                    viewModel.reject()
                    navigation.navigateUpSafely()
                },
                onClose = navigation::navigateUpSafely,
            )
        }
    ) {
        uiState.error?.let { error ->
            TextImportantError(
                modifier = Modifier.padding(horizontal = 16.dp),
                text = if (error is TonConnectSendRequestError.KitUnavailable) {
                    stringResource(Res.string.unknown_error)
                } else {
                    error.userMessage
                }
            )
        }

        Crossfade(uiState.tonTransactionRecord) { record ->
            if (record != null) {
                val transactionInfoHelper = koinInject<TransactionInfoHelper>()

                TonConnectRequestRecord(
                    record = record,
                    uiState = uiState,
                    transactionInfoHelper = transactionInfoHelper,
                    navigation = navigation
                )
            }
        }
    }
}

@Composable
private fun ColumnScope.TonConnectRequestButtons(
    uiState: TonConnectSendRequestUiState,
    onConfirm: () -> Unit,
    onReject: () -> Unit,
    onClose: () -> Unit,
) {
    uiState.caution?.let { CautionWarningBlock(it, Modifier.padding(bottom = 12.dp)) }
    if (uiState.error != null || uiState.caution != null) {
        ButtonPrimaryDefault(
            modifier = Modifier.fillMaxWidth(),
            title = stringResource(Res.string.Button_Close),
            onClick = onClose
        )
    } else {
        ButtonPrimaryYellow(
            modifier = Modifier.fillMaxWidth(),
            title = stringResource(Res.string.Button_Confirm),
            enabled = uiState.confirmEnabled,
            onClick = onConfirm
        )
        VSpacer(16.dp)
        ButtonPrimaryDefault(
            modifier = Modifier.fillMaxWidth(),
            title = stringResource(Res.string.Button_Reject),
            enabled = uiState.rejectEnabled,
            onClick = onReject
        )
    }
}

@Composable
private fun TonConnectRequestRecord(
    record: TonTransactionRecord,
    uiState: TonConnectSendRequestUiState,
    transactionInfoHelper: TransactionInfoHelper,
    navigation: HSNavigation,
) {
    Column {
        if (record.hasUnsupportedAction) {
            TextImportantWarning(
                modifier = Modifier.padding(horizontal = 16.dp),
                text = stringResource(Res.string.ton_connect_unknown_action_warning)
            )
            VSpacer(12.dp)
        }
        record.actions.forEachIndexed { index, action ->
            if (index != 0) {
                VSpacer(12.dp)
            }
            TonConnectRequestActionSection(
                action = action,
                transactionInfoHelper = transactionInfoHelper,
                navigation = navigation
            )
        }
        if (record.hasUnsupportedAction) {
            RequestMessageSections(uiState.requestMessages, transactionInfoHelper, navigation)
            RiskSection(uiState.riskValues, transactionInfoHelper, navigation)
        }
        record.fee?.let { fee ->
            VSpacer(12.dp)
            FeeSection(
                transactionInfoHelper = transactionInfoHelper,
                fee = fee,
                navigation = navigation
            )
        }
    }
}

@Composable
private fun RequestMessageSections(
    messages: List<TonConnectRequestMessage>,
    transactionInfoHelper: TransactionInfoHelper,
    navigation: HSNavigation,
) {
    messages.forEach { message ->
        VSpacer(12.dp)
        SendCoinSection(
            transactionValue = message.value,
            address = message.address,
            comment = null,
            sentToSelf = false,
            navigation = navigation,
            transactionInfoHelper = transactionInfoHelper,
            blockchainType = BlockchainType.Ton
        )
    }
}

@Composable
private fun RiskSection(
    values: List<TransactionValue>,
    transactionInfoHelper: TransactionInfoHelper,
    navigation: HSNavigation,
) {
    if (values.isEmpty()) return
    VSpacer(12.dp)
    SectionUniversalLawrence {
        values.forEachIndexed { index, value ->
            AmountCellTV(
                title = stringResource(Res.string.Send_Confirmation_YouSend),
                transactionValue = value,
                coinAmountColor = AmountColor.Negative,
                coinAmountSign = AmountSign.Minus,
                transactionInfoHelper = transactionInfoHelper,
                navigation = navigation,
                borderTop = index != 0,
            )
        }
    }
}

@Composable
fun TonConnectRequestActionSection(
    action: TonTransactionRecord.Action,
    transactionInfoHelper: TransactionInfoHelper,
    navigation: HSNavigation,
) {
    when (val actionType = action.type) {
        is TonTransactionRecord.Action.Type.Burn -> {
            BurnSection(
                transactionValue = actionType.value,
                transactionInfoHelper = transactionInfoHelper,
                navigation = navigation
            )
        }

        is TonTransactionRecord.Action.Type.ContractCall -> {
            ContractCallSection(
                navigation = navigation,
                operation = actionType.operation,
                address = actionType.address,
                transactionValue = actionType.value,
                transactionInfoHelper = transactionInfoHelper,
                blockchainType = BlockchainType.Ton
            )
        }

        is TonTransactionRecord.Action.Type.ContractDeploy -> {
            ContractDeploySection(
                interfaces = actionType.interfaces
            )
        }

        is TonTransactionRecord.Action.Type.Mint -> {
            MintSection(
                transactionValue = actionType.value,
                transactionInfoHelper = transactionInfoHelper,
                navigation = navigation
            )
        }

        is TonTransactionRecord.Action.Type.Receive -> {
            ReceiveCoinSection(
                transactionValue = actionType.value,
                address = actionType.from,
                comment = actionType.memo?.text,
                navigation = navigation,
                transactionInfoHelper = transactionInfoHelper,
                blockchainType = BlockchainType.Ton
            )
        }

        is TonTransactionRecord.Action.Type.Send -> {
            SendCoinSection(
                transactionValue = actionType.value,
                address = actionType.to,
                comment = actionType.memo?.text,
                sentToSelf = actionType.sentToSelf,
                navigation = navigation,
                transactionInfoHelper = transactionInfoHelper,
                blockchainType = BlockchainType.Ton
            )
        }

        is TonTransactionRecord.Action.Type.LiquidityDeposit -> {
            actionType.deposits.forEach { deposit ->
                SendCoinSection(
                    transactionValue = deposit.value,
                    address = deposit.vault,
                    comment = null,
                    sentToSelf = false,
                    navigation = navigation,
                    transactionInfoHelper = transactionInfoHelper,
                    blockchainType = BlockchainType.Ton
                )
            }
        }

        is TonTransactionRecord.Action.Type.Swap -> {
            SwapSection(
                transactionInfoHelper = transactionInfoHelper,
                navigation = navigation,
                transactionValueIn = actionType.valueIn,
                transactionValueOut = actionType.valueOut
            )
        }

        is TonTransactionRecord.Action.Type.Unsupported -> {
            SectionUniversalLawrence {
                HeaderCell(
                    title = stringResource(Res.string.Send_Confirmation_Action),
                    value = if (actionType.type == Action.Type.Unknown.name) {
                        stringResource(Res.string.ton_connect_action_unknown)
                    } else {
                        actionType.type
                    },
                    painter = null
                )
            }
        }
    }
}

@Preview
@Composable
private fun TonConnectRequestButtonsMaybeSentPreview() {
    ComposeAppTheme {
        Column {
            TonConnectRequestButtons(
                uiState = TonConnectSendRequestUiState(
                    tonTransactionRecord = null,
                    error = null,
                    confirmEnabled = false,
                    rejectEnabled = false,
                    sendResult = SendResult.MaybeSent("hash"),
                    caution = HSCaution(
                        s = TranslatableString.ResString(Res.string.send_maybe_sent_title),
                        type = HSCaution.Type.Warning,
                        description = TranslatableString.ResString(Res.string.send_maybe_sent_description),
                    ),
                ),
                onConfirm = {},
                onReject = {},
                onClose = {},
            )
        }
    }
}
