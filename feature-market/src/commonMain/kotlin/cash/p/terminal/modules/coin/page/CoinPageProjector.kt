package cash.p.terminal.modules.coin.page

import cash.p.terminal.modules.coin.TokenWalletActions
import cash.p.terminal.modules.market.converter.ConverterUnit
import cash.p.terminal.modules.market.converter.amountDecimals
import cash.p.terminal.modules.market.home.GAP
import cash.p.terminal.modules.market.home.MarketCellFactory
import cash.p.terminal.modules.market.home.MarketEntry
import cash.p.terminal.modules.market.home.MarketHomeProjector
import cash.p.terminal.modules.market.home.toBigDecimalOrGap
import cash.p.terminal.network.data.entity.ChartPeriod
import io.horizontalsystems.core.IAppNumberFormatter
import io.horizontalsystems.core.ILanguageManager
import io.horizontalsystems.core.entities.Currency
import java.math.BigDecimal
import java.math.RoundingMode

internal const val RATE_DECIMALS = 18
internal const val SATOSHI_DECIMALS = 8
private const val BITCOIN = "bitcoin"
internal val HUNDRED = BigDecimal(100)
private val MILLION = BigDecimal(1_000_000)

internal class CoinPageProjector(
    private val formatter: IAppNumberFormatter,
    private val languageManager: ILanguageManager,
    private val walletActions: TokenWalletActions,
) {
    private val cells = MarketCellFactory(formatter)
    private val holdingCells = MarketHomeProjector(cells, formatter)
    private val charts = CoinChartProjector()
    private val analytics = CoinAnalyticsProjector(cells, formatter)
    private val markets = CoinMarketsProjector(cells, formatter)

    fun project(m: CoinPageModel): CoinPageState {
        val card = m.coin(m.key.coinA).card?.getOrNull()
        val entry = m.coin(m.key.coinA).merged
        return CoinPageState(
            key = m.key,
            currencyCode = m.currency.code,
            // The title stays empty until the coin is known: its uid is no name for the user.
            coin = header(m, m.key.coinA, m.symbolOrNull(m.key.coinA).orEmpty()),
            bitcoinPrice = entry?.inBitcoin()?.let(::bitcoinPrice),
            previousCoinId = card?.prevNeighborId,
            nextCoinId = card?.nextNeighborId,
            chart = charts.project(m),
            changes = ChartPeriod.entries.map { changeRow(m, it) },
            comparison = comparison(m),
            holding = holding(m),
            facts = MarketFacts(
                rank = entry?.rank,
                marketCap = cells.short(entry?.marketCap(m.code), m.currency),
                volume24h = cells.short(entry?.volume(m.code), m.currency),
            ),
            analytics = if (m.key.tab == CoinPageTab.Analytics) analytics.project(m) else null,
            markets = if (m.key.tab == CoinPageTab.Markets) markets.project(m) else null,
            networks = networks(m),
            about = about(m, entry),
            shareUrl = shareUrl(m.key),
        )
    }

    /** Text of a chart value; a ratio is told in coins B. */
    fun chartText(m: CoinPageModel, kind: ChartLineKind, value: Double): String = when (kind) {
        ChartLineKind.PriceA, ChartLineKind.PriceB -> cells.price(value.toBigDecimalOrGap(), m.currency)
        ChartLineKind.RankA, ChartLineKind.RankB -> "#${value.toInt()}"
        ChartLineKind.Ratio -> rate(value)
    }

    fun priceText(m: CoinPageModel, value: BigDecimal): String = cells.price(value, m.currency)

    fun amountText(value: BigDecimal, unit: ConverterUnit): String =
        formatter.format(value, 0, value.amountDecimals(unit))

    private fun rate(value: Double?) =
        value?.toBigDecimalOrGap()?.let { formatter.formatCoinFull(it, null, RATE_DECIMALS) } ?: GAP

    private fun header(m: CoinPageModel, id: String, symbol: String): CoinHeader {
        val entry = m.coin(id).merged
        return CoinHeader(
            id = id,
            status = m.coin(id).status,
            symbol = symbol,
            name = entry?.name,
            imageUrl = entry?.imageUrl,
            rank = entry?.rank,
            price = cells.price(entry?.price(m.code), m.currency),
            change = cells.change(entry?.change(m.key.headerPeriod, m.code)),
            isFavorite = id in m.favorites,
        )
    }

    private fun MarketEntry.inBitcoin() = if (id == BITCOIN) BigDecimal.ONE else price("btc")

    private fun bitcoinPrice(price: BigDecimal): BitcoinPrice {
        val satoshi = price.movePointRight(SATOSHI_DECIMALS)
        return BitcoinPrice(
            btc = formatter.formatCoinFull(price, "BTC", RATE_DECIMALS),
            satoshi = if (satoshi >= MILLION) {
                formatter.formatCoinShort(satoshi, null, 0)
            } else {
                formatter.formatCoinFull(satoshi, null, SATOSHI_DECIMALS)
            },
        )
    }

    private fun changeRow(m: CoinPageModel, period: ChartPeriod): ChangeRow {
        val coinB = m.key.coinB?.takeIf { m.key.isComparing }
        return ChangeRow(
            period = period,
            coinA = cells.change(m.coin(m.key.coinA).merged?.change(period, m.code)),
            coinB = coinB?.let { cells.change(m.coin(it).merged?.change(period, m.code)) },
            ratio = coinB?.let { ratioChange(m, period) },
            canSelect = m.key.canSelect(period),
        )
    }

    private fun ratioChange(m: CoinPageModel, period: ChartPeriod): ChangeCell =
        cells.change(charts.comparison(m, period)?.changePercent()?.toBigDecimalOrGap())

    private fun comparison(m: CoinPageModel): ComparisonState? {
        val coinB = m.key.coinB?.takeIf { m.key.isComparing } ?: return null
        val last = charts.comparison(m, m.key.period)?.ratio?.lastOrNull()
        return ComparisonState(
            coinB = header(m, coinB, m.symbol(coinB)),
            rate = rate(last?.ratio),
            change = ratioChange(m, m.key.period),
        )
    }

    private fun holding(m: CoinPageModel) = m.holdings?.let { holdings ->
        holdings.items.firstOrNull { it.coinUid == m.key.coinA && !it.isCustom }
            ?.let { holdingCells.holdingCell(holdings, it, m.holdingsCurrency) }
    }

    private fun networks(m: CoinPageModel): List<NetworkRow> {
        val holding = m.holdings?.items?.firstOrNull { it.coinUid == m.key.coinA }
        val canChangeWallets = walletActions.canChangeWallets()
        return m.networks().map { item ->
            val wallets = holding?.wallets.orEmpty().filter { it.wallet.token in item.tokens }
            NetworkRow(
                id = item.id,
                name = item.name,
                imageUrl = item.imageUrl,
                contract = item.contract,
                explorerUrl = item.explorerUrl,
                walletState = networkWalletState(
                    wallets = wallets,
                    isAddable = walletActions.addable(item.tokens) != null,
                    isLoading = m.holdings?.isLoading != false,
                    isHidden = holding?.isHidden == true,
                    canChangeWallets = canChangeWallets,
                ),
                wallet = wallets.firstOrNull()?.wallet,
            )
        }
    }

    private fun about(m: CoinPageModel, entry: MarketEntry?): CoinAbout {
        val card = m.coin(m.key.coinA).card?.getOrNull()
        return CoinAbout(
            description = card?.plainDescription(languageManager.currentLanguage),
            categories = card?.categories.orEmpty(),
            faq = CoinFaq(
                topMarket = markets.topMarket(m),
                dayPrice = entry?.let { dayPrice(it, m.code, m.currency) },
                circulatingSupply = card?.circulatingSupply?.takeIf { it.signum() > 0 }
                    ?.let { formatter.formatCoinShort(it, card.symbol.uppercase(), SATOSHI_DECIMALS) },
            ),
            links = card?.links?.groups().orEmpty(),
            apiId = m.key.coinA,
        )
    }

    /** The price a day ago follows from the current one and its change. */
    private fun dayPrice(entry: MarketEntry, code: String, currency: Currency): DayPriceAnswer? {
        val price = entry.price(code) ?: return null
        val change = entry.change(ChartPeriod.DAY, code) ?: return null
        val ratio = (change + HUNDRED).takeIf { it.signum() > 0 } ?: return null
        val before = price.multiply(HUNDRED).divide(ratio, RATE_DECIMALS, RoundingMode.HALF_UP)
        return DayPriceAnswer(cells.price(before, currency), cells.price(price, currency), cells.percent(change) ?: GAP)
    }

    private fun shareUrl(key: CoinPageKey): String {
        val language = if (languageManager.currentLanguage == "ru") "ru" else "en"
        val pair = key.coinB?.takeIf { key.isComparing }?.let { "?compare=$it" }.orEmpty()
        return "https://p.cash/$language/coins/${key.coinA}$pair"
    }
}

internal fun MarketCellFactory.change(percent: BigDecimal?) = ChangeCell(percent(percent) ?: GAP, trend(percent))

internal fun CoinPageModel.networks(): List<CoinNetworkItem> =
    coinNetworks(coin(key.coinA).card?.getOrNull(), tokens[key.coinA].orEmpty())
