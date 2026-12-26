package cash.p.terminal.modules.market.finance

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import cash.p.terminal.modules.coin.page.AmountTextField
import cash.p.terminal.modules.coin.page.BalanceButton
import cash.p.terminal.modules.coin.page.CoinAvatar
import cash.p.terminal.modules.coin.page.SheetLinkButton
import cash.p.terminal.modules.coin.page.TonalButton
import cash.p.terminal.modules.market.home.GAP
import cash.p.terminal.modules.market.home.MarketText
import cash.p.terminal.modules.market.home.SegmentedControl
import cash.p.terminal.modules.market.home.topDivider
import cash.p.terminal.network.pirate.domain.enity.PeriodType
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.coin_staking_sheet
import cash.p.terminal.resources.ic_coins_stacking
import cash.p.terminal.resources.ic_market_chevron_right
import cash.p.terminal.resources.market_staking_30_days
import cash.p.terminal.resources.market_staking_day
import cash.p.terminal.resources.market_staking_invalid
import cash.p.terminal.resources.market_staking_open
import cash.p.terminal.resources.market_staking_period
import cash.p.terminal.resources.market_staking_rate
import cash.p.terminal.resources.market_staking_rate_value
import cash.p.terminal.resources.market_staking_week
import cash.p.terminal.resources.market_staking_year
import cash.p.terminal.resources.offline_transaction_amount
import cash.p.terminal.resources.staking_yield_calculating
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import cash.p.terminal.wallet.StackingType
import cash.p.terminal.wallet.coinImageUrl
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun StakingTab(state: StakingState, actions: FinanceActions) = Column {
    SegmentedControl(
        options = StackingType.entries,
        selected = state.coin,
        label = { it.ticker },
        onSelect = actions.onSelectStakingCoin,
        cornerRadius = 16.dp,
        leading = { CoinAvatar(coinImageUrl(it.coinUid), 22) },
    )
    Spacer(Modifier.height(12.dp))
    AmountCard(state, actions)
    RateLine(state.rate)
    YieldTable(state)
    if (state.canRetry) RetryNotice(actions.onRetry)
    Spacer(Modifier.height(12.dp))
    actions.onOpenStaking?.let { onOpenStaking ->
        TonalButton(
            tag = "ostaking",
            icon = Res.drawable.ic_coins_stacking,
            label = stringResource(Res.string.coin_staking_sheet, state.coin.ticker),
            onClick = { onOpenStaking(state.coin) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
    SheetLinkButton(
        tag = "open",
        text = stringResource(Res.string.market_staking_open, state.name),
        icon = null,
        onClick = { actions.onOpenCoin(state.coin.coinUid) },
        trailingIcon = Res.drawable.ic_market_chevron_right,
    )
}

@Composable
private fun AmountCard(state: StakingState, actions: FinanceActions) {
    val colors = ComposeAppTheme.colors
    val typography = ComposeAppTheme.typography
    Column(
        modifier = Modifier
            .testTag("stakevalue")
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.backgroundBase)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(Modifier.fillMaxWidth().height(36.dp), verticalAlignment = Alignment.CenterVertically) {
            MarketText(
                stringResource(Res.string.offline_transaction_amount), typography.subhead2, colors.textSecondary,
                lineHeight = 17, modifier = Modifier.weight(1f),
            )
            state.balance?.let { balance ->
                val modifier = Modifier.testTag("usebal").height(36.dp)
                BalanceButton(balance, state.canInsertBalance, actions.onInsertBalance, modifier)
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().height(44.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AmountTextField(state.input, state.isInvalid, actions.onStakeInput, Modifier.weight(1f).testTag("amount"))
            MarketText(state.coin.ticker, typography.body, colors.textPrimary, lineHeight = 20)
        }
        MarketText(state.worth, typography.caption, colors.textSecondary, lineHeight = 18, Modifier.testTag("worth"))
        if (state.isInvalid) {
            MarketText(
                stringResource(Res.string.market_staking_invalid), typography.caption, colors.statusError,
                lineHeight = 18, modifier = Modifier.fillMaxWidth().testTag("error"), maxLines = 3,
            )
        }
    }
}

@Composable
private fun RateLine(rate: StakingRate) {
    val colors = ComposeAppTheme.colors
    val typography = ComposeAppTheme.typography
    Row(
        modifier = Modifier.testTag("rate").padding(top = 12.dp, bottom = 3.dp).fillMaxWidth().heightIn(min = 32.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MarketText(
            stringResource(Res.string.market_staking_rate), typography.subhead2, colors.textPrimary, lineHeight = 20,
            modifier = Modifier.weight(1f),
        )
        val text = when (rate) {
            is StakingRate.Percent -> stringResource(Res.string.market_staking_rate_value, rate.text)
            StakingRate.Calculating -> stringResource(Res.string.staking_yield_calculating)
            StakingRate.Unknown, StakingRate.Failed -> GAP
        }
        val color = if (rate is StakingRate.Percent) colors.brandDefault else colors.textSecondary
        MarketText(text, typography.subhead1, color, lineHeight = 20)
    }
}

@Composable
private fun YieldTable(state: StakingState) {
    val colors = ComposeAppTheme.colors
    val typography = ComposeAppTheme.typography
    YieldRow(
        cells = listOf(stringResource(Res.string.market_staking_period), state.coin.ticker, state.currencyCode),
        styles = List(3) { typography.caption to colors.textSecondary },
    )
    state.rows.forEachIndexed { index, row ->
        val coinColor = if (row.coin == GAP) colors.textSecondary else colors.statusSuccess
        YieldRow(
            cells = listOf(row.period.label(), row.coin, row.fiat),
            styles = listOf(
                typography.subhead2 to colors.textPrimary,
                typography.subhead1 to coinColor,
                typography.subhead2 to colors.textPrimary,
            ),
            modifier = if (index > 0) Modifier.topDivider(colors.borderDivider) else Modifier,
        )
    }
}

private val YIELD_WEIGHTS = listOf(0.94f, 1f, 1.1f)

@Composable
private fun YieldRow(cells: List<String>, styles: List<Pair<TextStyle, Color>>, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.testTag("yield").fillMaxWidth().heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        cells.forEachIndexed { index, text ->
            val (style, color) = styles[index]
            MarketText(
                text, style, color, lineHeight = 20,
                modifier = Modifier.weight(YIELD_WEIGHTS[index]),
                textAlign = if (index == 0) TextAlign.Start else TextAlign.End,
                maxLines = 2,
            )
        }
    }
}

@Composable
private fun PeriodType.label(): String = when (this) {
    PeriodType.DAY -> stringResource(Res.string.market_staking_day)
    PeriodType.WEEK -> stringResource(Res.string.market_staking_week)
    PeriodType.MONTH -> stringResource(Res.string.market_staking_30_days)
    PeriodType.YEAR -> stringResource(Res.string.market_staking_year)
    PeriodType.UNKNOWN -> GAP
}

@Preview(heightDp = 800)
@Composable
private fun StakingPreview() = ComposeAppTheme { FinanceScreen(FinanceSamples.stakingTab, FinanceActions()) }

@Preview(heightDp = 800)
@Composable
private fun StakingInvalidPreview() = ComposeAppTheme { FinanceScreen(FinanceSamples.stakingInvalid, FinanceActions()) }

@Preview(heightDp = 800)
@Composable
private fun StakingErrorPreview() = ComposeAppTheme { FinanceScreen(FinanceSamples.stakingError, FinanceActions()) }
