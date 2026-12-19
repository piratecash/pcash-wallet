package cash.p.terminal.featureStacking.ui.stackingCoinScreen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.featureStacking.ui.staking.StackingType
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ic_info_20
import cash.p.terminal.resources.staking_notice_accumulated
import cash.p.terminal.resources.staking_notice_active
import cash.p.terminal.resources.staking_notice_balance_of_minimum
import cash.p.terminal.resources.staking_notice_minimum_balance
import cash.p.terminal.resources.staking_notice_minimum_payout
import cash.p.terminal.resources.staking_notice_not_active
import cash.p.terminal.resources.staking_notice_to_activation
import cash.p.terminal.resources.staking_notice_to_payout
import cash.p.terminal.resources.staking_notice_waiting_pool
import cash.p.terminal.resources.staking_notice_waiting_title
import cash.p.terminal.resources.waiting_for_stacking
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun StakingNoticeCard(type: StackingType, notice: StakingNoticeUi, modifier: Modifier = Modifier) {
    val ticker = type.ticker
    val (title, body) = when (notice) {
        is StakingNoticeUi.ToActivation -> Pair(
            notice.remaining?.let { stringResource(Res.string.staking_notice_to_activation, it) }
                ?: stringResource(Res.string.staking_notice_not_active),
            notice.balance
                ?.let { stringResource(Res.string.staking_notice_balance_of_minimum, it, notice.minimum, ticker) }
                ?: stringResource(Res.string.staking_notice_minimum_balance, notice.minimum, ticker),
        )

        is StakingNoticeUi.ToPayout -> Pair(
            notice.remaining?.let { stringResource(Res.string.staking_notice_to_payout, it) }
                ?: stringResource(Res.string.staking_notice_active),
            notice.accumulated
                ?.let { stringResource(Res.string.staking_notice_accumulated, it, notice.minimum, ticker) }
                ?: stringResource(Res.string.staking_notice_minimum_payout, notice.minimum, ticker),
        )

        StakingNoticeUi.WaitingFirstAccrual -> Pair(
            stringResource(Res.string.staking_notice_waiting_title),
            type.maxHoursUntilFirstAccrual?.let { stringResource(Res.string.waiting_for_stacking, it) }
                ?: stringResource(Res.string.staking_notice_waiting_pool),
        )
    }
    Column(
        modifier = modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(ComposeAppTheme.colors.brandDefault15)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .semantics(mergeDescendants = true) {},
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                painter = painterResource(Res.drawable.ic_info_20),
                contentDescription = null,
                tint = ComposeAppTheme.colors.brandDefault,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = title,
                style = ComposeAppTheme.typography.subhead1,
                color = ComposeAppTheme.colors.brandDefault,
                modifier = Modifier.padding(start = 7.dp),
            )
        }
        Text(
            text = body,
            style = ComposeAppTheme.typography.subhead2,
            color = ComposeAppTheme.colors.textPrimary,
            modifier = Modifier.padding(start = 27.dp, top = 5.dp),
        )
    }
}

@Preview(widthDp = 360, heightDp = 420)
@Composable
private fun StakingNoticeCardPreview() {
    StakingPreviewFrame {
        Column {
            StakingNoticeCard(StackingType.PCASH, StakingNoticeUi.ToActivation("37,5 PIRATE", "62,5", "100"))
            StakingNoticeCard(
                StackingType.WDASH,
                StakingNoticeUi.ToPayout("0,95643 wDASH", "0,04357", "1"),
                Modifier.padding(top = 12.dp),
            )
            StakingNoticeCard(StackingType.WDASH, StakingNoticeUi.WaitingFirstAccrual, Modifier.padding(top = 12.dp))
            StakingNoticeCard(
                StackingType.COSANTA,
                StakingNoticeUi.ToActivation(null, null, "1"),
                Modifier.padding(top = 12.dp),
            )
        }
    }
}
