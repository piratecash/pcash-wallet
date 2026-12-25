package cash.p.terminal.network.pirate.domain.market

import cash.p.terminal.network.data.entity.ChartPeriod
import java.math.BigDecimal

/** Maps hold only usable values: an absent currency is a gap, never zero. */
data class MarketCoin(
    val id: String,
    val name: String,
    val symbol: String,
    val image: String?,
    val rank: Int?,
    val prices: Map<String, BigDecimal>,
    val marketCaps: Map<String, BigDecimal>,
    val volumes24h: Map<String, BigDecimal>,
    val priceChanges: Map<ChartPeriod, Map<String, BigDecimal>>,
    val isActive: Boolean,
    val isCurrency: Boolean,
    val isRealCurrency: Boolean,
)

data class CoinsPage(val coins: List<MarketCoin>, val totalCount: Int)

data class CoinCard(
    val id: String,
    val name: String,
    val symbol: String,
    val image: String?,
    val rank: Int?,
    val circulatingSupply: BigDecimal?,
    val totalSupply: BigDecimal?,
    val maxSupply: BigDecimal?,
    val prices: Map<String, BigDecimal>,
    val marketCaps: Map<String, BigDecimal>,
    val fullyDilutedValuations: Map<String, BigDecimal>,
    val priceChanges: Map<ChartPeriod, Map<String, BigDecimal>>,
    val marketCapChange24h: Map<String, BigDecimal>,
    val ath: Map<String, BigDecimal>,
    val athPercentages: Map<String, BigDecimal>,
    val athDates: Map<String, Long>,
    val atl: Map<String, BigDecimal>,
    val atlPercentages: Map<String, BigDecimal>,
    val atlDates: Map<String, Long>,
    val high24h: Map<String, BigDecimal>,
    val low24h: Map<String, BigDecimal>,
    val categories: List<String>,
    val description: Map<String, String>,
    val links: CoinLinks,
    val networks: List<CoinNetwork>,
    val prevNeighborId: String?,
    val nextNeighborId: String?,
    val isActive: Boolean,
    val isCurrency: Boolean,
    val isRealCurrency: Boolean,
)

data class CoinLinks(
    val homepage: List<String>,
    val blockchainSite: List<String>,
    val officialForum: List<String>,
    val chat: List<String>,
    val announcement: List<String>,
    val github: List<String>,
    val bitbucket: List<String>,
    val twitterScreenName: String?,
    val facebookUsername: String?,
    val bitcointalkIdentifier: String?,
    val telegramChannelIdentifier: String?,
    val subredditUrl: String?,
)

data class CoinNetwork(
    val id: String,
    val name: String?,
    val symbol: String?,
    val contract: String?,
    val decimals: Int?,
    val imageUrl: String?,
)

data class CoinTicker(
    val fromSymbol: String?,
    val targetSymbol: String?,
    val targetId: String?,
    val market: String?,
    val marketUrl: String?,
    val tradeUrl: String?,
    val price: BigDecimal?,
    val priceUsd: BigDecimal?,
    val volume: BigDecimal?,
    val volumeUsd: BigDecimal?,
    val volumePercent: BigDecimal?,
    val trustScore: String?,
)

data class PricePoint(val timeMs: Long, val value: Double)

/** `rank == null` is a point the server wrote without a place (`-1`). */
data class RankPoint(val timeMs: Long, val rank: Int?)

data class CurrencyInfo(
    val id: String,
    val name: String,
    val symbol: String,
    val designation: String?,
    val isRealCurrency: Boolean,
    val isPopular: Boolean,
    val image: String?,
    val country: String?,
)

data class ConverterQuote(
    val id: String,
    val prices: Map<String, BigDecimal>,
    val updatedAtMs: Long?,
    val serverTimeMs: Long?,
)

enum class CoinsSortColumn(val value: String) {
    Rank("rank"),
    Name("name"),
    Price("price"),
    MarketCap("market_cap"),
    Volume24h("volume_24h"),
    PriceChange1h("price_change_hour"),
    PriceChange24h("price_change_day"),
    PriceChange7d("price_change_week"),
    PriceChange30d("price_change_month"),
    PriceChange1y("price_change_year"),
}

enum class SortDirection(val value: String) { Asc("asc"), Desc("desc") }

data class CoinsSort(val column: CoinsSortColumn, val direction: SortDirection)

data class CoinsQuery(
    val currency: String,
    val page: Int = 1,
    val perPage: Int = 100,
    val sort: CoinsSort? = null,
    val name: String? = null,
    val fromTop: Int? = null,
)

/** Server answered, but not with success: [statusCode] is the HTTP status. */
class PlaceRequestException(val statusCode: Int) : Exception("p.cash answered HTTP $statusCode")

class PlaceNotFoundException(val coinId: String) : Exception("Coin $coinId not found")
