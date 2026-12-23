package cash.p.terminal.modules.market.finance

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cash.p.terminal.modules.coin.page.CoinAvatar
import cash.p.terminal.modules.coin.page.MarketFacts
import cash.p.terminal.modules.market.home.GAP
import cash.p.terminal.modules.market.home.LoadStatus
import cash.p.terminal.modules.market.home.LoadingBox
import cash.p.terminal.modules.market.home.MarketIcon
import cash.p.terminal.modules.market.home.MarketText
import cash.p.terminal.modules.market.home.MessageBox
import cash.p.terminal.modules.market.home.color
import cash.p.terminal.modules.market.home.topDivider
import cash.p.terminal.resources.Button_Retry
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.SyncError
import cash.p.terminal.resources.coin_chart_rank
import cash.p.terminal.resources.coin_compare_with
import cash.p.terminal.resources.ic_market_calculator
import cash.p.terminal.resources.ic_market_chart_line
import cash.p.terminal.resources.ic_market_chevron_right
import cash.p.terminal.resources.ic_sync_error
import cash.p.terminal.resources.market_finance_calculate_staking
import cash.p.terminal.resources.market_finance_ecosystem_period
import cash.p.terminal.resources.market_finance_volume
import cash.p.terminal.resources.market_metric_market_cap
import cash.p.terminal.ui_compose.components.ButtonSecondaryDefault
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun EcosystemTab(state: FinanceState, actions: FinanceActions) = Column {
    MarketText(
        stringResource(Res.string.market_finance_ecosystem_period), ComposeAppTheme.typography.caption,
        ComposeAppTheme.colors.textSecondary, lineHeight = 19,
        modifier = Modifier.fillMaxWidth().testTag("detail"),
    )
    when {
        state.ecosystem.isNotEmpty() -> Column(
            modifier = Modifier.padding(top = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            state.ecosystem.forEach { EcosystemCard(it, actions) }
        }

        state.status == LoadStatus.Loading -> LoadingBox()
        else -> MessageBox(stringResource(Res.string.SyncError), Res.drawable.ic_sync_error) {
            ButtonSecondaryDefault(stringResource(Res.string.Button_Retry), actions.onRetry)
        }
    }
}

@Composable
private fun EcosystemCard(coin: EcosystemCoin, actions: FinanceActions) {
    Column(
        modifier = Modifier
            .testTag("ecos")
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(ComposeAppTheme.colors.backgroundBase)
            .padding(horizontal = 12.dp),
    ) {
        EcosystemHead(coin) { actions.onOpenCoin(coin.id) }
        EcosystemFacts(coin.facts)
        coin.stakingCoin?.let { staking ->
            val text = stringResource(Res.string.market_finance_calculate_staking)
            EcosystemAction("hcalc", Res.drawable.ic_market_calculator, text) { actions.onCalculateStaking(staking) }
        }
        coin.compareWith?.let { withId ->
            val text = stringResource(Res.string.coin_compare_with, withId.uppercase())
            EcosystemAction("hpair", Res.drawable.ic_market_chart_line, text) { actions.onCompare(coin.id, withId) }
        }
    }
}

@Composable
private fun EcosystemHead(coin: EcosystemCoin, onOpen: () -> Unit) {
    Row(
        modifier = Modifier.testTag("pick").fillMaxWidth().height(60.dp).clickable(onClick = onOpen),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CoinAvatar(coin.imageUrl, 32, Modifier.testTag("icon"))
        Column(Modifier.weight(1f).testTag("who"), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            MarketText(
                coin.symbol, ComposeAppTheme.typography.subhead1, ComposeAppTheme.colors.textPrimary,
                lineHeight = 19, modifier = Modifier.fillMaxWidth().testTag("name"),
            )
            MarketText(
                coin.name, ComposeAppTheme.typography.caption, ComposeAppTheme.colors.textSecondary,
                lineHeight = 18, modifier = Modifier.fillMaxWidth().testTag("fullName"),
            )
        }
        Column(
            modifier = Modifier.widthIn(min = 82.dp).width(IntrinsicSize.Max).testTag("num"),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            horizontalAlignment = Alignment.End,
        ) {
            MarketText(
                coin.price, ComposeAppTheme.typography.subhead1, ComposeAppTheme.colors.textPrimary,
                lineHeight = 18, textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth().testTag("value"),
            )
            MarketText(
                coin.change.text, ComposeAppTheme.typography.caption, coin.change.trend.color(),
                lineHeight = 17, textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth().testTag("change"),
            )
        }
        MarketIcon(
            Res.drawable.ic_market_chevron_right, ComposeAppTheme.colors.iconSecondary, 16.dp,
            Modifier.testTag("chevron"),
        )
    }
}

@Composable
private fun EcosystemFacts(facts: MarketFacts) {
    Row(
        modifier = Modifier
            .testTag("vtotal")
            .fillMaxWidth()
            .topDivider(ComposeAppTheme.colors.borderDivider)
            .padding(top = 9.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Fact(stringResource(Res.string.coin_chart_rank), facts.rank?.let { "#$it" } ?: GAP)
        Fact(stringResource(Res.string.market_metric_market_cap), facts.marketCap)
        Fact(stringResource(Res.string.market_finance_volume), facts.volume24h)
    }
}

@Composable
private fun Fact(label: String, value: String) {
    Column(Modifier.width(IntrinsicSize.Max).testTag("fact"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        MarketText(
            label, ComposeAppTheme.typography.caption, ComposeAppTheme.colors.textSecondary, lineHeight = 18,
            modifier = Modifier.fillMaxWidth().testTag("factLabel"),
        )
        MarketText(
            value, ComposeAppTheme.typography.subhead1, ComposeAppTheme.colors.textPrimary, lineHeight = 17,
            modifier = Modifier.testTag("factValue"),
        )
    }
}

@Composable
private fun EcosystemAction(tag: String, icon: DrawableResource, text: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .testTag(tag)
            .fillMaxWidth()
            .height(44.dp)
            .topDivider(ComposeAppTheme.colors.borderDivider)
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        MarketIcon(icon, ComposeAppTheme.colors.brandDefault, 17.dp)
        MarketText(text, ComposeAppTheme.typography.subhead1, ComposeAppTheme.colors.brandDefault, lineHeight = 17)
    }
}
