package cash.p.terminal.modules.transactionInfo.resendbitcoin

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavBackStack
import cash.p.terminal.core.providers.FeeSpeed
import cash.p.terminal.entities.TransactionValue
import cash.p.terminal.modules.fee.FeeSpeedOption
import cash.p.terminal.modules.fee.FeeSpeedRows
import cash.p.terminal.modules.fee.FeeSpeedUiState
import cash.p.terminal.modules.hodler.HSHodler
import cash.p.terminal.modules.send.SendButton
import cash.p.terminal.modules.send.bitcoin.advanced.FeeRateCaution
import cash.p.terminal.modules.transactionInfo.AmountType
import cash.p.terminal.navigation.HSNavigation
import cash.p.terminal.navigation.navigateUpSafely
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Send_Confirmation_To
import cash.p.terminal.resources.TransactionInfoOptions_Rbf_ReplacedTransactions
import cash.p.terminal.resources.TransactionInfoOptions_SpeedUp_Button
import cash.p.terminal.resources.TransactionInfoOptions_SpeedUp_Title
import cash.p.terminal.resources.ic_attention_20
import cash.p.terminal.resources.speed_up_current_fee
import cash.p.terminal.resources.speed_up_description
import cash.p.terminal.resources.speed_up_description_reduced
import cash.p.terminal.resources.speed_up_reduced_text
import cash.p.terminal.resources.speed_up_reduced_title
import cash.p.terminal.resources.speed_up_surcharge
import cash.p.terminal.ui.compose.components.TransactionAmountCell
import cash.p.terminal.ui.compose.components.TransactionInfoAddressCell
import cash.p.terminal.ui.compose.components.TransactionInfoContactCell
import cash.p.terminal.ui_compose.ColorName
import cash.p.terminal.ui_compose.ColoredValue
import cash.p.terminal.ui_compose.components.AppBar
import cash.p.terminal.ui_compose.components.ButtonsGroupWithShade
import cash.p.terminal.ui_compose.components.CellUniversalLawrenceSection
import cash.p.terminal.ui_compose.components.HsBackButton
import cash.p.terminal.ui_compose.components.InfoText
import cash.p.terminal.ui_compose.components.TextImportant
import cash.p.terminal.ui_compose.components.TextImportantWarning
import cash.p.terminal.ui_compose.components.TitleAndTwoValuesCell
import cash.p.terminal.ui_compose.components.TitleAndValueCell
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.body_leah
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.WalletFactory
import io.horizontalsystems.bitcoincore.models.FeeRate
import org.jetbrains.compose.resources.stringResource
import java.math.BigDecimal

@Composable
internal fun ResendBitcoinScreen(
    uiState: ResendBitcoinUiState,
    navigation: HSNavigation,
    onToggleFeeSpeed: () -> Unit,
    onSelectFeeSpeed: (FeeSpeed) -> Unit,
    onManualFeeClick: () -> Unit,
    onResend: () -> Unit,
) {
    Column(Modifier.background(color = ComposeAppTheme.colors.backgroundBase)) {
        AppBar(
            title = stringResource(uiState.titleResId),
            navigationIcon = { HsBackButton(onClick = navigation::navigateUpSafely) },
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
        ) {
            VSpacer(12.dp)
            TransactionSection(uiState, navigation)
            VSpacer(12.dp)
            FeeSection(uiState, onToggleFeeSpeed, onSelectFeeSpeed, onManualFeeClick)
            Notes(uiState)
            VSpacer(32.dp)
        }
        ButtonsGroupWithShade(modifier = Modifier.navigationBarsPadding()) {
            SendButton(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                sendResult = uiState.sendResult,
                onClickSend = onResend,
                enabled = uiState.canResend,
                title = stringResource(uiState.sendButtonTitleResId),
            )
        }
    }
}

@Composable
private fun TransactionSection(uiState: ResendBitcoinUiState, navigation: HSNavigation) {
    CellUniversalLawrenceSection(
        buildList<@Composable () -> Unit> {
            uiState.amount?.let { amount ->
                add { AmountCell(uiState.coinValue, amount, uiState.fiatAmount) }
            }
            uiState.address?.let { address ->
                add {
                    TransactionInfoAddressCell(
                        title = stringResource(Res.string.Send_Confirmation_To),
                        value = address,
                        showAdd = uiState.contact == null,
                        blockchainType = uiState.blockchainType,
                        navigation = navigation,
                    )
                }
            }
            uiState.contact?.let { contact ->
                add { TransactionInfoContactCell(name = contact.name) }
            }
            uiState.lockTimeInterval?.let { interval ->
                add { HSHodler(lockTimeInterval = interval) }
            }
            add {
                TitleAndValueCell(
                    title = stringResource(Res.string.TransactionInfoOptions_Rbf_ReplacedTransactions),
                    value = uiState.replacedTransactionsCount.toString(),
                    minHeight = 56.dp,
                )
            }
        }
    )
}

@Composable
private fun AmountCell(coinValue: TransactionValue, amount: String, fiatAmount: String?) {
    TransactionAmountCell(
        amountType = AmountType.YouSend,
        fiatAmount = fiatAmount?.let { ColoredValue(it, ColorName.Secondary) },
        coinAmount = ColoredValue(amount, ColorName.Primary),
        coinIconUrl = coinValue.coinIconUrl,
        alternativeCoinIconUrl = coinValue.alternativeCoinIconUrl,
        badge = coinValue.badge,
        coinIconPlaceholder = coinValue.coinIconPlaceholder,
        onValueClick = {},
    )
}

