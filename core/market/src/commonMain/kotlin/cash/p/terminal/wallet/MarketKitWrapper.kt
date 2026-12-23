package cash.p.terminal.wallet

import cash.p.terminal.wallet.entities.TokenQuery
import cash.p.terminal.wallet.entities.TokenType
import cash.p.terminal.wallet.entities.Coin
import cash.p.terminal.wallet.managers.VirtualCoinMapper
import cash.p.terminal.wallet.models.CoinPrice
import cash.p.terminal.wallet.models.MarketInfo
import cash.p.terminal.wallet.models.RankMultiValue
import io.horizontalsystems.core.entities.BlockchainType
import io.reactivex.Observable
import io.reactivex.Single
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.rx2.await
import kotlinx.coroutines.withContext
import java.math.BigDecimal

class MarketKitWrapper(
    private val marketApiConfig: MarketApiConfig,
    private val virtualCoinMapper: VirtualCoinMapper
) {
    private val marketKit: MarketKit by lazy { MarketKit.getInstance(marketApiConfig) }

    // Coins

    suspend fun fullCoins(filter: String, limit: Int = 20) = marketKit.fullCoins(filter, limit)

    fun fullCoins(coinUids: List<String>) = marketKit.fullCoins(coinUids)

    fun coin(coinUid: String): Coin? {
        val coin = marketKit.coin(coinUid)
        // If the coin's uid maps to a virtual coin, return the virtual coin instead
        val virtualCoinUid = coin?.let { virtualCoinMapper.getVirtualCoinUidForRealCoinUid(it.uid) }
        return if (virtualCoinUid != null) marketKit.coin(virtualCoinUid) else coin
    }

    fun allCoins() = marketKit.allCoins()

    fun token(query: TokenQuery) = marketKit.token(query)

    fun nativeToken(blockchainType: BlockchainType): Token? =
        token(TokenQuery(blockchainType, TokenType.Native))

    /** W5 twins are built during coin-list sync, so a catalog stored before them needs a forced resync. */
    fun isTonW5NativeTokenMissing(): Boolean =
        token(TokenQuery(BlockchainType.Ton, TokenType.TonW5Native)) == null

    fun tokens(queries: List<TokenQuery>) = marketKit.tokens(queries)

    fun tokens(reference: String) = marketKit.tokens(reference)

    fun tokens(blockchainType: BlockchainType, filter: String, limit: Int = 20) =
        marketKit.tokens(blockchainType, filter, limit)

    fun allBlockchains() = marketKit.allBlockchains()

    fun blockchains(uids: List<String>) = marketKit.blockchains(uids)

    fun blockchain(uid: String) = marketKit.blockchain(uid)

    fun marketInfosSingle(top: Int, currencyCode: String, defi: Boolean) =
        marketKit.marketInfosSingle(top, currencyCode, defi)

    fun marketInfosSingle(coinUids: List<String>, currencyCode: String): Single<List<MarketInfo>> =
        marketKit.marketInfosSingle(coinUids.removeCustomCoins(), currencyCode)

    suspend fun sync(forceUpdate: Boolean) = marketKit.sync(forceUpdate)

    // Coin Prices

    private val String.isCustomCoin: Boolean
        get() = startsWith(TokenQuery.customCoinPrefix)

    private fun List<String>.removeCustomCoins(): List<String> = filterNot { it.isCustomCoin }

    fun refreshCoinPrices(currencyCode: String) = marketKit.refreshCoinPrices(currencyCode)

    fun coinPrice(coinUid: String, currencyCode: String): CoinPrice? =
        if (coinUid.isCustomCoin) null else marketKit.coinPrice(coinUid, currencyCode)

    fun coinPriceMap(coinUids: List<String>, currencyCode: String): Map<String, CoinPrice> {
        val coinUidsNoCustom = coinUids.removeCustomCoins()
        return when {
            coinUidsNoCustom.isEmpty() -> mapOf()
            else -> marketKit.coinPriceMap(coinUidsNoCustom, currencyCode)
        }
    }

    fun coinPriceObservable(
        tag: String,
        coinUid: String,
        currencyCode: String
    ): Observable<CoinPrice> =
        if (coinUid.isCustomCoin) Observable.never() else marketKit.coinPriceObservable(
            tag,
            coinUid,
            currencyCode
        )

    fun coinPriceMapObservable(
        tag: String,
        coinUids: List<String>,
        currencyCode: String
    ): Observable<Map<String, CoinPrice>> {
        val coinUidsNoCustom = coinUids.removeCustomCoins()
        return when {
            coinUidsNoCustom.isEmpty() -> Observable.never()
            else -> marketKit.coinPriceMapObservable(tag, coinUidsNoCustom, currencyCode)
        }
    }

    // Coin Historical Price

    suspend fun coinHistoricalPriceSingle(
        coinUid: String,
        currencyCode: String,
        timestamp: Long
    ): BigDecimal? =
        if (coinUid.isCustomCoin) null else marketKit.coinHistoricalPriceSingle(
            coinUid,
            currencyCode,
            timestamp
        )

    fun coinHistoricalPrice(coinUid: String, currencyCode: String, timestamp: Long) =
        if (coinUid.isCustomCoin) null else marketKit.coinHistoricalPrice(
            coinUid,
            currencyCode,
            timestamp
        )

    // Market Tickers

    suspend fun marketTickersSingle(coinUid: String, currencyCode: String) =
        withContext(Dispatchers.IO) {
            marketKit.marketTickersSingle(coinUid, currencyCode)
        }

    // Pro Details

    suspend fun cexVolumeRanks(currencyCode: String): List<RankMultiValue> =
        withContext(Dispatchers.IO) {
            marketKit.cexVolumeRanksSingle(currencyCode).await()
        }

    // Misc

    fun syncInfo(): SyncInfo {
        return marketKit.syncInfo()
    }

    // Stats

    fun sendStats(stats: String, appVersion: String, appId: String?): Single<Unit> {
        return marketKit.sendStats(stats, appVersion, appId)
    }
}
