package cash.p.terminal.modules.fee

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import cash.p.terminal.resources.ic_eye_20
import cash.p.terminal.resources.ic_eye_off_20
import cash.p.terminal.ui_compose.components.HSpacer
import cash.p.terminal.ui_compose.components.HsIconButton
import org.jetbrains.compose.resources.painterResource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.core.orHide
import cash.p.terminal.entities.CoinValue
import cash.p.terminal.modules.send.fee.NetworkFeeWarningData
import cash.p.terminal.ui.compose.components.CardsSwapInfo
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.caption_grey
import cash.p.terminal.ui_compose.components.caption_lucian
import cash.p.terminal.ui_compose.components.subhead2_grey
import cash.p.terminal.ui_compose.components.subhead2_leah
import cash.p.terminal.ui_compose.components.subhead2_lucian
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.Token
import java.math.BigDecimal
import cash.p.terminal.ui_compose.components.Caption
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.FeeSettings_NetworkFee
import cash.p.terminal.resources.Swap_AvailableBalance
import cash.p.terminal.resources.fee
import cash.p.terminal.resources.hide_balance
import cash.p.terminal.resources.show_balance
import cash.p.terminal.resources.fee_warning_low_balance
import cash.p.terminal.resources.ic_info_20
import cash.p.terminal.resources.monero_send_awaiting_confirmation
import cash.p.terminal.resources.swap_balance_for_fees
import cash.p.terminal.resources.swap_fee_balance_may_be_short
import cash.p.terminal.resources.swap_insufficient_fee_balance

class AwaitingBalanceRow(
    val amount: String,
    val subtitle: String?,
    val onInfoClick: () -> Unit,
)

@Composable
fun FeeInfoSection(
    tokenIn: Token?,
    displayBalance: BigDecimal?,
    balanceHidden: Boolean,
    feeToken: Token?,
    feeCoinBalance: BigDecimal?,
    feePrimary: String,
    feeSecondary: String,
    insufficientFeeBalance: Boolean,
    onBalanceClicked: () -> Unit,
    feeTitle: String? = null,
    feeLoading: Boolean = false,
    feeWarningData: NetworkFeeWarningData? = null,
    warningText: String? = null,
    insufficientFeeText: String? = null,
    showBalanceToggleIcon: Boolean = false,
    awaitingBalance: AwaitingBalanceRow? = null,
    feeDetails: @Composable () -> Unit = {},
    feeContent: @Composable (() -> Unit)? = null,
) {
    val isNativeCoinSwap = feeCoinBalance == null
    val feeWarningText = warningText ?: feeWarningData?.let {
        stringResource(Res.string.fee_warning_low_balance, it.balanceThreshold)
    }
    val showWarning = feeWarningText != null && !insufficientFeeBalance

    CardsSwapInfo {
        AvailableBalanceField(
            tokenIn = tokenIn,
            availableBalance = displayBalance,
            balanceHidden = balanceHidden,
            isError = insufficientFeeBalance && isNativeCoinSwap,
            showToggleIcon = showBalanceToggleIcon,
            toggleHideBalance = onBalanceClicked
        )
        awaitingBalance?.let { AwaitingBalanceField(it, balanceHidden) }
    }

    VSpacer(height = 12.dp)

    subhead2_grey(
        text = stringResource(Res.string.FeeSettings_NetworkFee),
        modifier = Modifier.padding(horizontal = 32.dp, vertical = 4.dp)
    )

    if (feeContent != null) feeContent() else CardsSwapInfo(isError = insufficientFeeBalance, isWarning = showWarning) {
        FeeCoinBalanceField(
            feeToken = feeToken,
            feeCoinBalance = feeCoinBalance,
            balanceHidden = balanceHidden,
            isError = insufficientFeeBalance,
            toggleHideBalance = onBalanceClicked,
        )
        DataFieldFee(
            primary = feePrimary,
            secondary = feeSecondary,
            borderTop = feeCoinBalance != null,
            loading = feeLoading,
            title = feeTitle ?: stringResource(Res.string.fee),
            balanceHidden = balanceHidden,
        )
        // The details add up to the masked total.
        if (!balanceHidden) feeDetails()
    }

    if (insufficientFeeBalance) {
        val feeTokenCode = feeToken?.coin?.code ?: tokenIn?.coin?.code ?: ""
        VSpacer(height = 8.dp)
        caption_lucian(
            text = insufficientFeeText?.takeUnless { balanceHidden }
                ?: stringResource(Res.string.swap_insufficient_fee_balance, feeTokenCode),
            modifier = Modifier.padding(horizontal = 32.dp)
        )
    } else if (feeWarningText != null) {
        VSpacer(height = 8.dp)
        Caption(
            text = feeWarningText,
            color = ComposeAppTheme.colors.statusWarning,
            modifier = Modifier.padding(horizontal = 32.dp),
        )
    }
}

