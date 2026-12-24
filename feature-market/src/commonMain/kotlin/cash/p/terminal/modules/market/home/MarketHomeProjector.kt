package cash.p.terminal.modules.market.home

import cash.p.terminal.modules.market.MarketModule.Tab
import cash.p.terminal.modules.market.data.MarketHolding
import cash.p.terminal.modules.market.data.MarketHoldings
import cash.p.terminal.modules.market.data.byValue
import cash.p.terminal.modules.market.data.change
import cash.p.terminal.modules.market.data.hasRate
import cash.p.terminal.modules.market.data.sharePercent
import cash.p.terminal.modules.market.data.subtotal
import cash.p.terminal.modules.market.data.total
import cash.p.terminal.modules.market.settings.maxPeriodAvailable
import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.network.pirate.domain.market.MarketCoin
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.entities.Currency
import java.math.BigDecimal
import kotlin.time.Clock

private const val FIRST_ROWS_WITHOUT_REPORT = 12
private const val AMOUNT_DECIMALS = 8

/** The whole screen state from the raw model and the clock. Raw values stay in the model, the state carries text. */
internal class MarketHomeProjector(
    private val cells: MarketCellFactory,
    private val formatter: IAppNumberFormatter,
    private val clock: Clock = Clock.System,
) {
    fun project(m: HomeModel): MarketHomeState {
        val list = listState(m)
        return MarketHomeState(
            tab = m.tab,
            currencyCode = m.currency.code,
            period = m.settings.period,
            pick = m.pick,
            rankLimit = m.rankLimit,
            sorting = m.settings.coinsSorting,
            showCollections = m.settings.collectionsEnabled,
            showSparklines = m.showsSparklines(),
            metrics = m.settings.metrics,
            activeMetric = m.activeMetric,
            rowPeriod = m.rowPeriod,
            maxPeriodAvailable = maxPeriodAvailable(m.activePick.isMover, m.settings.coinsSorting),
            search = m.typedQuery?.let { SearchState(it, foundCount(m, list), m.searchResets) },
            picks = picksState(m),
            list = list,
            walletSummary = if (m.tab == Tab.Wallet) walletSummary(m) else null,
        )
    }

    private fun foundCount(m: HomeModel, list: ListState) =
        if (m.tab == Tab.Coins) m.list.totalCount else list.rows.size

    private fun HomeModel.showsSparklines() =
        settings.sparklinesEnabled && tab != Tab.Wallet && activeMetric.showsSparkline

    private fun picksState(m: HomeModel): PicksState {
        val key = m.expectedPicksKey()
        if (key == null || m.picks.key != key) return PicksState(status = LoadStatus.Loading)
        val items = m.picks.coins.map { pickItem(it, key.pick, m) }
        return PicksState(items, m.picks.status, items.size.takeIf { key.pick == PickKind.PCash && it > 0 })
    }

    fun pickItem(coin: MarketCoin, pick: PickKind, m: HomeModel): PickItem =
        pickItem(coin, pick, m.settings.period, m.currency) { m.sparklines[SparkKey(coin.id, it)] }

    fun pickItem(
        coin: MarketCoin,
        pick: PickKind,
        period: ChartPeriod,
        currency: Currency,
        sparkline: (ChartPeriod) -> List<Double>?,
    ): PickItem {
        val code = currency.code.lowercase()
        val changePeriod = pickPeriod(pick, period)
        val change = coin.priceChanges[changePeriod]?.get(code)
        val primary = if (pick == PickKind.Volume) {
            cells.short(coin.volumes24h[code], currency)
        } else {
            cells.price(coin.prices[code], currency)
        }
        return PickItem(
            id = coin.id, symbol = coin.symbol, name = coin.name, imageUrl = coin.image, rank = coin.rank,
            primary = primary, change = cells.percent(change) ?: GAP, trend = cells.trend(change),
            sparkline = sparkline(changePeriod),
        )
    }

    private fun listState(m: HomeModel): ListState = when (m.tab) {
        Tab.Wallet -> walletList(m)
        else -> entriesList(m)
    }

    private fun entriesList(m: HomeModel): ListState {
        val list = m.list
        if (list.key?.isSameSourceAs(m.expectedListKey()) != true) return ListState()
        val query = m.appliedQuery
        val rows = m.shownEntries().map { row(it, m) }
        val isCoins = m.tab == Tab.Coins
        val loaded = list.page * m.settings.pageSize
        return ListState(
            rows = rows,
            status = list.status,
            totalCount = if (isCoins) list.totalCount else rows.size,
            hasMore = isCoins && loaded < list.totalCount,
            nextPortion = if (isCoins) minOf(m.settings.pageSize, maxOf(list.totalCount - loaded, 0)) else 0,
            isLoadingMore = list.isLoadingMore,
            emptyReason = emptyReason(m, rows.isEmpty() && list.status == LoadStatus.Content, query),
        )
    }

    private fun emptyReason(m: HomeModel, isEmpty: Boolean, query: String): EmptyReason? = when {
        !isEmpty -> null
        query.isNotBlank() -> EmptyReason.NothingFound
        m.tab == Tab.Watchlist -> EmptyReason.NoFavorites
        else -> null
    }

    private fun row(entry: MarketEntry, m: HomeModel, holding: HoldingCell? = null): MarketRow {
        val ctx = CellContext(m.currency, m.settings.period, m.lazy, clock.now())
        val cellMap = if (entry.coin == null) {
            m.settings.metrics.associateWith { MetricCell(GAP) }
        } else {
            cells.cells(entry, m.settings.metrics, ctx)
        }
        return MarketRow(
            id = entry.id, symbol = entry.symbol, name = entry.name, imageUrl = entry.imageUrl, rank = entry.rank,
            isFavorite = entry.id in m.favorites, canOpen = entry.canOpen, cells = cellMap,
            sparkline = if (m.showsSparklines()) m.sparklines[SparkKey(entry.id, m.rowPeriod)] else null,
            holding = holding,
        )
    }

    private fun walletList(m: HomeModel): ListState {
        val h = m.holdings
        if (h == null || h.isLoading) return ListState(status = LoadStatus.Loading)
        val shown = h.walletRows(m)
        val entries = m.list.entries.associateBy { it.id }
        val rows = shown.map { holding ->
            val entry = entries[holding.coinUid] ?: holding.toEntry()
            row(entry.copy(canOpen = !holding.isCustom), m, holdingCell(h, holding, m.holdingsCurrency))
        }
        val reason = when {
            !h.hasAccount -> EmptyReason.NoWalletAccount
            h.items.isEmpty() -> EmptyReason.NoWalletCoins
            rows.isEmpty() -> EmptyReason.NothingFound
            else -> null
        }
        return ListState(
            rows = rows,
            status = if (m.list.status == LoadStatus.Error) LoadStatus.Error else LoadStatus.Content,
            totalCount = rows.size,
            emptyReason = reason,
        )
    }

    private fun MarketHoldings.walletRows(m: HomeModel): List<MarketHolding> =
        items.filter { it.matches(m.appliedQuery) }.byValue()

    private fun MarketHolding.matches(query: String) =
        query.isBlank() || symbol.contains(query.trim(), true) || name.contains(query.trim(), true)

    private fun MarketHolding.toEntry() = MarketEntry(coinUid, symbol, name, imageUrl, null, null, !isCustom)

    fun holdingCell(h: MarketHoldings, holding: MarketHolding, currency: Currency): HoldingCell {
        if (holding.isHidden) return HoldingCell(true, null, null, null, holding.isPartlyExcluded)
        val value = holding.value?.takeIf { holding.hasRate() }
        return HoldingCell(
            isHidden = false,
            value = cells.price(value, currency),
            amount = formatter.formatCoinFull(holding.amount, holding.symbol, AMOUNT_DECIMALS),
            share = h.sharePercent(holding),
            isPartlyExcluded = holding.isPartlyExcluded,
        )
    }

    private fun walletSummary(m: HomeModel): WalletSummary? {
        val h = m.holdings?.takeUnless { it.isLoading || it.items.isEmpty() } ?: return null
        val changes = m.list.entries.mapNotNull { e ->
            e.change(m.settings.period, m.currencyCode)?.let { e.id to it }
        }.toMap()
        val subtotal = h.subtotal(h.walletRows(m)).takeIf { m.appliedQuery.isNotBlank() }
        return cells.summary(h, m.holdingsCurrency, changes)
            .copy(subtotal = subtotal?.let { cells.price(it, m.holdingsCurrency) })
    }
}

/** [changePercents] maps a coin uid to its price change over the period. */
internal fun MarketCellFactory.summary(
    holdings: MarketHoldings,
    currency: Currency,
    changePercents: Map<String, BigDecimal>,
): WalletSummary {
    val change = holdings.change(changePercents)?.percent
    return WalletSummary(
        total = holdings.total()?.let { price(it, currency) },
        change = percent(change),
        changeTrend = trend(change),
        subtotal = null,
    )
}

/** The volume pick always speaks about the last day. */
internal fun pickPeriod(pick: PickKind, period: ChartPeriod) =
    if (pick == PickKind.Volume) ChartPeriod.DAY else period

/** The entries of the list in the order shown; the watchlist is sorted and searched locally. */
internal fun HomeModel.shownEntries(): List<MarketEntry> {
    if (tab == Tab.Coins) return list.entries
    val favourites = list.entries.filter { it.id in favorites }
    return favourites.sortedBy(settings.coinsSorting, settings.period, currencyCode).matching(appliedQuery)
}

/** Before the screen reports its rows: the first ones shown, none when nothing is shown. */
internal fun HomeModel.firstRowIds(): List<String> = shownEntries().take(FIRST_ROWS_WITHOUT_REPORT).map { it.id }
