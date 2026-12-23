package cash.p.terminal.shared.desktop

import cash.p.terminal.featureStacking.ui.staking.StackingPage
import cash.p.terminal.wallet.StackingType
import cash.p.terminal.modules.market.MarketPages
import cash.p.terminal.modules.markdown.MarkdownPage
import cash.p.terminal.navigation.HSPage

class DesktopMarketPages : MarketPages {
    override fun markdown(url: String): HSPage = MarkdownPage(MarkdownPage.Input(url, true))
    override fun staking(coinUid: String): HSPage? = StackingType.ofCoin(coinUid)?.let(::StackingPage)
}
