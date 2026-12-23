package cash.p.terminal.wallet

import cash.p.terminal.network.pirate.domain.repository.CoinsListRepository
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.entities.FullCoin
import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.managers.CoinHistoricalPriceManager
import cash.p.terminal.wallet.managers.CoinPriceManager
import cash.p.terminal.wallet.managers.CoinPriceSyncManager
import cash.p.terminal.wallet.managers.VirtualCoinMapper
import cash.p.terminal.wallet.models.CoinPrice
import cash.p.terminal.wallet.models.MarketInfo
import cash.p.terminal.wallet.models.MarketTicker
import cash.p.terminal.wallet.models.RankMultiValue
import cash.p.terminal.wallet.providers.CoinPriceSchedulerFactory
import cash.p.terminal.wallet.providers.HsProvider
import cash.p.terminal.wallet.storage.CoinHistoricalPriceStorage
import cash.p.terminal.wallet.storage.CoinPriceStorage
import cash.p.terminal.wallet.storage.CoinStorage
import cash.p.terminal.wallet.storage.MarketDatabase
import cash.p.terminal.wallet.syncers.CoinSyncer
import cash.p.terminal.wallet.syncers.CoinsListMapper
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.DefaultDispatcherProvider
import io.horizontalsystems.core.entities.Blockchain
import io.horizontalsystems.core.entities.BlockchainType
import io.reactivex.Observable
import kotlinx.coroutines.CancellationException
import io.reactivex.Single
import cash.p.terminal.wallet.managers.CoinManager
import org.koin.java.KoinJavaComponent.get
import java.math.BigDecimal