@Composable
internal fun feeBalanceMayBeShortText(feeToken: Token?, required: BigDecimal?, balanceHidden: Boolean): String? {
    if (feeToken == null || required == null) return null
    val amount = CoinValue(feeToken, required).getFormattedFull().orHide(balanceHidden)
    return stringResource(Res.string.swap_fee_balance_may_be_short, feeToken.coin.code, amount)
}

@Composable
private fun BalanceText(
    text: String,
    balanceHidden: Boolean,
    isError: Boolean,
    onClick: () -> Unit,
) {
    val displayText = text.orHide(balanceHidden)
    val clickModifier = Modifier.clickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = null,
        onClick = onClick
    )
    if (isError) {
        subhead2_lucian(text = displayText, modifier = clickModifier)
    } else {
        subhead2_leah(text = displayText, modifier = clickModifier)
    }
}

@Composable
private fun AvailableBalanceField(
    tokenIn: Token?,
    availableBalance: BigDecimal?,
    balanceHidden: Boolean,
    isError: Boolean,
    showToggleIcon: Boolean,
    toggleHideBalance: () -> Unit
) {
    QuoteInfoRow(
        title = {
            subhead2_grey(text = stringResource(Res.string.Swap_AvailableBalance))
        },
        value = {
            val text = if (tokenIn != null && availableBalance != null) {
                CoinValue(tokenIn, availableBalance).getFormattedFull()
            } else {
                "-"
            }
            BalanceText(text, balanceHidden, isError, toggleHideBalance)
            if (showToggleIcon) {
                HSpacer(width = 8.dp)
                HsIconButton(
                    onClick = toggleHideBalance,
                    modifier = Modifier.align(Alignment.CenterVertically),
                    minWidth = 20.dp,
                ) {
                    Icon(
                        painter = painterResource(
                            if (balanceHidden) Res.drawable.ic_eye_off_20 else Res.drawable.ic_eye_20
                        ),
                        contentDescription = stringResource(
                            if (balanceHidden) Res.string.show_balance else Res.string.hide_balance
                        ),
                        tint = ComposeAppTheme.colors.iconSecondary,
                    )
                }
            }
        }
    )
}

@Composable
private fun AwaitingBalanceField(row: AwaitingBalanceRow, balanceHidden: Boolean) {
    QuoteInfoRow(
        borderTop = true,
        title = {
            Column {
                Row {
                    subhead2_grey(text = stringResource(Res.string.monero_send_awaiting_confirmation))
                    Image(
                        modifier = Modifier
                            .padding(horizontal = 8.dp)
                            .clickable(
                                onClick = row.onInfoClick,
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ),
                        painter = painterResource(Res.drawable.ic_info_20),
                        contentDescription = ""
                    )
                }
                row.subtitle?.let { caption_grey(text = it) }
            }
        },
        value = { subhead2_leah(text = row.amount.orHide(balanceHidden)) }
    )
}

@Preview
@Composable
private fun AwaitingBalanceFieldPreview() {
    ComposeAppTheme {
        Column {
            AwaitingBalanceField(AwaitingBalanceRow("30.0 XMR", "Need 7 more of 10 · ~14 min", onInfoClick = {}), false)
            AwaitingBalanceField(AwaitingBalanceRow("30.0 XMR", subtitle = null, onInfoClick = {}), true)
        }
    }
}

@Composable
private fun FeeCoinBalanceField(
    feeToken: Token?,
    feeCoinBalance: BigDecimal?,
    balanceHidden: Boolean,
    isError: Boolean,
    toggleHideBalance: () -> Unit,
) {
    if (feeToken == null || feeCoinBalance == null) return

    QuoteInfoRow(
        title = {
            subhead2_grey(
                text = stringResource(Res.string.swap_balance_for_fees)
            )
        },
        value = {
            val text = CoinValue(feeToken, feeCoinBalance).getFormattedFull()
            BalanceText(text, balanceHidden, isError, toggleHideBalance)
        }
    )
}
