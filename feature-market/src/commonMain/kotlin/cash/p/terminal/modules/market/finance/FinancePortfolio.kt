package cash.p.terminal.modules.market.finance

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cash.p.terminal.modules.coin.page.CoinAvatar
import cash.p.terminal.modules.market.home.EmptyReason
import cash.p.terminal.modules.market.home.GAP
import cash.p.terminal.modules.market.home.HIDDEN_BALANCE
import cash.p.terminal.modules.market.home.LoadStatus
import cash.p.terminal.modules.market.home.LoadingBox
import cash.p.terminal.modules.market.home.MarketIcon
import cash.p.terminal.modules.market.home.MarketText
import cash.p.terminal.modules.market.home.MessageBox
import cash.p.terminal.modules.market.home.ShareBar
import cash.p.terminal.modules.market.home.WalletSummary
import cash.p.terminal.modules.market.home.color
import cash.p.terminal.modules.market.home.labelRes
import cash.p.terminal.modules.market.home.topDivider
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.ic_market_arrow_right
import cash.p.terminal.resources.ic_wallet_24
import cash.p.terminal.resources.market_finance_assets_period
import cash.p.terminal.resources.market_finance_portfolio_note
import cash.p.terminal.resources.market_tab_wallet
import cash.p.terminal.resources.market_wallet_no_account
import cash.p.terminal.resources.market_wallet_no_coins
import cash.p.terminal.ui_compose.components.ExcludedBadge
import cash.p.terminal.ui_compose.theme.ComposeAppTheme
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun PortfolioTab(state: FinanceState, actions: FinanceActions) {
    val portfolio = state.portfolio
    val summary = portfolio.summary
    when {
        portfolio.isLoading -> LoadingBox()
        portfolio.emptyReason != null || summary == null -> PortfolioEmpty(portfolio.emptyReason)
        else -> Column {
            PortfolioTotal(portfolio, summary)
            if (state.status == LoadStatus.Error) RetryNotice(actions.onRetry)
            MarketText(
                stringResource(Res.string.market_finance_portfolio_note), ComposeAppTheme.typography.caption,
                ComposeAppTheme.colors.textSecondary, lineHeight = 19,
                modifier = Modifier.padding(top = 12.dp, bottom = 12.dp).fillMaxWidth().testTag("detail"),
            )
            portfolio.rows.forEachIndexed { index, row ->
                PortfolioRowItem(row, index, hasDivider = index > 0) { actions.onOpenCoin(row.id) }
            }
            WalletButton(actions.onShowWallet)
        }
    }
}

@Composable
private fun PortfolioEmpty(reason: EmptyReason?) {
    val text = if (reason == EmptyReason.NoWalletAccount) {
        stringResource(Res.string.market_wallet_no_account)
    } else {
        stringResource(Res.string.market_wallet_no_coins)
    }
    MessageBox(text, Res.drawable.ic_wallet_24) {}
}

@Composable
private fun PortfolioTotal(portfolio: PortfolioState, summary: WalletSummary) = Column {
    MarketText(
        stringResource(Res.string.market_finance_assets_period, stringResource(portfolio.period.labelRes())),
        ComposeAppTheme.typography.caption, ComposeAppTheme.colors.textSecondary, lineHeight = 17,
        modifier = Modifier.fillMaxWidth().testTag("assetsLabel"),
    )
    Row(
        modifier = Modifier.padding(top = 4.dp).fillMaxWidth().testTag("stathead"),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MarketText(
            summary.total ?: HIDDEN_BALANCE, ComposeAppTheme.typography.headline1,
            ComposeAppTheme.colors.textPrimary, lineHeight = 29,
            modifier = Modifier.weight(1f, fill = false).testTag("total"),
        )
        summary.change?.let {
            MarketText(
                it, ComposeAppTheme.typography.subhead1, summary.changeTrend.color(), lineHeight = 18,
                modifier = Modifier.padding(bottom = 2.dp).testTag("totalChange"),
            )
        }
    }
    ShareBar(portfolio.rows.map { it.holding.share?.toFloat() }, Modifier.padding(top = 12.dp))
}

@Composable
private fun PortfolioRowItem(row: PortfolioRow, index: Int, hasDivider: Boolean, onOpen: () -> Unit) {
    val holding = row.holding
    Row(
        modifier = Modifier
            .testTag("pick")
            .fillMaxWidth()
            .height(60.dp)
            .let { if (hasDivider) it.topDivider(ComposeAppTheme.colors.borderDivider) else it }
            .clickable(enabled = row.canOpen, onClick = onOpen),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CoinAvatar(row.imageUrl, 32, Modifier.testTag("icon"))
        Column(Modifier.weight(1f).testTag("who"), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            SymbolWithShare(row, index)
            MarketText(
                text = if (holding.isHidden) HIDDEN_BALANCE else holding.amount.orEmpty(),
                style = ComposeAppTheme.typography.caption, color = ComposeAppTheme.colors.textSecondary,
                lineHeight = 16, modifier = Modifier.testTag("amount"),
            )
        }
        Column(
            modifier = Modifier.widthIn(min = 88.dp).width(IntrinsicSize.Max).testTag("num"),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            horizontalAlignment = Alignment.End,
        ) {
            MarketText(
                text = if (holding.isHidden) HIDDEN_BALANCE else holding.value ?: GAP,
                style = ComposeAppTheme.typography.subhead1, color = ComposeAppTheme.colors.textPrimary,
                lineHeight = 18, textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth().testTag("value"),
            )
            MarketText(
                text = row.change.text, style = ComposeAppTheme.typography.caption, color = row.change.trend.color(),
                lineHeight = 16, textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth().testTag("change"),
            )
        }
    }
}

@Composable
private fun SymbolWithShare(row: PortfolioRow, index: Int) {
    Row(
        modifier = Modifier.fillMaxWidth().testTag("name"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        MarketText(
            row.symbol, ComposeAppTheme.typography.subhead1, ComposeAppTheme.colors.textPrimary,
            lineHeight = 19, modifier = Modifier.weight(1f, fill = false).testTag("symbol"),
        )
        if (row.holding.isPartlyExcluded) ExcludedBadge()
        row.shareText?.let {
            Row(
                modifier = Modifier.testTag("share"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val colors = ComposeAppTheme.colors.portfolioShares
                Spacer(Modifier.size(8.dp).background(colors[index % colors.size], CircleShape).testTag("swatch"))
                MarketText(
                    it, ComposeAppTheme.typography.caption, ComposeAppTheme.colors.textSecondary, lineHeight = 18,
                )
            }
        }
    }
}

@Composable
private fun WalletButton(onClick: () -> Unit) {
    Row(
        modifier = Modifier.testTag("hwallet").fillMaxWidth().height(48.dp).clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        MarketText(
            stringResource(Res.string.market_tab_wallet), ComposeAppTheme.typography.subhead1,
            ComposeAppTheme.colors.brandDefault, lineHeight = 18,
        )
        MarketIcon(Res.drawable.ic_market_arrow_right, ComposeAppTheme.colors.brandDefault, 17.dp)
    }
}
