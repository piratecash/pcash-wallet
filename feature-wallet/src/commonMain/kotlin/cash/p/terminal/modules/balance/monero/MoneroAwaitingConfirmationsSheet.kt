package cash.p.terminal.modules.balance.monero

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.core.MoneroUnlockProgress
import cash.p.terminal.modules.fee.AwaitingBalanceRow
import cash.p.terminal.modules.fee.FeeInfoSection
import cash.p.terminal.resources.Button_GotIt
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ic_info_24
import cash.p.terminal.resources.monero_available
import cash.p.terminal.resources.monero_available_in
import cash.p.terminal.resources.monero_awaiting_confirmations
import cash.p.terminal.resources.monero_awaiting_confirmations_table
import cash.p.terminal.resources.monero_awaiting_sheet_change
import cash.p.terminal.resources.monero_awaiting_sheet_footer
import cash.p.terminal.resources.monero_awaiting_sheet_intro
import cash.p.terminal.resources.monero_awaiting_sheet_rule
import cash.p.terminal.resources.monero_becomes_available
import cash.p.terminal.resources.monero_confirmations
import cash.p.terminal.resources.monero_confirmations_of
import cash.p.terminal.resources.monero_send_need_more
import cash.p.terminal.resources.monero_total_balance
import cash.p.terminal.ui_compose.BottomSheetHeader
import cash.p.terminal.ui_compose.TransparentModalBottomSheet
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.RowUniversal
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.body_grey
import cash.p.terminal.ui_compose.components.body_leah
import cash.p.terminal.ui_compose.components.subhead2_grey
import cash.p.terminal.ui_compose.components.subhead2_leah
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import java.math.BigDecimal

private const val HIDDEN_VALUE = "*****"
private const val NO_VALUE = "—"

/** Gives [content] the awaiting row for [FeeInfoSection] and shows the confirmations sheet when its (i) is tapped. */
@Composable
fun MoneroAwaitingBalance(
    info: MoneroAwaitingInfo?,
    amounts: MoneroAwaitingAmounts?,
    balanceHidden: Boolean,
    content: @Composable (AwaitingBalanceRow?) -> Unit,
) {
    // Reset once nothing awaits, so the next receipt does not reopen the sheet by itself.
    var showSheet by remember(info == null) { mutableStateOf(false) }
    content(amounts?.let { awaitingBalanceRow(it, info?.progress) { showSheet = true } })
    if (showSheet && info != null && amounts != null) {
        MoneroAwaitingConfirmationsSheet(info, amounts, balanceHidden, onDismiss = { showSheet = false })
    }
}

@Composable
private fun awaitingBalanceRow(
    amounts: MoneroAwaitingAmounts,
    progress: MoneroUnlockProgress?,
    onInfoClick: () -> Unit,
) = AwaitingBalanceRow(
    amount = amounts.awaiting,
    subtitle = progress?.let {
        stringResource(Res.string.monero_send_need_more, it.remainingBlocks, it.requiredConfirmations, it.minutesLeft)
    },
    onInfoClick = onInfoClick,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoneroAwaitingConfirmationsSheet(
    info: MoneroAwaitingInfo,
    amounts: MoneroAwaitingAmounts,
    balanceHidden: Boolean,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val dismiss: () -> Unit = {
        scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() }
    }

    TransparentModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        MoneroAwaitingConfirmationsContent(info, amounts, balanceHidden, onClose = dismiss)
    }
}

@Composable
internal fun MoneroAwaitingConfirmationsContent(
    info: MoneroAwaitingInfo,
    amounts: MoneroAwaitingAmounts,
    balanceHidden: Boolean,
    onClose: () -> Unit,
) {
    val shown = if (balanceHidden) MoneroAwaitingAmounts(HIDDEN_VALUE, HIDDEN_VALUE, HIDDEN_VALUE) else amounts
    val textModifier = Modifier.padding(horizontal = 32.dp, vertical = 12.dp)

    BottomSheetHeader(
        iconPainter = painterResource(Res.drawable.ic_info_24),
        iconTint = ColorFilter.tint(ComposeAppTheme.colors.iconSecondary),
        title = stringResource(Res.string.monero_awaiting_confirmations),
        onCloseClick = onClose,
    ) {
        body_leah(
            text = stringResource(
                Res.string.monero_awaiting_sheet_intro,
                shown.total,
                shown.available,
                shown.awaiting,
            ),
            modifier = textModifier,
        )
        body_grey(text = stringResource(Res.string.monero_awaiting_sheet_rule), modifier = textModifier)
        body_grey(text = stringResource(Res.string.monero_awaiting_sheet_change), modifier = textModifier)
        AwaitingTable(shown, info.progress)
        subhead2_grey(
            text = stringResource(Res.string.monero_awaiting_sheet_footer),
            modifier = Modifier.padding(horizontal = 32.dp, vertical = 12.dp),
        )
        ButtonPrimaryYellow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            title = stringResource(Res.string.Button_GotIt),
            onClick = onClose,
        )
        VSpacer(height = 32.dp)
    }
}

