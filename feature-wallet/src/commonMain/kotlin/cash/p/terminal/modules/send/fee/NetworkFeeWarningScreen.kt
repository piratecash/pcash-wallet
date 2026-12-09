package cash.p.terminal.modules.send.fee

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import cash.p.terminal.ui_compose.components.SheetButtons
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import cash.p.terminal.core.isNative
import cash.p.terminal.ui_compose.TransparentModalBottomSheet
import cash.p.terminal.ui_compose.components.BottomSheetSurface
import cash.p.terminal.ui_compose.components.ButtonPrimaryTransparent
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.HsIconButton
import cash.p.terminal.ui_compose.components.HsRadioButton
import cash.p.terminal.ui_compose.components.RowUniversal
import cash.p.terminal.ui_compose.components.SectionUniversalItem
import cash.p.terminal.ui_compose.components.TextImportantWarning
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.components.plateBackground
import cash.p.terminal.ui_compose.components.plateOutline
import cash.p.terminal.ui_compose.components.subhead2_grey
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.Token
import cash.p.terminal.wallet.entities.TokenType
import io.horizontalsystems.core.entities.BlockchainType
import java.math.BigDecimal
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Button_Cancel
import cash.p.terminal.resources.Button_Confirm
import cash.p.terminal.resources.ic_attention_24
import cash.p.terminal.resources.ic_close_24
import cash.p.terminal.resources.network_fee_warning_body_balance
import cash.p.terminal.resources.network_fee_warning_body_balance_bold
import cash.p.terminal.resources.network_fee_warning_body_case_debited
import cash.p.terminal.resources.network_fee_warning_body_case_intro
import cash.p.terminal.resources.network_fee_warning_body_case_not_completed
import cash.p.terminal.resources.network_fee_warning_body_case_not_completed_prefix
import cash.p.terminal.resources.network_fee_warning_body_case_not_sent
import cash.p.terminal.resources.network_fee_warning_body_case_not_sent_prefix
import cash.p.terminal.resources.network_fee_warning_body_confirm_accept
import cash.p.terminal.resources.network_fee_warning_body_confirm_intro
import cash.p.terminal.resources.network_fee_warning_body_confirm_risk
import cash.p.terminal.resources.network_fee_warning_body_confirm_understand
import cash.p.terminal.resources.network_fee_warning_body_protocol
import cash.p.terminal.resources.network_fee_warning_body_protocol_bold
import cash.p.terminal.resources.network_fee_warning_body_risk
import cash.p.terminal.resources.network_fee_warning_body_risk_bold
import cash.p.terminal.resources.network_fee_warning_checkbox
import cash.p.terminal.resources.network_fee_warning_points_header
import cash.p.terminal.resources.network_fee_warning_title
import cash.p.terminal.core.getKoinInstance
import io.horizontalsystems.core.IAppNumberFormatter
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

data class NetworkFeeWarningData(
    val networkName: String,
    val feeAmount: String,
    val balanceThreshold: String,
    val feeCoinCode: String,
)

private fun shouldShowNetworkFeeWarning(
    blockchainType: BlockchainType,
    tokenType: TokenType,
    feeTokenBalance: BigDecimal?,
    estimatedFee: BigDecimal?,
): Boolean {
    val balance = feeTokenBalance ?: return false
    val fee = estimatedFee ?: return false

    if (tokenType.isNative) return false
    // When balance < fee, no warning needed — the insufficient-balance
    // check elsewhere will block the transaction entirely.
    if (balance < fee) return false

    val threshold = getWarningThreshold(blockchainType) ?: return false
    return balance < threshold
}

