package cash.p.terminal.modules.market.finance

import cash.p.terminal.modules.coin.page.MarketFacts
import cash.p.terminal.modules.coin.page.change
import cash.p.terminal.modules.market.data.MarketHolding
import cash.p.terminal.modules.market.data.MarketHoldings
import cash.p.terminal.modules.market.data.byValue
import cash.p.terminal.modules.market.home.EmptyReason
import cash.p.terminal.modules.market.home.MarketCellFactory
import cash.p.terminal.modules.market.home.MarketHomeProjector
import cash.p.terminal.modules.market.home.summary
import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.wallet.StackingType
import java.math.BigDecimal

private const val WRAPPED_DASH = "wdash"
private const val DASH = "dash"
private const val SHARE_DECIMALS = 1
internal val ECOSYSTEM_COINS = listOf("piratecash", "cosanta", WRAPPED_DASH)

/** Coins with something on them, the most valuable first. */
internal fun FinanceModel.portfolio(): List<MarketHolding> =
    holdings?.items.orEmpty().filter { it.amount.signum() > 0 }.byValue()

internal fun List<MarketHolding>.pagedIds(): List<String> = filterNot { it.isCustom }.map { it.coinUid }

internal class FinanceProjector(
    private val cells: MarketCellFactory,
    private val home: MarketHomeProjector,
    private val staking: StakingProjector,
) {

    fun project(m: FinanceModel) = FinanceState(
        tab = m.tab,
        staking = staking.project(m),
        portfolio = portfolio(m),
        ecosystem = ECOSYSTEM_COINS.mapNotNull { ecosystemCoin(m, it) },
        status = m.status,
    )

    private fun portfolio(m: FinanceModel): PortfolioState {
        val h = m.holdings?.takeUnless { it.isLoading }
        val held = if (h == null) emptyList() else m.portfolio()
        val changes = held.mapNotNull { holding -> m.change(holding)?.let { holding.coinUid to it } }.toMap()
        return PortfolioState(
            isLoading = h == null,
            period = m.period,
            summary = h?.takeIf { held.isNotEmpty() }?.let { cells.summary(it, m.holdingsCurrency, changes) },
            rows = if (h == null) emptyList() else held.map { holding -> portfolioRow(h, holding, m, changes) },
            emptyReason = when {
                h == null || held.isNotEmpty() -> null
                h.hasAccount -> EmptyReason.NoWalletCoins
                else -> EmptyReason.NoWalletAccount
            },
        )
    }

    private fun portfolioRow(
        h: MarketHoldings,
        holding: MarketHolding,
        m: FinanceModel,
        changes: Map<String, BigDecimal>,
    ): PortfolioRow {
        val cell = home.holdingCell(h, holding, m.holdingsCurrency)
        return PortfolioRow(
            id = holding.coinUid,
            symbol = holding.symbol,
            imageUrl = holding.imageUrl,
            canOpen = !holding.isCustom,
            holding = cell,
            shareText = cell.share?.let { cells.share(it, SHARE_DECIMALS) },
            change = cells.change(changes[holding.coinUid]),
        )
    }

    private fun FinanceModel.change(holding: MarketHolding) =
        if (holding.isCustom) null else entries[holding.coinUid]?.change(period, code)

    private fun ecosystemCoin(m: FinanceModel, id: String): EcosystemCoin? {
        val entry = m.entries[id] ?: return null
        return EcosystemCoin(
            id = id,
            symbol = entry.symbol,
            name = entry.name,
            imageUrl = entry.imageUrl,
            price = cells.price(entry.price(m.code), m.currency),
            change = cells.change(entry.change(ChartPeriod.DAY, m.code)),
            facts = MarketFacts(
                rank = entry.rank,
                marketCap = cells.short(entry.marketCap(m.code), m.currency),
                volume24h = cells.short(entry.volume(m.code), m.currency),
            ),
            compareWith = DASH.takeIf { id == WRAPPED_DASH },
            stakingCoin = StackingType.ofCoin(id),
        )
    }
}