class MarketKit(
    private val coinManager: CoinManager,
    private val coinSyncer: CoinSyncer,
    private val coinPriceManager: CoinPriceManager,
    private val coinHistoricalPriceManager: CoinHistoricalPriceManager,
    private val coinPriceSyncManager: CoinPriceSyncManager,
    private val hsProvider: HsProvider,
) {
    private val logger = Logger.withTag("MarketKit")

    // Coins
    suspend fun fullCoins(filter: String, limit: Int = 20): List<FullCoin> {
        return coinManager.fullCoins(filter, limit)
    }

    fun fullCoins(coinUids: List<String>): List<FullCoin> {
        return coinManager.fullCoins(coinUids)
    }

    fun coin(coinUid: String): Coin? = coinManager.coin(coinUid)

    fun allCoins(): List<Coin> = coinManager.allCoins()

    fun token(query: TokenQuery): Token? =
        coinManager.token(query)

    fun tokens(queries: List<TokenQuery>): List<Token> =
        coinManager.tokens(queries)

    fun tokens(reference: String): List<Token> =
        coinManager.tokens(reference)

    fun tokens(blockchainType: BlockchainType, filter: String, limit: Int = 20): List<Token> =
        coinManager.tokens(blockchainType, filter, limit)

    fun blockchains(uids: List<String>): List<Blockchain> =
        coinManager.blockchains(uids)

    fun allBlockchains(): List<Blockchain> =
        coinManager.allBlockchains()

    fun blockchain(uid: String): Blockchain? =
        coinManager.blockchain(uid)

    fun marketInfosSingle(
        top: Int,
        currencyCode: String,
        defi: Boolean,
    ): Single<List<MarketInfo>> {
        return hsProvider.marketInfosSingle(top, currencyCode, defi).map {
            coinManager.getMarketInfos(it)
        }
    }

    fun marketInfosSingle(
        coinUids: List<String>,
        currencyCode: String,
    ): Single<List<MarketInfo>> {
        return hsProvider.marketInfosSingle(coinUids, currencyCode).map {
            coinManager.getMarketInfos(it)
        }
    }

    suspend fun sync(forceUpdate: Boolean) {
        // CoinSyncer's own failure write can fail too (e.g. disk full); nothing may escape into the app-wide collector.
        try {
            coinSyncer.sync(forceUpdate)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.e(e) { "sync() error" }
        }
    }

    // Coin Prices

    fun refreshCoinPrices(currencyCode: String) {
        coinPriceSyncManager.refresh(currencyCode)
    }

    fun coinPrice(coinUid: String, currencyCode: String): CoinPrice? {
        return coinPriceManager.coinPrice(coinUid, currencyCode)
    }

    fun coinPriceMap(coinUids: List<String>, currencyCode: String): Map<String, CoinPrice> {
        return coinPriceManager.coinPriceMap(coinUids, currencyCode)
    }

    fun coinPriceObservable(
        tag: String,
        coinUid: String,
        currencyCode: String
    ): Observable<CoinPrice> {
        return coinPriceSyncManager.coinPriceObservable(tag, coinUid, currencyCode)
    }

    fun coinPriceMapObservable(
        tag: String,
        coinUids: List<String>,
        currencyCode: String
    ): Observable<Map<String, CoinPrice>> {
        return coinPriceSyncManager.coinPriceMapObservable(tag, coinUids, currencyCode)
    }

    // Coin Historical Price

    suspend fun coinHistoricalPriceSingle(
        coinUid: String,
        currencyCode: String,
        timestamp: Long
    ): BigDecimal {
        return coinHistoricalPriceManager.coinHistoricalPriceSingle(
            coinUid,
            currencyCode,
            timestamp
        )
    }

    fun coinHistoricalPrice(coinUid: String, currencyCode: String, timestamp: Long): BigDecimal? =
        coinHistoricalPriceManager.coinHistoricalPrice(coinUid, currencyCode, timestamp)

    // Market Tickers

    suspend fun marketTickersSingle(coinUid: String, currencyCode: String): List<MarketTicker> =
        hsProvider.marketTickers(coinUid, currencyCode)

    // Pro Data

    fun cexVolumeRanksSingle(
        currencyCode: String
    ): Single<List<RankMultiValue>> {
        return hsProvider.rankMultiValueSingle("cex_volume", currencyCode)
    }

    //Misc

    fun syncInfo(): SyncInfo {
        return coinSyncer.syncInfo()
    }

    //Stats

    fun sendStats(statsJson: String, appVersion: String, appId: String?): Single<Unit> {
        return hsProvider.sendStats(statsJson, appVersion, appId)
    }

    companion object {
        fun getInstance(config: MarketApiConfig): MarketKit {
            val marketDatabase: MarketDatabase = get(MarketDatabase::class.java)
            val hsProvider = HsProvider(config.baseUrl, config.apiKey)
            val coinStorage = CoinStorage(marketDatabase)
            val coinManager = CoinManager(coinStorage)
            val virtualCoinMapper: VirtualCoinMapper = get(VirtualCoinMapper::class.java)
            val coinsListRepository: CoinsListRepository = get(CoinsListRepository::class.java)
            val coinSyncer = CoinSyncer(
                coinsListRepository,
                coinStorage,
                marketDatabase.syncerStateDao(),
                virtualCoinMapper,
                CoinsListMapper(),
                DefaultDispatcherProvider(),
            )
            val coinPriceManager = CoinPriceManager(CoinPriceStorage(marketDatabase))
            val coinHistoricalPriceManager = CoinHistoricalPriceManager(
                CoinHistoricalPriceStorage(marketDatabase),
                hsProvider,
            )
            val coinPriceSchedulerFactory = CoinPriceSchedulerFactory(coinPriceManager, hsProvider)
            val coinPriceSyncManager = CoinPriceSyncManager(coinPriceSchedulerFactory)
            coinPriceManager.listener = coinPriceSyncManager

            return MarketKit(
                coinManager,
                coinSyncer,
                coinPriceManager,
                coinHistoricalPriceManager,
                coinPriceSyncManager,
                hsProvider,
            )
        }
    }
}

//Errors

sealed class ProviderError : Exception() {
    class ReturnedTimestampIsVeryInaccurate : ProviderError()
}

data class SyncInfo(
    val listTimestamp: String?,
    val listDownloadedAt: Long?,
    val ranksDownloadedAt: Long?,
    val coinsCount: Int?,
    val blockchainsCount: Int?,
    val tokensCount: Int?,
    val serverAvailable: Boolean?
)