fun buildNetworkFeeWarningData(
    blockchainType: BlockchainType,
    tokenType: TokenType,
    feeTokenBalance: BigDecimal?,
    estimatedFee: BigDecimal?,
    feeToken: Token,
): NetworkFeeWarningData? {
    if (!shouldShowNetworkFeeWarning(blockchainType, tokenType, feeTokenBalance, estimatedFee)) {
        return null
    }
    val fee = estimatedFee ?: return null
    val threshold = getWarningThreshold(blockchainType) ?: return null
    val formatter = getKoinInstance<IAppNumberFormatter>()
    return NetworkFeeWarningData(
        networkName = when (blockchainType) {
            BlockchainType.Tron -> "TRON"
            BlockchainType.Ton -> "TON"
            else -> ""
        },
        feeAmount = formatter.formatCoinFull(fee, feeToken.coin.code, feeToken.decimals),
        balanceThreshold = formatter.formatCoinFull(threshold, feeToken.coin.code, feeToken.decimals),
        feeCoinCode = feeToken.coin.code,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NetworkFeeWarningOverlay(
    feeWarningData: NetworkFeeWarningData?,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    // Kept after the caller clears it, so the sheet can slide out instead of vanishing.
    var currentData by remember { mutableStateOf(feeWarningData) }
    if (feeWarningData != null) currentData = feeWarningData
    val data = currentData ?: return

    // Like the former dialog: only Back or the buttons close it, never a stray tap or swipe.
    val hideAllowed = remember { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = remember { { value: SheetValue -> value != SheetValue.Hidden || hideAllowed.value } },
    )
    // While the sheet slides out, a second tap must not confirm the send again.
    val active = feeWarningData != null
    val confirm = { if (active) onConfirm() }
    val cancel = { if (active) onCancel() }
    LaunchedEffect(feeWarningData == null) {
        hideAllowed.value = feeWarningData == null
        if (feeWarningData == null) {
            sheetState.hide()
            currentData = null
        }
    }

    TransparentModalBottomSheet(
        onDismissRequest = cancel,
        sheetState = sheetState,
        properties = ModalBottomSheetProperties(shouldDismissOnClickOutside = false),
    ) {
        BottomSheetSurface {
            NetworkFeeWarningContent(
                networkName = data.networkName,
                feeAmount = data.feeAmount,
                balanceThreshold = data.balanceThreshold,
                feeCoinCode = data.feeCoinCode,
                onConfirm = confirm,
                onCancel = cancel,
            )
        }
    }
}

@Composable
internal fun NetworkFeeWarningContent(
    networkName: String,
    feeAmount: String,
    balanceThreshold: String,
    feeCoinCode: String,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    var accepted by rememberSaveable { mutableStateOf(false) }

    Column {
        Row(
            modifier = Modifier
                .padding(start = 32.dp, top = 24.dp, end = 32.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Image(
                modifier = Modifier.size(24.dp),
                painter = painterResource(Res.drawable.ic_attention_24),
                colorFilter = ColorFilter.tint(ComposeAppTheme.colors.statusWarning),
                contentDescription = null
            )
            Text(
                text = stringResource(Res.string.network_fee_warning_title, networkName),
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .weight(1f),
                maxLines = 1,
                style = ComposeAppTheme.typography.headline2,
                color = ComposeAppTheme.colors.textPrimary,
            )
            HsIconButton(
                modifier = Modifier.size(24.dp),
                onClick = onCancel
            ) {
                Icon(
                    painter = painterResource(Res.drawable.ic_close_24),
                    tint = ComposeAppTheme.colors.statusWarning,
                    contentDescription = null,
                )
            }
        }

        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            VSpacer(12.dp)

            TextImportantWarning(
                text = buildWarningText(networkName, feeAmount, balanceThreshold, feeCoinCode),
            )

            VSpacer(12.dp)
            subhead2_grey(
                text = stringResource(Res.string.network_fee_warning_points_header),
                modifier = Modifier.padding(horizontal = 16.dp)
            )
            VSpacer(8.dp)

            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(plateBackground())
                    .plateOutline(RoundedCornerShape(12.dp))
            ) {
                SectionUniversalItem {
                    RowUniversal(
                        onClick = { accepted = !accepted },
                    ) {
                        HsRadioButton(
                            selected = accepted,
                            onClick = { accepted = !accepted },
                        )
                        subhead2_grey(
                            modifier = Modifier.weight(1f),
                            text = stringResource(Res.string.network_fee_warning_checkbox),
                        )
                    }
                }
            }
        }

        Column(
            modifier = Modifier.padding(horizontal = 16.dp),
        ) {
            VSpacer(24.dp)
            SheetButtons(
                primaryModifier = Modifier.fillMaxWidth(),
                secondaryModifier = Modifier.padding(top = 12.dp).then(Modifier.fillMaxWidth()),
                primary = {
                    ButtonPrimaryYellow(
                        modifier = it,
                        title = stringResource(Res.string.Button_Confirm),
                        enabled = accepted,
                        onClick = onConfirm,
                    )
                },
                secondary = {
                    ButtonPrimaryTransparent(
                        modifier = it,
                        title = stringResource(Res.string.Button_Cancel),
                        onClick = onCancel,
                    )
                },
            )
            VSpacer(32.dp)
        }
    }
}

@Composable
private fun buildWarningText(
    networkName: String,
    feeAmount: String,
    balanceThreshold: String,
    feeCoinCode: String,
): AnnotatedString {
    val bold = SpanStyle(fontWeight = FontWeight.Bold)

    val protocolText = stringResource(
        Res.string.network_fee_warning_body_protocol, networkName, feeAmount
    )
    val protocolBoldPhrase = stringResource(
        Res.string.network_fee_warning_body_protocol_bold, feeAmount
    )
    val balanceText = stringResource(
        Res.string.network_fee_warning_body_balance, balanceThreshold
    )
    val balanceBoldPhrase = stringResource(
        Res.string.network_fee_warning_body_balance_bold, balanceThreshold
    )
    val riskText = stringResource(Res.string.network_fee_warning_body_risk)
    val caseIntro = stringResource(Res.string.network_fee_warning_body_case_intro)
    val caseDebited = stringResource(
        Res.string.network_fee_warning_body_case_debited, feeCoinCode
    )
    val caseNotCompletedPrefix =
        stringResource(Res.string.network_fee_warning_body_case_not_completed_prefix)
    val caseNotCompleted = stringResource(Res.string.network_fee_warning_body_case_not_completed)
    val caseNotSentPrefix =
        stringResource(Res.string.network_fee_warning_body_case_not_sent_prefix)
    val caseNotSent = stringResource(Res.string.network_fee_warning_body_case_not_sent)
    val confirmIntro = stringResource(Res.string.network_fee_warning_body_confirm_intro)
    val confirmUnderstand = stringResource(
        Res.string.network_fee_warning_body_confirm_understand, networkName
    )
    val confirmRisk = stringResource(Res.string.network_fee_warning_body_confirm_risk)
    val confirmAccept = stringResource(Res.string.network_fee_warning_body_confirm_accept)

    return buildAnnotatedString {
        // Paragraph 1: protocol + balance + risk
        appendBolding(protocolText, bold, networkName, protocolBoldPhrase)
        append(" ")
        appendBolding(balanceText, bold, balanceBoldPhrase)
        append(" ")
        appendBolding(
            riskText,
            bold,
            stringResource(Res.string.network_fee_warning_body_risk_bold)
        )

        // "In this case:" + bold bullets
        append("\n\n")
        append(caseIntro)
        append("\n")

        append("  \u2022 ")
        withStyle(bold) { append(caseDebited) }
        append("\n")

        append("  \u2022 ")
        append(caseNotCompletedPrefix)
        append(" ")
        withStyle(bold) { append(caseNotCompleted) }
        append("\n")

        append("  \u2022 ")
        append(caseNotSentPrefix)
        append(" ")
        withStyle(bold) { append(caseNotSent) }

        // "By continuing..." + regular bullets
        append("\n\n")
        append(confirmIntro)
        append("\n")
        append("  \u2022 ")
        append(confirmUnderstand)
        append("\n")
        append("  \u2022 ")
        append(confirmRisk)
        append("\n")
        append("  \u2022 ")
        append(confirmAccept)
    }
}

/**
 * Appends [text] to the builder, applying [style] to each occurrence of [boldParts].
 */
private fun AnnotatedString.Builder.appendBolding(
    text: String,
    style: SpanStyle,
    vararg boldParts: String,
) {
    if (boldParts.isEmpty()) {
        append(text)
        return
    }

    // Collect all bold ranges sorted by position
    val ranges = boldParts
        .flatMap { part ->
            buildList {
                var start = 0
                while (true) {
                    val idx = text.indexOf(part, start, ignoreCase = true)
                    if (idx < 0) break
                    add(idx to idx + part.length)
                    start = idx + part.length
                }
            }
        }
        .sortedBy { it.first }

    var cursor = 0
    for ((start, end) in ranges) {
        if (start < cursor) continue // overlapping range, skip
        if (start > cursor) {
            append(text.substring(cursor, start))
        }
        withStyle(style) {
            append(text.substring(start, end))
        }
        cursor = end
    }
    if (cursor < text.length) {
        append(text.substring(cursor))
    }
}
