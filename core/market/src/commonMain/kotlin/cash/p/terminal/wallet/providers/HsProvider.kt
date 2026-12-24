package cash.p.terminal.wallet.providers

import cash.p.terminal.network.pirate.domain.enity.PriceChangeCoinInfo
import cash.p.terminal.network.pirate.domain.repository.PiratePlaceRepository
import cash.p.terminal.wallet.models.CoinPrice
import cash.p.terminal.wallet.models.MarketInfoRaw
import cash.p.terminal.wallet.models.MarketTicker
import cash.p.terminal.wallet.models.RankMultiValue
import io.reactivex.Single
import kotlinx.coroutines.rx2.await
import kotlinx.coroutines.withTimeout
import org.koin.java.KoinJavaComponent.inject
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Headers
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query
import java.math.BigDecimal

class HsProvider(baseUrl: String, apiKey: String) {

    private val piratePlaceRepository: PiratePlaceRepository by inject(PiratePlaceRepository::class.java)
    private val retrofitUtils: RetrofitUtils by inject(RetrofitUtils::class.java)

    // TODO Remove old base URL https://api-dev.blocksdecoded.com/v1 and switch it to new servers
    private val service by lazy {
        retrofitUtils.build("${baseUrl}/v1/", mapOf("apikey" to apiKey))
            .create(MarketService::class.java)
    }

    fun marketInfosSingle(
        top: Int,
        currencyCode: String,
        defi: Boolean,
    ): Single<List<MarketInfoRaw>> {
        return service.getMarketInfos(
            top = top,
            currencyCode = currencyCode,
            defi = defi
        )
    }

    fun marketInfosSingle(
        coinGeckoUid: Collection<String>,
        currencyCode: String,
    ): Single<List<MarketInfoRaw>> {
        return service.getMarketInfos(
            uids = coinGeckoUid.joinToString(","),
            currencyCode = currencyCode
        )
    }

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
                service.getHistoricalCoinPrice(coinGeckoUid, currencyCode, timestamp).await()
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
            service.getMarketTickers(coinGeckoUid, currencyCode).await()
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

    fun rankMultiValueSingle(
        type: String,
        currencyCode: String
    ): Single<List<RankMultiValue>> {
        return service.getRankMultiValue(type, currencyCode)
    }

    fun sendStats(statsJson: String, appVersion: String, appId: String?): Single<Unit> {
        return service.sendStats(
            appPlatform = "android",
            appVersion = appVersion,
            appId = appId,
            stats = statsJson
        )
    }

    internal interface MarketService {
        @GET("coins")
        fun getMarketInfos(
            @Query("limit") top: Int,
            @Query("currency") currencyCode: String,
            @Query("defi") defi: Boolean,
            @Query("order_by_rank") orderByRank: Boolean = true,
            @Query("fields") fields: String = marketInfoFields,
        ): Single<List<MarketInfoRaw>>

        @GET("coins")
        fun getMarketInfos(
            @Query("uids") uids: String,
            @Query("currency") currencyCode: String,
            @Query("fields") fields: String = marketInfoFields,
        ): Single<List<MarketInfoRaw>>

        @GET("coins/{coinUid}/price_history")
        fun getHistoricalCoinPrice(
            @Path("coinUid") coinUid: String,
            @Query("currency") currencyCode: String,
            @Query("timestamp") timestamp: Long,
        ): Single<HistoricalCoinPriceResponse>

        @GET("analytics/ranks")
        fun getRankMultiValue(
            @Query("type") type: String,
            @Query("currency") currencyCode: String,
        ): Single<List<RankMultiValue>>

        @GET("exchanges/tickers/{coinUid}")
        fun getMarketTickers(
            @Path("coinUid") coinGeckoUid: String,
            @Query("currency") currencyCode: String,
        ): Single<List<MarketTicker>>

        @POST("stats")
        @Headers("Content-Type: application/json")
        fun sendStats(
            @Header("app_platform") appPlatform: String,
            @Header("app_version") appVersion: String,
            @Header("app_id") appId: String?,
            @Body stats: String,
        ): Single<Unit>

        companion object {
            private const val marketInfoFields =
                "name,code,price,price_change_1d,price_change_24h,price_change_7d,price_change_30d," +
                        "market_cap,total_volume"
        }
    }

}

data class HistoricalCoinPriceResponse(
    val timestamp: Long,
    val price: BigDecimal,
)