@Composable
private fun FeeSection(
    uiState: ResendBitcoinUiState,
    onToggleFeeSpeed: () -> Unit,
    onSelectFeeSpeed: (FeeSpeed) -> Unit,
    onManualFeeClick: () -> Unit,
) {
    CellUniversalLawrenceSection(
        listOf(
            {
                TitleAndTwoValuesCell(
                    title = stringResource(Res.string.speed_up_current_fee),
                    value = uiState.currentFee,
                    value2 = uiState.currentFeeRate,
                    minHeight = 64.dp,
                )
            },
            {
                FeeSpeedRows(
                    state = uiState.feeSpeed,
                    balanceHidden = false,
                    onToggle = onToggleFeeSpeed,
                    onSelect = onSelectFeeSpeed,
                    onManualClick = onManualFeeClick,
                )
            },
            {
                TitleAndValueCell(
                    title = stringResource(Res.string.speed_up_surcharge),
                    value = uiState.surcharge,
                    minHeight = 64.dp,
                )
            },
        )
    )
}

@Composable
private fun Notes(uiState: ResendBitcoinUiState) {
    if (uiState.canResend) {
        VSpacer(24.dp)
        Explanation(uiState.reducedAmount)
    }
    listOfNotNull(uiState.feeCaution, uiState.ledgerTaprootCaution).forEach {
        FeeRateCaution(
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp),
            feeRateCaution = it
        )
    }
}

@Composable
private fun Explanation(reducedAmount: ReducedAmount?) {
    if (reducedAmount == null) {
        TextImportant(
            modifier = Modifier.padding(horizontal = 16.dp),
            borderColor = ComposeAppTheme.colors.borderDefault,
            backgroundColor = ComposeAppTheme.colors.backgroundBase,
            textColor = ComposeAppTheme.colors.textPrimary,
            iconColor = ComposeAppTheme.colors.iconSecondary,
        ) {
            body_leah(text = stringResource(Res.string.speed_up_description))
        }
    } else {
        ReducedAmountWarning(reducedAmount)
    }
}

@Composable
private fun ReducedAmountWarning(reducedAmount: ReducedAmount) {
    val position = remember { BringIntoViewRequester() }
    // On a small screen, or under the expanded speeds, the amounts would stay behind the button.
    LaunchedEffect(reducedAmount) {
        // The first layout runs after the effects.
        withFrameNanos {}
        position.bringIntoView()
    }
    // The extra space keeps the last line out of the shade above the button.
    Column(Modifier.bringIntoViewRequester(position).padding(bottom = 12.dp)) {
        TextImportantWarning(
            modifier = Modifier.padding(horizontal = 16.dp),
            text = stringResource(Res.string.speed_up_reduced_text, reducedAmount.amount, reducedAmount.original),
            title = stringResource(Res.string.speed_up_reduced_title),
            icon = Res.drawable.ic_attention_20,
        )
        VSpacer(12.dp)
        InfoText(text = stringResource(Res.string.speed_up_description_reduced))
    }
}

@Preview
@Composable
private fun ResendBitcoinScreenPreview() = ResendBitcoinPreview(previewState)

@Preview
@Composable
private fun ResendBitcoinScreenReducedPreview() = ResendBitcoinPreview(
    previewState.copy(reducedAmount = ReducedAmount("0.04998872 BTC", "0.05 BTC"))
)

@Preview
@Composable
private fun ResendBitcoinScreenExpandedPreview() = ResendBitcoinPreview(
    previewState.copy(feeSpeed = previewState.feeSpeed.copy(expanded = true))
)

@Composable
private fun ResendBitcoinPreview(uiState: ResendBitcoinUiState) {
    ComposeAppTheme {
        ResendBitcoinScreen(
            uiState = uiState,
            navigation = HSNavigation(NavBackStack()),
            onToggleFeeSpeed = {},
            onSelectFeeSpeed = {},
            onManualFeeClick = {},
            onResend = {},
        )
    }
}

private val previewState: ResendBitcoinUiState
    get() {
        val token = WalletFactory.previewWallet().token
        return ResendBitcoinUiState(
            titleResId = Res.string.TransactionInfoOptions_SpeedUp_Title,
            sendButtonTitleResId = Res.string.TransactionInfoOptions_SpeedUp_Button,
            blockchainType = token.blockchainType,
            coinValue = TransactionValue.CoinValue(token, BigDecimal("0.05")),
            amount = "0.05 BTC",
            fiatAmount = "$5,412",
            address = "bc1qxy2kgdygjrsqtzq2n0yrf2493p83kkf0x7k4m",
            contact = null,
            lockTimeInterval = null,
            replacedTransactionsCount = 1,
            currentFee = "0.00000564 BTC",
            currentFeeRate = "4 sat/vB",
            feeSpeed = FeeSpeedUiState(
                selectedSpeed = FeeSpeed.Standard,
                feeRate = "12",
                fee = "0.00001692 BTC",
                options = listOf(
                    FeeSpeedOption(FeeSpeed.Standard, "12", "0.00001692 BTC"),
                    FeeSpeedOption(FeeSpeed.Fast, "24", "0.00003384 BTC"),
                ),
                choiceEnabled = true,
                expanded = false,
            ),
            surcharge = "+0.00001128 BTC",
            reducedAmount = null,
            feeRate = FeeRate.perVByte(12),
            feeCaution = null,
            ledgerTaprootCaution = null,
            canResend = true,
            sendResult = null,
        )
    }
