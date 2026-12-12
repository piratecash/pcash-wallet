package cash.p.terminal.modules.transactionInfo

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.core.RebroadcastOutcome
import cash.p.terminal.core.TransactionDeliveryInfo
import cash.p.terminal.core.TransactionDeliveryInfo.Stage
import cash.p.terminal.modules.send.toSendCaution
import cash.p.terminal.navigation.PageResumeEffect
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ic_info_24
import cash.p.terminal.resources.transaction_delivery_already_in_network
import cash.p.terminal.resources.transaction_delivery_last_resend
import cash.p.terminal.resources.transaction_delivery_last_resend_value
import cash.p.terminal.resources.transaction_delivery_network
import cash.p.terminal.resources.transaction_delivery_no_recipients
import cash.p.terminal.resources.transaction_delivery_not_pending
import cash.p.terminal.resources.transaction_delivery_peers
import cash.p.terminal.resources.transaction_delivery_peers_value
import cash.p.terminal.resources.transaction_delivery_raw_unavailable
import cash.p.terminal.resources.transaction_delivery_sheet_title
import cash.p.terminal.resources.transaction_delivery_stage_confirmed
import cash.p.terminal.resources.transaction_delivery_stage_in_network
import cash.p.terminal.resources.transaction_delivery_stage_invalid
import cash.p.terminal.resources.transaction_delivery_stage_not_found
import cash.p.terminal.resources.transaction_delivery_stage_pending
import cash.p.terminal.resources.transaction_delivery_submitted_api
import cash.p.terminal.resources.transaction_delivery_submitted_peers
import cash.p.terminal.ui.compose.components.TransactionInfoTransactionHashCell
import cash.p.terminal.ui_compose.BottomSheetHeader
import cash.p.terminal.ui_compose.TransparentModalBottomSheet
import cash.p.terminal.ui_compose.components.CellUniversalLawrenceSection
import cash.p.terminal.ui_compose.components.HudMessenger
import cash.p.terminal.ui_compose.components.RowUniversal
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.subhead1_leah
import cash.p.terminal.ui_compose.components.subhead2_grey
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import io.horizontalsystems.core.helpers.DateHelper
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getPluralString
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import java.util.Date
import kotlin.time.Instant

/** Result of the last resend press on this screen. */
internal class LastRebroadcast(val outcome: RebroadcastOutcome, val at: Instant)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TransactionDeliverySheet(
    transactionHash: String,
    delivery: TransactionDeliveryInfo,
    lastRebroadcast: LastRebroadcast?,
    hideSensitiveInfo: Boolean,
    onShow: () -> Unit,
    onHide: () -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val currentOnShown by rememberUpdatedState(onShow)
    val currentOnHidden by rememberUpdatedState(onHide)
    // Polls only while the app is in the foreground.
    PageResumeEffect(onResume = { currentOnShown() }, onPause = { currentOnHidden() })

    val outcomeText by produceState<String?>(null, lastRebroadcast?.outcome) {
        value = lastRebroadcast?.outcome?.text()
    }
    val lastResend = lastRebroadcast?.let { last ->
        outcomeText?.let {
            stringResource(
                Res.string.transaction_delivery_last_resend_value,
                remember(last.at) { DateHelper.getOnlyTime(Date(last.at.toEpochMilliseconds())) },
                it,
            )
        }
    }

    TransparentModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        closeOnClickOutside = false,
    ) {
        TransactionDeliverySheetContent(
            transactionHash = transactionHash,
            delivery = delivery,
            lastResend = lastResend,
            hideSensitiveInfo = hideSensitiveInfo,
            onCloseClick = { scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() } },
        )
    }
}

@Composable
private fun TransactionDeliverySheetContent(
    transactionHash: String,
    delivery: TransactionDeliveryInfo,
    lastResend: String?,
    hideSensitiveInfo: Boolean,
    onCloseClick: () -> Unit,
) {
    val rows = buildList<@Composable () -> Unit> {
        add { TransactionInfoTransactionHashCell(transactionHash = transactionHash, hidden = hideSensitiveInfo) }
        add {
            DeliveryRow(
                stringResource(Res.string.transaction_delivery_network),
                stringResource(delivery.stage.textRes),
            )
        }
        add {
            DeliveryRow(
                stringResource(Res.string.transaction_delivery_peers),
                stringResource(
                    Res.string.transaction_delivery_peers_value,
                    delivery.connectedPeers,
                    delivery.readyPeers,
                ),
            )
        }
        lastResend?.let { add { DeliveryRow(stringResource(Res.string.transaction_delivery_last_resend), it) } }
    }

    BottomSheetHeader(
        iconPainter = painterResource(Res.drawable.ic_info_24),
        iconTint = ColorFilter.tint(ComposeAppTheme.colors.iconSecondary),
        title = stringResource(Res.string.transaction_delivery_sheet_title),
        titleColor = ComposeAppTheme.colors.textPrimary,
        onCloseClick = onCloseClick,
    ) {
        Column {
            VSpacer(12.dp)
            CellUniversalLawrenceSection(rows, showFrame = true) { it() }
            VSpacer(32.dp)
        }
    }
}

