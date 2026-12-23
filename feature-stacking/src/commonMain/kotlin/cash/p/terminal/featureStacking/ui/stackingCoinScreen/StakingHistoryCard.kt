package cash.p.terminal.featureStacking.ui.stackingCoinScreen

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.featureStacking.ui.staking.StackingType
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.Timestamp_Today
import cash.p.terminal.resources.Timestamp_Yesterday
import cash.p.terminal.resources.accruals
import cash.p.terminal.resources.ic_accruals
import cash.p.terminal.resources.ic_balance_chevron_down_16
import cash.p.terminal.resources.ic_copy_20
import cash.p.terminal.resources.ic_payouts
import cash.p.terminal.resources.ic_staking_external_link
import cash.p.terminal.resources.ic_staking_stage_confirmed
import cash.p.terminal.resources.ic_staking_stage_processing
import cash.p.terminal.resources.ic_staking_stage_queued
import cash.p.terminal.resources.ic_staking_stage_sent
import cash.p.terminal.resources.ic_staking_stage_unknown
import cash.p.terminal.resources.payouts
import cash.p.terminal.resources.staking_copy_txid
import cash.p.terminal.resources.staking_field_accrued
import cash.p.terminal.resources.staking_field_confirmed
import cash.p.terminal.resources.staking_field_created
import cash.p.terminal.resources.staking_field_history_entry
import cash.p.terminal.resources.staking_field_participation_wdash
import cash.p.terminal.resources.staking_field_staked
import cash.p.terminal.resources.staking_open_explorer
import cash.p.terminal.resources.staking_stage_confirmed
import cash.p.terminal.resources.staking_stage_hint_processing
import cash.p.terminal.resources.staking_stage_hint_queued
import cash.p.terminal.resources.staking_stage_hint_sent
import cash.p.terminal.resources.staking_stage_hint_unknown
import cash.p.terminal.resources.staking_stage_processing
import cash.p.terminal.resources.staking_stage_queued
import cash.p.terminal.resources.staking_stage_sent
import cash.p.terminal.resources.staking_stage_unknown
import cash.p.terminal.resources.staking_txid_bsc
import cash.p.terminal.ui_compose.components.HsIconButton
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private val CARD_RADIUS = 13.dp
private val FULL_TXID_MIN_WIDTH = 600.dp

@Composable
internal fun StakingDayHeader(day: StakingDay, modifier: Modifier = Modifier) {
    val text = when (day) {
        StakingDay.Today -> stringResource(Res.string.Timestamp_Today)
        StakingDay.Yesterday -> stringResource(Res.string.Timestamp_Yesterday)
        is StakingDay.Date -> day.text
    }
    Text(
        text = text.uppercase(),
        style = ComposeAppTheme.typography.subhead1,
        color = ComposeAppTheme.colors.textSecondary,
        modifier = modifier.padding(horizontal = 16.dp, vertical = 12.dp),
    )
}

@Composable
internal fun StakingHistoryCard(
    row: StakingHistoryRowUi,
    expanded: Boolean,
    onToggle: () -> Unit,
    actions: StackingCoinActions,
    type: StackingType,
    modifier: Modifier = Modifier,
) {
    val open = expanded && row.expandable
    val shape = RoundedCornerShape(CARD_RADIUS)
    Column(
        modifier = modifier
            .padding(start = 16.dp, end = 16.dp, bottom = 10.dp)
            .fillMaxWidth()
            .clip(shape)
            .border(1.dp, ComposeAppTheme.colors.borderDefault, shape)
            .padding(1.dp),
    ) {
        Column(
            modifier = Modifier
                .then(if (row.expandable) Modifier.clickable(role = Role.Button, onClick = onToggle) else Modifier)
                .semantics {
                    if (row.expandable) {
                        if (open) collapse { onToggle(); true } else expand { onToggle(); true }
                    }
                },
        ) {
            HistoryHeader(row, open)
            row.stage?.let { StageLine(row, it, actions) }
        }
        if (open) HistoryDetails(row, type, actions)
    }
}

@Composable
private fun HistoryHeader(row: StakingHistoryRowUi, open: Boolean) {
    val payout = row.kind == StakingHistoryKind.PAYOUT
    val rowStyle = if (payout) ComposeAppTheme.typography.subhead1 else ComposeAppTheme.typography.subhead2
    val horizontal = if (LocalStakingCompact.current) 7.dp else 10.dp
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 66.dp)
            .padding(horizontal = horizontal, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (LocalStakingCompact.current) 5.dp else 8.dp),
    ) {
        Icon(
            painter = painterResource(if (payout) Res.drawable.ic_payouts else Res.drawable.ic_accruals),
            contentDescription = null,
            tint = ComposeAppTheme.colors.textPrimary,
            modifier = Modifier.size(28.dp),
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = stringResource(if (payout) Res.string.payouts else Res.string.accruals),
                style = rowStyle,
                color = if (payout) ComposeAppTheme.colors.statusSuccess else ComposeAppTheme.colors.textPrimary,
            )
            SecondaryText(row.createdTime)
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = row.amount,
                style = rowStyle,
                color = if (payout) ComposeAppTheme.colors.statusSuccess else ComposeAppTheme.colors.textPrimary,
                maxLines = 1,
            )
            row.fiat?.let {
                SecondaryText(it, maxLines = 1)
            }
        }
        if (row.expandable) {
            Icon(
                painter = painterResource(Res.drawable.ic_balance_chevron_down_16),
                contentDescription = null,
                tint = if (open) ComposeAppTheme.colors.brandDefault else ComposeAppTheme.colors.iconSecondary,
                modifier = Modifier.size(16.dp).rotate(if (open) 180f else 0f),
            )
        }
    }
}

