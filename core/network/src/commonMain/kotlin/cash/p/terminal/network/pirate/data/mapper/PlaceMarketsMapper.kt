package cash.p.terminal.network.pirate.data.mapper

import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.network.pirate.data.entity.ChangesDto
import cash.p.terminal.network.pirate.data.entity.LinksDto
import cash.p.terminal.network.pirate.data.entity.MarketTickerDto
import cash.p.terminal.network.pirate.data.entity.PiratePlaceCoinDto
import cash.p.terminal.network.pirate.data.entity.PlaceCoinDto
import cash.p.terminal.network.pirate.data.entity.PlaceConverterItemDto
import cash.p.terminal.network.pirate.data.entity.PlaceCurrencyDto
import cash.p.terminal.network.pirate.domain.market.CoinCard
import cash.p.terminal.network.pirate.domain.market.CoinLinks
import cash.p.terminal.network.pirate.domain.market.CoinNetwork
import cash.p.terminal.network.pirate.domain.market.CoinTicker
import cash.p.terminal.network.pirate.domain.market.ConverterQuote
import cash.p.terminal.network.pirate.domain.market.CurrencyInfo
import cash.p.terminal.network.pirate.domain.market.MarketCoin
import cash.p.terminal.network.pirate.domain.market.PricePoint
import cash.p.terminal.network.pirate.domain.market.RankPoint
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import java.math.BigDecimal
import kotlin.time.Instant

/** Unlike [PiratePlaceMapper] keeps gaps as `null`/absent; a price or a market cap that is not positive is a gap. */
internal class PlaceMarketsMapper {

    // The server writes most tickers in lower case.
    fun mapCoin(dto: PlaceCoinDto) = MarketCoin(
        id = dto.id,
        name = dto.name,
        symbol = dto.symbol.uppercase(),
        image = dto.image,
        rank = dto.rank.toRank(),
        prices = dto.price.positive(),
        marketCaps = dto.marketCap.positive(),
        volumes24h = dto.volume24h.orEmpty(),
        priceChanges = priceChanges(
            dto.pricePercentage1h, dto.pricePercentage24h, dto.pricePercentage7d,
            dto.pricePercentage30d, dto.pricePercentage1y, dto.pricePercentageMax
        ),
        isActive = dto.isActive,
        isCurrency = dto.isCurrency,
        isRealCurrency = dto.isRealCurrency,
    )

    fun mapCard(dto: PiratePlaceCoinDto) = CoinCard(
        id = dto.id,
        name = dto.name,
        symbol = dto.symbol.uppercase(),
        image = dto.image,
        rank = dto.rank.toRank(),
        circulatingSupply = dto.circulatingSupply,
        totalSupply = dto.totalSupply,
        maxSupply = dto.maxSupply?.toBigDecimal(),
        prices = dto.price.positive(),
        marketCaps = dto.marketCap.positive(),
        fullyDilutedValuations = dto.fullyDilutedValuation.positive(),
        priceChanges = dto.changes.priceChanges(),
        marketCapChange24h = dto.changes?.marketCap?.value24h.orEmpty(),
        ath = dto.ath.orEmpty(),
        athPercentages = dto.athPercentage.orEmpty(),
        athDates = dto.athDate.toEpochMillis(),
        atl = dto.atl.orEmpty(),
        atlPercentages = dto.atlPercentage.orEmpty(),
        atlDates = dto.atlDate.toEpochMillis(),
        high24h = dto.high24h.orEmpty(),
        low24h = dto.low24h.orEmpty(),
        categories = dto.categories.orEmpty().map { it.name },
        description = dto.description.orEmpty(),
        links = mapLinks(dto.links),
        networks = dto.platforms.orEmpty().map { (id, platform) ->
            CoinNetwork(id, platform.name, platform.symbol, platform.contract, platform.decimals, platform.imageUrl)
        },
        prevNeighborId = dto.neighbors?.prevId,
        nextNeighborId = dto.neighbors?.nextId,
        isActive = dto.isActive,
        isCurrency = dto.isCurrency,
        isRealCurrency = dto.isRealCurrency,
    )