@Composable
private fun AwaitingTable(amounts: MoneroAwaitingAmounts, progress: MoneroUnlockProgress?) {
    val shape = RoundedCornerShape(12.dp)
    val confirmations = progress?.let {
        stringResource(Res.string.monero_confirmations_of, it.confirmations, it.requiredConfirmations)
    } ?: NO_VALUE
    val availableIn = progress?.let { stringResource(Res.string.monero_available_in, it.minutesLeft) } ?: NO_VALUE
    val rows = listOf(
        Res.string.monero_total_balance to amounts.total,
        Res.string.monero_available to amounts.available,
        Res.string.monero_awaiting_confirmations_table to amounts.awaiting,
        Res.string.monero_confirmations to confirmations,
        Res.string.monero_becomes_available to availableIn,
    )

    Column(
        modifier = Modifier
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .clip(shape)
            .border(1.dp, ComposeAppTheme.colors.borderDefault, shape)
    ) {
        rows.forEachIndexed { index, (title, value) ->
            if (index > 0) HorizontalDivider(thickness = 1.dp, color = ComposeAppTheme.colors.borderDivider)
            RowUniversal(modifier = Modifier.padding(horizontal = 16.dp)) {
                subhead2_grey(text = stringResource(title), modifier = Modifier.weight(1f))
                subhead2_leah(text = value, maxLines = 1)
            }
        }
    }
}

private val previewAmounts = MoneroAwaitingAmounts(total = "100 XMR", available = "70 XMR", awaiting = "30 XMR")

private fun previewInfo(progress: MoneroUnlockProgress?) = MoneroAwaitingInfo(
    total = BigDecimal(100),
    available = BigDecimal(70),
    awaiting = BigDecimal(30),
    progress = progress,
)

@Preview
@Composable
private fun MoneroAwaitingConfirmationsWithProgressPreview() {
    ComposeAppTheme {
        MoneroAwaitingConfirmationsContent(
            info = previewInfo(MoneroUnlockProgress(confirmations = 3, requiredConfirmations = 10)),
            amounts = previewAmounts,
            balanceHidden = false,
            onClose = {},
        )
    }
}

@Preview
@Composable
private fun MoneroAwaitingConfirmationsWithoutProgressPreview() {
    ComposeAppTheme {
        MoneroAwaitingConfirmationsContent(
            info = previewInfo(progress = null),
            amounts = previewAmounts,
            balanceHidden = false,
            onClose = {},
        )
    }
}

@Preview
@Composable
private fun MoneroAwaitingConfirmationsHiddenPreview() {
    ComposeAppTheme {
        MoneroAwaitingConfirmationsContent(
            info = previewInfo(MoneroUnlockProgress(confirmations = 3, requiredConfirmations = 10)),
            amounts = previewAmounts,
            balanceHidden = true,
            onClose = {},
        )
    }
}

@Composable
private fun MoneroAwaitingBalancePreviewContent(progress: MoneroUnlockProgress?) {
    ComposeAppTheme {
        Column {
            MoneroAwaitingBalance(previewInfo(progress), previewAmounts, balanceHidden = false) { awaitingRow ->
                FeeInfoSection(
                    tokenIn = null,
                    displayBalance = BigDecimal(70),
                    balanceHidden = false,
                    feeToken = null,
                    feeCoinBalance = null,
                    feePrimary = "0.00003 XMR",
                    feeSecondary = "$0.005",
                    insufficientFeeBalance = false,
                    onBalanceClicked = {},
                    awaitingBalance = awaitingRow,
                )
            }
        }
    }
}

@Preview
@Composable
private fun MoneroAwaitingBalanceWithProgressPreview() {
    MoneroAwaitingBalancePreviewContent(MoneroUnlockProgress(confirmations = 3, requiredConfirmations = 10))
}

@Preview
@Composable
private fun MoneroAwaitingBalanceWithoutProgressPreview() {
    MoneroAwaitingBalancePreviewContent(progress = null)
}
