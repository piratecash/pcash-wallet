package cash.p.terminal.modules.premium

import cash.p.terminal.premium.domain.rule.PremiumRule
import cash.p.terminal.premium.domain.reserve.PremiumLossKind
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.core.orHide
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ic_attention_24
import cash.p.terminal.resources.premium_loss_change_amount
import cash.p.terminal.resources.premium_loss_legacy_body
import cash.p.terminal.resources.premium_loss_off_body
import cash.p.terminal.resources.premium_loss_off_body_other_ok
import cash.p.terminal.resources.premium_loss_promo_off_body
import cash.p.terminal.resources.premium_loss_send_anyway
import cash.p.terminal.resources.premium_loss_send_free
import cash.p.terminal.resources.premium_loss_snapshot_body
import cash.p.terminal.resources.premium_loss_swap_anyway
import cash.p.terminal.resources.premium_loss_swap_free
import cash.p.terminal.resources.premium_loss_title_legacy
import cash.p.terminal.resources.premium_loss_title_off
import cash.p.terminal.resources.premium_loss_title_risk
import cash.p.terminal.resources.premium_loss_unknown_price_body
import cash.p.terminal.resources.premium_loss_unverified_body
import cash.p.terminal.ui_compose.BottomSheetHeader
import cash.p.terminal.ui_compose.components.ButtonPrimaryDefault
import cash.p.terminal.ui_compose.components.ButtonPrimaryRed
import cash.p.terminal.ui_compose.components.ButtonPrimaryYellow
import cash.p.terminal.ui_compose.components.TextImportantWarning
import cash.p.terminal.ui_compose.components.TextImportant
import cash.p.terminal.ui_compose.components.VSpacer
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun PremiumLossSheetContent(
    state: PremiumLossSheetState,
    onSendFree: () -> Unit,
    onChangeAmount: () -> Unit,
    onSendAnyway: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    formatter: PremiumFormatter = rememberPremiumFormatter(),
) {
    val isLegacyLoss = state.kind == PremiumLossKind.LEGACY_GONE
    val tint = if (isLegacyLoss) ComposeAppTheme.colors.statusError else ComposeAppTheme.colors.statusWarning
    BottomSheetHeader(
        iconPainter = painterResource(Res.drawable.ic_attention_24),
        iconTint = ColorFilter.tint(tint),
        title = stringResource(state.kind.title()),
        onCloseClick = onClose,
        modifier = modifier,
    ) {
        VSpacer(12.dp)
        val body = lossBody(state, formatter)
        val boxModifier = Modifier.padding(horizontal = 16.dp)
        if (isLegacyLoss) {
            TextImportant(
                modifier = boxModifier,
                text = body,
                borderColor = ComposeAppTheme.colors.statusError,
                backgroundColor = ComposeAppTheme.colors.statusError20,
                textColor = ComposeAppTheme.colors.statusError,
                iconColor = ComposeAppTheme.colors.statusError,
            )
        } else {
            TextImportantWarning(modifier = boxModifier, text = body)
        }
        VSpacer(24.dp)
        LossButtons(state, formatter, onSendFree, onChangeAmount, onSendAnyway)
        VSpacer(32.dp)
    }
}

private fun PremiumLossKind.title() = when (this) {
    PremiumLossKind.PREMIUM_OFF, PremiumLossKind.PROMO_OFF -> Res.string.premium_loss_title_off
    PremiumLossKind.LEGACY_GONE -> Res.string.premium_loss_title_legacy
    else -> Res.string.premium_loss_title_risk
}

@Composable
private fun lossBody(state: PremiumLossSheetState, formatter: PremiumFormatter): AnnotatedString =
    when (state.kind) {
        PremiumLossKind.PREMIUM_OFF -> premiumOffBody(state, formatter)
        PremiumLossKind.LEGACY_GONE -> boldArgs(
            stringResource(Res.string.premium_loss_legacy_body),
            state.coin.name,
            formatter.number(state.minimum?.amount ?: state.remaining),
            state.coin.other.name,
            formatter.usd(PremiumRule.USD_TOTAL),
            formatter.usd(PremiumRule.USD_PER_COIN),
            boldIndices = setOf(4),
        )
        PremiumLossKind.PROMO_OFF -> boldArgs(
            stringResource(Res.string.premium_loss_promo_off_body),
            formatter.coin(state.coin, state.remaining).orHide(state.balanceHidden),
            formatter.number(state.minimum?.amount ?: state.remaining),
            rebuyText(state, formatter),
            snapshotDay(state, formatter),
            formatter.usd(PremiumRule.USD_TOTAL),
            boldIndices = setOf(3),
        )
        PremiumLossKind.SNAPSHOT_AT_RISK -> boldArgs(
            stringResource(Res.string.premium_loss_snapshot_body),
            snapshotDay(state, formatter),
            formatter.coin(state.coin, state.remaining).orHide(state.balanceHidden),
            formatter.coin(state.coin, state.minimum?.amount ?: state.remaining),
            rebuyText(state, formatter),
            boldIndices = setOf(4),
        )
        PremiumLossKind.UNKNOWN_PRICE -> AnnotatedString(stringResource(Res.string.premium_loss_unknown_price_body))
        PremiumLossKind.UNVERIFIED -> AnnotatedString(stringResource(Res.string.premium_loss_unverified_body))
    }

