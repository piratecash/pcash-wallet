package cash.p.terminal.premium.data.price

import cash.p.terminal.network.blocksdecoded.CoinPriceHistoryApi
import cash.p.terminal.network.data.entity.ChartPeriod
import cash.p.terminal.network.pirate.domain.repository.PiratePlaceRepository
import cash.p.terminal.premium.data.database.PremiumDatabaseRouter
import cash.p.terminal.premium.data.database.sessionDatabase
import cash.p.terminal.premium.data.model.PremiumDailyPrice
import cash.p.terminal.premium.domain.rule.DailyPriceSource
import cash.p.terminal.premium.domain.rule.PremiumCoin
import cash.p.terminal.premium.domain.rule.PremiumRule.DAY_SECONDS
import cash.p.terminal.wallet.MarketApiConfig
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.entities.BlockchainType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.math.BigDecimal
import kotlin.time.Clock

/**
 * The 00:00 UTC price of a day. The first price stored for a day is the only one this device ever uses,
 * so a day is never decided twice with different sources.
 */
internal class PremiumDailyPriceProvider(
    private val premiumDatabaseRouter: PremiumDatabaseRouter,
    private val piratePlaceRepository: PiratePlaceRepository,
    private val coinPriceHistoryApi: CoinPriceHistoryApi,
    private val marketApiConfig: MarketApiConfig,
    private val clock: Clock,
) : DailyPriceSource {
    private val logger = Logger.withTag("PremiumDailyPriceProvider")
    private val priceDao get() = premiumDatabaseRouter.sessionDatabase.premiumDailyPriceDao()
    private val locksGuard = Mutex()
    private val locks = mutableMapOf<Pair<PremiumCoin, Long>, Mutex>()

    override suspend fun price(coin: PremiumCoin, dayEpochSeconds: Long): BigDecimal? {
        val lock = locksGuard.withLock { locks.getOrPut(coin to dayEpochSeconds) { Mutex() } }
        return lock.withLock {
            priceDao.get(coin, dayEpochSeconds)?.let { return@withLock it.price }
            val fetched = fetch(coin, dayEpochSeconds) ?: return@withLock null
            priceDao.insertIfAbsent(PremiumDailyPrice(coin, dayEpochSeconds, fetched))
            priceDao.get(coin, dayEpochSeconds)?.price
        }
    }

    // p.cash keeps hourly points for the last 30 days only; older days, or no usable point, go to blocksdecoded.
    private suspend fun fetch(coin: PremiumCoin, day: Long): BigDecimal? {
        val recent = day >= clock.now().epochSeconds - PCASH_WINDOW_SECONDS
        return (if (recent) fromPcash(coin, day) else null) ?: fromBlocksDecoded(coin, day)
    }

    // The month series, never `year`: the year points are averaged and up to 8% off.
    private suspend fun fromPcash(coin: PremiumCoin, day: Long): BigDecimal? = try {
        piratePlaceRepository.getCoinPriceChart(coin.uid, ChartPeriod.MONTH)
            .firstOrNull { it.timestamp == day * MILLIS_PER_SECOND }
            ?.price
            ?.takeIf { it.signum() > 0 }
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (e: Exception) {
        logger.w(e) { "p.cash price of ${coin.name} failed" }
        null
    }

    // The service answers with the nearest point it has; only the midnight itself is that day's price.
    private suspend fun fromBlocksDecoded(coin: PremiumCoin, day: Long): BigDecimal? =
        coinPriceHistoryApi.usdPrice(marketApiConfig.baseUrl, marketApiConfig.apiKey, coin.uid, day)
            ?.takeIf { it.timestamp == day }
            ?.price
            ?.takeIf { it.signum() > 0 }

    private val PremiumCoin.uid: String
        get() = when (this) {
            PremiumCoin.PIRATE -> BlockchainType.PirateCash.uid
            PremiumCoin.COSA -> BlockchainType.Cosanta.uid
        }

    private companion object {
        const val PCASH_WINDOW_SECONDS = 30 * DAY_SECONDS
        const val MILLIS_PER_SECOND = 1000L
    }
}