@Suppress("MultipleEmitters")
@Composable
private fun StageLine(row: StakingHistoryRowUi, stage: StakingPayoutStage, actions: StackingCoinActions) {
    val horizontal = if (LocalStakingCompact.current) 7.dp else 10.dp
    val withTime = stage == StakingPayoutStage.SENT || stage == StakingPayoutStage.CONFIRMED
    Box(
        Modifier
            .padding(horizontal = horizontal)
            .fillMaxWidth()
            .height(1.dp)
            .background(ComposeAppTheme.colors.borderDivider)
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 40.dp)
            .padding(horizontal = horizontal, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(
            painter = painterResource(stage.icon()),
            contentDescription = null,
            tint = stage.tone(),
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = stringResource(stage.title()),
            style = ComposeAppTheme.typography.subhead2,
            color = ComposeAppTheme.colors.textPrimary,
            modifier = Modifier.weight(1f),
        )
        if (withTime) {
            (row.sentTime ?: row.confirmedTime)?.let {
                Text(
                    text = it.substringBeforeLast(':'),
                    style = ComposeAppTheme.typography.caption,
                    color = ComposeAppTheme.colors.textSecondary,
                )
            }
            val url = row.explorerUrl
            if (url != null && stage == StakingPayoutStage.CONFIRMED) {
                ExplorerLink(text = "BscScan", onClick = { actions.onOpenUrl(url) })
            }
        }
    }
}

@Composable
private fun ExplorerLink(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    fontFamily: FontFamily? = null,
) {
    val label = stringResource(Res.string.staking_open_explorer)
    Row(
        modifier = modifier
            .defaultMinSize(minHeight = 32.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            style = ComposeAppTheme.typography.subhead2,
            color = ComposeAppTheme.colors.brandDefault,
            fontFamily = fontFamily,
            maxLines = 1,
            overflow = TextOverflow.MiddleEllipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Icon(
            painter = painterResource(Res.drawable.ic_staking_external_link),
            contentDescription = null,
            tint = ComposeAppTheme.colors.brandDefault,
            modifier = Modifier.padding(start = 4.dp).size(14.dp),
        )
    }
}

@Composable
private fun HistoryDetails(row: StakingHistoryRowUi, type: StackingType, actions: StackingCoinActions) {
    val fields = detailFields(row, type)
    val hint = row.stage?.hint()
    val accrual = row.kind == StakingHistoryKind.ACCRUAL
    val txId = row.txId
    val url = row.explorerUrl
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ComposeAppTheme.colors.surfacePrimary)
            .padding(horizontal = 10.dp)
            .padding(top = 12.dp, bottom = if (url == null) 12.dp else 6.dp),
    ) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            fields.forEachIndexed { index, (label, value) ->
                if (index > 0) {
                    Box(Modifier.width(1.dp).fillMaxHeight().background(ComposeAppTheme.colors.borderDivider))
                }
                Column(
                    Modifier.weight(if (accrual && index == 1) 1.5f else 1f).padding(2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = label,
                        style = ComposeAppTheme.typography.caption,
                        color = ComposeAppTheme.colors.textSecondary,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = value,
                        style = ComposeAppTheme.typography.subhead1,
                        color = ComposeAppTheme.colors.textPrimary,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
        if (txId != null && url != null) TxIdRow(txId, url, actions)
        hint?.let {
            Text(
                text = stringResource(it),
                style = ComposeAppTheme.typography.caption,
                color = ComposeAppTheme.colors.textSecondary,
                modifier = Modifier.padding(top = 10.dp),
            )
        }
    }
}

@Composable
private fun detailFields(row: StakingHistoryRowUi, type: StackingType): List<Pair<String, String>> = buildList {
    if (row.kind == StakingHistoryKind.ACCRUAL) {
        add(stringResource(Res.string.staking_field_accrued) to row.createdTime)
        row.stakedAmount?.let {
            val label = if (type == StackingType.WDASH) {
                Res.string.staking_field_participation_wdash
            } else {
                Res.string.staking_field_staked
            }
            add(stringResource(label) to it)
        }
        return@buildList
    }
    val created = if (row.stage != null) Res.string.staking_field_created else Res.string.staking_field_history_entry
    add(stringResource(created) to row.createdTime)
    val withTime = row.stage == StakingPayoutStage.SENT || row.stage == StakingPayoutStage.CONFIRMED
    row.sentTime?.takeIf { withTime }?.let { add(stringResource(Res.string.staking_stage_sent) to it) }
    row.confirmedTime?.takeIf { row.stage == StakingPayoutStage.CONFIRMED }
        ?.let { add(stringResource(Res.string.staking_field_confirmed) to it) }
}

@Suppress("MultipleEmitters")
@Composable
private fun TxIdRow(txId: String, url: String, actions: StackingCoinActions) {
    Box(Modifier.padding(top = 10.dp).fillMaxWidth().height(1.dp).background(ComposeAppTheme.colors.borderDivider))
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(Res.string.staking_txid_bsc),
            style = ComposeAppTheme.typography.caption,
            color = ComposeAppTheme.colors.textSecondary,
        )
        BoxWithConstraints(Modifier.padding(start = 6.dp).weight(1f)) {
            ExplorerLink(
                text = if (maxWidth >= FULL_TXID_MIN_WIDTH) txId else "${txId.take(8)}…${txId.takeLast(6)}",
                fontFamily = FontFamily.Monospace,
                onClick = { actions.onOpenUrl(url) },
            )
        }
        HsIconButton(onClick = { actions.onCopy(txId) }, modifier = Modifier.size(44.dp)) {
            Icon(
                painter = painterResource(Res.drawable.ic_copy_20),
                contentDescription = stringResource(Res.string.staking_copy_txid),
                tint = ComposeAppTheme.colors.brandDefault,
            )
        }
    }
}