@Composable
private fun premiumOffBody(state: PremiumLossSheetState, formatter: PremiumFormatter): AnnotatedString {
    val minimum = state.minimum
        ?: return AnnotatedString(stringResource(Res.string.premium_loss_unknown_price_body))
    val rebuy = rebuyText(state, formatter)
    val template = stringResource(
        if (state.otherCoinSufficient) Res.string.premium_loss_off_body_other_ok else Res.string.premium_loss_off_body
    )
    return boldArgs(
        template,
        formatter.coin(state.coin, state.remaining).orHide(state.balanceHidden),
        formatter.number(minimum.amount),
        formatter.usd(minimum.usd),
        state.coin.other.name,
        rebuy,
        boldIndices = setOf(5),
    )
}

// The rebuy is the minimum less the balance, so it reveals the balance too.
private fun rebuyText(state: PremiumLossSheetState, formatter: PremiumFormatter): String =
    "≈ " + listOfNotNull(
        state.rebuy?.let { formatter.coin(it).orHide(state.balanceHidden) },
        state.otherRebuy?.let { formatter.coin(it).orHide(state.otherBalanceHidden) },
    ).joinToString(" + ")

private fun snapshotDay(state: PremiumLossSheetState, formatter: PremiumFormatter): String =
    state.snapshotDate?.let(formatter::dayWithYear) ?: NO_VALUE

@Composable
private fun LossButtons(
    state: PremiumLossSheetState,
    formatter: PremiumFormatter,
    onSendFree: () -> Unit,
    onChangeAmount: () -> Unit,
    onSendAnyway: () -> Unit,
) {
    val isSwap = state.operation == PremiumLossOperation.SWAP
    val needsAmounts = state.kind != PremiumLossKind.UNKNOWN_PRICE && state.kind != PremiumLossKind.UNVERIFIED
    val buttonModifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 24.dp)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        state.free?.takeIf { needsAmounts && state.canSendFree }?.let { free ->
            ButtonPrimaryYellow(
                modifier = buttonModifier,
                title = stringResource(
                    if (isSwap) Res.string.premium_loss_swap_free else Res.string.premium_loss_send_free,
                    formatter.coin(state.coin, free).orHide(state.balanceHidden),
                ),
                onClick = onSendFree,
            )
        }
        if (state.canChangeAmount) {
            ButtonPrimaryDefault(
                modifier = buttonModifier,
                title = stringResource(Res.string.premium_loss_change_amount),
                onClick = onChangeAmount,
            )
        }
        ButtonPrimaryRed(
            modifier = buttonModifier,
            title = stringResource(
                if (isSwap) Res.string.premium_loss_swap_anyway else Res.string.premium_loss_send_anyway,
                formatter.number(state.amount),
            ),
            onClick = onSendAnyway,
        )
    }
}

@Composable
fun PremiumLossSheetPreviewContent(state: PremiumLossSheetState, darkTheme: Boolean = true) {
    ComposeAppTheme(darkTheme = darkTheme) {
        PremiumLossSheetContent(
            state = state,
            onSendFree = {},
            onChangeAmount = {},
            onSendAnyway = {},
            onClose = {},
            formatter = previewPremiumFormatter(),
        )
    }
}

@Preview
@Composable
private fun PremiumOffSendPreview() = PremiumLossSheetPreviewContent(PremiumPreviewStates.lossPremiumOffSend)

@Preview
@Composable
private fun PremiumOffSwapLightPreview() =
    PremiumLossSheetPreviewContent(PremiumPreviewStates.lossPremiumOffSwap, darkTheme = false)

@Preview
@Composable
private fun LegacyGoneSendPreview() = PremiumLossSheetPreviewContent(PremiumPreviewStates.lossLegacyGoneSend)

@Preview
@Composable
private fun LegacyGoneSwapPreview() = PremiumLossSheetPreviewContent(PremiumPreviewStates.lossLegacyGoneSwap)

@Preview
@Composable
private fun PromoOffPreview() = PremiumLossSheetPreviewContent(PremiumPreviewStates.lossPromoOff)

@Preview
@Composable
private fun SnapshotAtRiskPreview() = PremiumLossSheetPreviewContent(PremiumPreviewStates.lossSnapshotAtRisk)

@Preview
@Composable
private fun UnknownPricePreview() = PremiumLossSheetPreviewContent(PremiumPreviewStates.lossUnknownPrice)

@Preview
@Composable
private fun UnverifiedPreview() = PremiumLossSheetPreviewContent(PremiumPreviewStates.lossUnverified)