/** Unlike [cash.p.terminal.ui_compose.components.TitleAndValueCell] the value wraps: stage texts are long. */
@Composable
private fun DeliveryRow(title: String, value: String) {
    RowUniversal(modifier = Modifier.padding(horizontal = 16.dp)) {
        subhead2_grey(text = title, modifier = Modifier.padding(end = 16.dp))
        subhead1_leah(text = value, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
    }
}

private val Stage.textRes
    get() = when (this) {
        Stage.Pending -> Res.string.transaction_delivery_stage_pending
        Stage.InNetwork -> Res.string.transaction_delivery_stage_in_network
        Stage.Confirmed -> Res.string.transaction_delivery_stage_confirmed
        Stage.Invalid -> Res.string.transaction_delivery_stage_invalid
        Stage.NotFound -> Res.string.transaction_delivery_stage_not_found
    }

internal suspend fun RebroadcastOutcome.text(): String = when (this) {
    is RebroadcastOutcome.Submitted -> recipients
        ?.let { getPluralString(Res.plurals.transaction_delivery_submitted_peers, it, it) }
        ?: getString(Res.string.transaction_delivery_submitted_api)

    RebroadcastOutcome.NoRecipients -> getString(Res.string.transaction_delivery_no_recipients)
    RebroadcastOutcome.InNetwork -> getString(Res.string.transaction_delivery_already_in_network)
    RebroadcastOutcome.NotPending -> getString(Res.string.transaction_delivery_not_pending)
    is RebroadcastOutcome.Failed -> error.toSendCaution().s.toString()
}

/** Shows [message] as a HUD toast; only [RebroadcastOutcome.Submitted] counts as success. */
internal suspend fun HudMessenger.show(message: TransactionDeliveryMessage) {
    when (message) {
        is TransactionDeliveryMessage.Rebroadcast -> {
            val text = message.outcome.text()
            when (message.outcome) {
                is RebroadcastOutcome.Submitted -> showSuccess(text)
                is RebroadcastOutcome.Failed -> showError(text)
                else -> showWarning(text)
            }
        }

        TransactionDeliveryMessage.RawTransactionUnavailable ->
            showError(getString(Res.string.transaction_delivery_raw_unavailable))
    }
}

private const val PREVIEW_HASH = "7c2a4ef0a8823a1d90f5d557b1c75675e5efb3d8802aa1d4e58c1cc3d3a3f8f2"

@Composable
private fun DeliverySheetPreview(
    stage: Stage,
    connectedPeers: Int = 0,
    readyPeers: Int = 0,
    lastResend: String? = null,
) {
    ComposeAppTheme {
        TransactionDeliverySheetContent(
            transactionHash = PREVIEW_HASH,
            delivery = TransactionDeliveryInfo(stage, connectedPeers, readyPeers),
            lastResend = lastResend,
            hideSensitiveInfo = false,
            onCloseClick = {},
        )
    }
}

@Preview
@Composable
private fun TransactionDeliverySheetPendingPreview() =
    DeliverySheetPreview(Stage.Pending, connectedPeers = 0, readyPeers = 0)

@Preview
@Composable
private fun TransactionDeliverySheetPendingResentPreview() =
    DeliverySheetPreview(Stage.Pending, connectedPeers = 3, readyPeers = 2, lastResend = "14:32 · Offered to 2 peers")

@Preview
@Composable
private fun TransactionDeliverySheetApiSubmittedPreview() =
    DeliverySheetPreview(
        Stage.Pending,
        connectedPeers = 0,
        readyPeers = 0,
        lastResend = "14:32 · Handed to the network",
    )

@Preview
@Composable
private fun TransactionDeliverySheetInNetworkPreview() =
    DeliverySheetPreview(Stage.InNetwork, connectedPeers = 4, readyPeers = 4)

@Preview
@Composable
private fun TransactionDeliverySheetNotFoundPreview() =
    DeliverySheetPreview(Stage.NotFound, connectedPeers = 4, readyPeers = 4)