private fun StakingPayoutStage.icon(): DrawableResource = when (this) {
    StakingPayoutStage.QUEUED -> Res.drawable.ic_staking_stage_queued
    StakingPayoutStage.PROCESSING -> Res.drawable.ic_staking_stage_processing
    StakingPayoutStage.SENT -> Res.drawable.ic_staking_stage_sent
    StakingPayoutStage.CONFIRMED -> Res.drawable.ic_staking_stage_confirmed
    StakingPayoutStage.UNKNOWN -> Res.drawable.ic_staking_stage_unknown
}

private fun StakingPayoutStage.title(): StringResource = when (this) {
    StakingPayoutStage.QUEUED -> Res.string.staking_stage_queued
    StakingPayoutStage.PROCESSING -> Res.string.staking_stage_processing
    StakingPayoutStage.SENT -> Res.string.staking_stage_sent
    StakingPayoutStage.CONFIRMED -> Res.string.staking_stage_confirmed
    StakingPayoutStage.UNKNOWN -> Res.string.staking_stage_unknown
}

private fun StakingPayoutStage.hint(): StringResource? = when (this) {
    StakingPayoutStage.QUEUED -> Res.string.staking_stage_hint_queued
    StakingPayoutStage.PROCESSING -> Res.string.staking_stage_hint_processing
    StakingPayoutStage.SENT -> Res.string.staking_stage_hint_sent
    StakingPayoutStage.UNKNOWN -> Res.string.staking_stage_hint_unknown
    StakingPayoutStage.CONFIRMED -> null
}

@Composable
private fun StakingPayoutStage.tone(): Color = when (this) {
    StakingPayoutStage.CONFIRMED -> ComposeAppTheme.colors.statusSuccess
    StakingPayoutStage.SENT -> ComposeAppTheme.colors.brandDefault
    StakingPayoutStage.UNKNOWN -> ComposeAppTheme.colors.textSecondary
    StakingPayoutStage.QUEUED, StakingPayoutStage.PROCESSING -> ComposeAppTheme.colors.statusWarning
}

@Composable
private fun HistoryPreviewList(rows: List<StakingHistoryRowUi>, openId: Long?, type: StackingType) {
    Column {
        rows.forEach {
            StakingHistoryCard(
                it, expanded = it.id == openId, onToggle = {}, actions = NoOpStackingCoinActions, type = type,
            )
        }
    }
}

@Preview(widthDp = 360, heightDp = 1200)
@Composable
private fun StakingHistoryAllStagesPreview() {
    StakingPreviewFrame {
        HistoryPreviewList(previewPayoutRows(), PREVIEW_CONFIRMED_ROW_ID, StackingType.WDASH)
    }
}

@Preview(widthDp = 360, heightDp = 1200)
@Composable
private fun StakingHistoryAllStagesLightPreview() {
    StakingPreviewFrame(dark = false) {
        HistoryPreviewList(previewPayoutRows(), PREVIEW_ACCRUAL_ROW_ID, StackingType.WDASH)
    }
}

@Composable
private fun SecondaryText(text: String, maxLines: Int = Int.MAX_VALUE) {
    Text(
        text = text,
        style = ComposeAppTheme.typography.subhead2,
        color = ComposeAppTheme.colors.textSecondary,
        maxLines = maxLines,
    )
}