    fun mapTicker(dto: MarketTickerDto) = CoinTicker(
        fromSymbol = dto.fromSymbol,
        targetSymbol = dto.targetSymbol,
        targetId = dto.targetId,
        market = dto.market,
        marketUrl = dto.marketUrl,
        tradeUrl = dto.tradeUrl,
        price = dto.price,
        priceUsd = dto.priceUsd,
        volume = dto.volume,
        volumeUsd = dto.volumeUsd,
        volumePercent = dto.volumePercent,
        trustScore = dto.trustScore,
    )

    fun mapCurrency(dto: PlaceCurrencyDto) = CurrencyInfo(
        id = dto.id,
        name = dto.name,
        symbol = dto.symbol,
        designation = dto.designation,
        isRealCurrency = dto.isRealCurrency,
        isPopular = dto.isPopular,
        image = dto.image,
        country = dto.country,
    )

    fun mapQuote(dto: PlaceConverterItemDto) = ConverterQuote(
        id = dto.id,
        prices = dto.price.positive(),
        updatedAtMs = dto.updatedAt?.toEpochMillisOrNull(),
        serverTimeMs = dto.serverTime?.toEpochMillisOrNull(),
    )

    fun mapPricePoints(raw: List<List<JsonElement>>?): List<PricePoint> = raw.orEmpty().mapNotNull { point ->
        val time = point.getOrNull(0)?.finiteDouble()
        val value = point.getOrNull(1)?.finiteDouble()
        if (time == null || value == null) null else PricePoint(time.toLong(), value)
    }

    fun mapRankPoints(raw: List<List<JsonElement>>?): List<RankPoint> = raw.orEmpty().mapNotNull { point ->
        val time = point.getOrNull(0)?.finiteDouble()
        val rank = point.getOrNull(1)?.finiteDouble()
        if (time == null || rank == null) null else RankPoint(time.toLong(), rank.toInt().takeIf { it > 0 })
    }

    private fun mapLinks(dto: LinksDto?) = CoinLinks(
        homepage = dto?.homepage.orEmpty(),
        blockchainSite = dto?.blockchainSite.orEmpty(),
        officialForum = dto?.officialForumUrl.orEmpty(),
        chat = dto?.chatUrl.orEmpty(),
        announcement = dto?.announcementUrl.orEmpty(),
        github = dto?.reposUrl?.github.orEmpty(),
        bitbucket = dto?.reposUrl?.bitbucket.orEmpty(),
        twitterScreenName = dto?.twitterScreenName,
        facebookUsername = dto?.facebookUsername,
        bitcointalkIdentifier = dto?.bitcointalkIdentifier,
        telegramChannelIdentifier = dto?.telegramChannelIdentifier,
        subredditUrl = dto?.subredditUrl,
    )

    private fun ChangesDto?.priceChanges(): Map<ChartPeriod, Map<String, BigDecimal>> {
        val price = this?.price
        return priceChanges(
            price?.percentage1h, price?.percentage24h, price?.percentage7d,
            price?.percentage30d, price?.percentage1y, price?.percentageMax
        )
    }

    private fun priceChanges(
        hour: Map<String, BigDecimal>?,
        day: Map<String, BigDecimal>?,
        week: Map<String, BigDecimal>?,
        month: Map<String, BigDecimal>?,
        year: Map<String, BigDecimal>?,
        max: Map<String, BigDecimal>?,
    ) = mapOf(
        ChartPeriod.HOUR to hour, ChartPeriod.DAY to day, ChartPeriod.WEEK to week,
        ChartPeriod.MONTH to month, ChartPeriod.YEAR to year, ChartPeriod.MAX to max,
    ).mapNotNull { (period, values) -> values?.let { period to it } }.toMap()

    private fun Int?.toRank() = this?.takeIf { it > 0 }

    private fun Map<String, BigDecimal>?.positive() =
        orEmpty().filterValues { it.signum() > 0 }

    private fun Map<String, String>?.toEpochMillis() =
        orEmpty().mapNotNull { (currency, date) -> date.toEpochMillisOrNull()?.let { currency to it } }.toMap()

    private fun String.toEpochMillisOrNull() = try {
        Instant.parse(this).toEpochMilliseconds()
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun JsonElement.finiteDouble() =
        (this as? JsonPrimitive)?.takeUnless { it is JsonNull }?.doubleOrNull?.takeIf { it.isFinite() }
}
