package cash.p.terminal.wallet.providers

import cash.p.terminal.network.data.serializers.FlexibleNullableBigDecimalSerializer
import cash.p.terminal.network.pirate.domain.enity.PriceChangeCoinInfo
import cash.p.terminal.network.pirate.domain.repository.PiratePlaceRepository
import cash.p.terminal.wallet.di.MARKET_HTTP_CLIENT
import cash.p.terminal.wallet.models.CoinPrice
import cash.p.terminal.wallet.models.MarketTicker
import cash.p.terminal.wallet.models.RankMultiValue
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.Serializable
import org.koin.core.qualifier.named
import org.koin.java.KoinJavaComponent.inject
import java.math.BigDecimal

class HsProvider(private val baseUrl: String, private val apiKey: String) {

    private val piratePlaceRepository: PiratePlaceRepository by inject(PiratePlaceRepository::class.java)

    // TODO Remove old base URL https://api-dev.blocksdecoded.com/v1 and switch it to new servers
    private val httpClient: HttpClient by inject(HttpClient::class.java, named(MARKET_HTTP_CLIENT))

    suspend fun getCoinPrices(
        coinUids: List<String>,
        currencyCode: String
    ): List<CoinPrice> {
        return piratePlaceRepository.getCoinsPriceChange(
            coinUids.distinct(), currencyCode
        )?.map { priceInfo ->
            priceInfo.toCoinPrice(currencyCode, priceInfo.uid)
        }.orEmpty()
    }

    private fun PriceChangeCoinInfo.toCoinPrice(currencyCode: String, coinUid: String) =
        CoinPrice(
            coinUid = coinUid,
            currencyCode = currencyCode,
            value = price,
            diff1h = priceChange1h,
            diff24h = priceChange24h,
            diff7d = priceChange7d,
            diff30d = priceChange30d,
            diff1y = priceChange1y,
            diffAll = priceChangeMax,
            timestamp = lastUpdated
        )

    suspend fun historicalCoinPriceSingle(
        coinGeckoUid: String,
        currencyCode: String,
        timestamp: Long
    ): HistoricalCoinPriceResponse {
        return try {
            withTimeout(2000) {
                get("coins/$coinGeckoUid/price_history", currencyCode) { parameter("timestamp", timestamp) }
            }
        } catch (e: Exception) {
            val response = piratePlaceRepository.getCoinInfo(coinGeckoUid)
            val price = response.price[currencyCode.lowercase()]
                ?: throw Exception("Price not found")
            HistoricalCoinPriceResponse(
                price = price,
                timestamp = timestamp
            )
        }
    }

    suspend fun marketTickers(coinGeckoUid: String, currencyCode: String): List<MarketTicker> {
        return try {
            get("exchanges/tickers/$coinGeckoUid", currencyCode)
        } catch (e: Exception) {
            piratePlaceRepository.getMarketTickers(coinGeckoUid).map {
                MarketTicker(
                    base = it.fromSymbol,
                    target = "USD",
                    marketName = it.market,
                    marketImageUrl = null,
                    volume = it.volume,
                    fiatVolume = it.volumeUsd,
                    tradeUrl = it.tradeUrl,
                    verified = false
                )
            }
        }
    }

    suspend fun rankMultiValues(type: String, currencyCode: String): List<RankMultiValue> =
        get("analytics/ranks", currencyCode) { parameter("type", type) }

    private suspend inline fun <reified T> get(
        path: String,
        currencyCode: String,
        block: HttpRequestBuilder.() -> Unit = {},
    ): T = httpClient.get("$baseUrl/v1/$path") {
        header("apikey", apiKey)
        parameter("currency", currencyCode)
        block()
    }.body()
}

/** An answer without a time or a price is not a failed request: it must not be replaced with the current price. */
@Serializable
data class HistoricalCoinPriceResponse(
    val timestamp: Long = 0,
    @Serializable(with = FlexibleNullableBigDecimalSerializer::class)
    val price: BigDecimal? = null,
)
