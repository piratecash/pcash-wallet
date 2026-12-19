package cash.p.terminal.core.managers

import cash.p.terminal.core.storage.StorageRouter
import cash.p.terminal.core.storage.sessionLevel
import cash.p.terminal.core.tryOrNull
import cash.p.terminal.entities.StackingCache
import cash.p.terminal.featureStacking.ui.staking.stackingType
import cash.p.terminal.network.pirate.domain.repository.PiratePlaceRepository
import cash.p.terminal.premium.domain.PremiumNetworkGate
import cash.p.terminal.wallet.Wallet
import cash.p.terminal.wallet.getUniqueKey
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.DispatcherProvider
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.time.Instant

data class StackingInfo(
    val unpaid: BigDecimal = BigDecimal.ZERO,
    val totalIncome: BigDecimal = BigDecimal.ZERO,
    val nextAccrualAt: Instant? = null,
    val nextPayoutAt: Instant? = null,
)

class StackingManager(
    private val piratePlaceRepository: PiratePlaceRepository,
    private val router: StorageRouter,
    private val networkGate: PremiumNetworkGate,
    dispatcherProvider: DispatcherProvider,
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcherProvider.io)
    private val logger = Logger.withTag("StackingManager")

    private val state = MutableStateFlow<Map<String, StackingInfo>>(emptyMap())

    fun infoFlow(wallet: Wallet): Flow<StackingInfo?> =
        state.map { it[wallet.getUniqueKey()] }.distinctUntilChanged()

    fun unpaidFlow(wallet: Wallet): Flow<BigDecimal?> =
        infoFlow(wallet).map { it?.unpaid }.distinctUntilChanged()

    fun infoFor(wallet: Wallet): StackingInfo? = state.value[wallet.getUniqueKey()]

    fun unpaidFor(wallet: Wallet): BigDecimal = infoFor(wallet)?.unpaid ?: BigDecimal.ZERO

    fun loadInvestmentData(
        wallet: Wallet,
        address: String,
        currentBalance: BigDecimal? = null,
        forceRefresh: Boolean = false,
    ) {
        val type = wallet.stackingType()
        if (type == null) {
            setInfo(wallet, StackingInfo())
            return
        }
        loadInvestmentData(wallet, address, type.apiCode, currentBalance, forceRefresh)
    }

    private fun loadInvestmentData(
        wallet: Wallet,
        address: String,
        coin: String,
        currentBalance: BigDecimal?,
        forceRefresh: Boolean,
    ) {
        scope.launch(
            CoroutineExceptionHandler { _, throwable ->
                // Only the class: the message of a network error carries the URL with the address.
                logger.e { "Error loading investment data: ${throwable::class.simpleName}" }
                ensureFallbackZero(wallet)
            }
        ) {
            // Resolved before suspending: a response after a level change must not be saved into the new level.
            val cacheDao = router.sessionLevel.stackingCacheDao()
            val cache = cacheDao.get(coin, address)
            restoreFromCacheIfNeeded(wallet, cache)

            if (!forceRefresh &&
                currentBalance != null &&
                isCacheValid(wallet, cache, currentBalance)
            ) {
                return@launch
            }

            // In the offline mode of the network the address must not reach the server.
            if (networkGate.isBscPaused(wallet.account.id)) {
                ensureFallbackZero(wallet)
                return@launch
            }

            val data = piratePlaceRepository.getInvestmentData(
                coinGeckoUid = coin,
                address = address,
            ) ?: run {
                ensureFallbackZero(wallet)
                return@launch
            }
            val unpaid = tryOrNull { data.unpaidBalance.toBigDecimal() } ?: run {
                logger.e { "Malformed unpaidBalance" }
                ensureFallbackZero(wallet)
                return@launch
            }
            val totalIncome = tryOrNull { data.mint.toBigDecimal() } ?: BigDecimal.ZERO

            setInfo(
                wallet,
                StackingInfo(
                    unpaid = unpaid,
                    totalIncome = totalIncome,
                    nextAccrualAt = data.nextAccrualAt,
                    nextPayoutAt = data.nextPayoutAt,
                )
            )

            cacheDao.save(
                StackingCache(
                    coin = coin,
                    address = address,
                    unpaid = unpaid,
                    totalIncome = totalIncome,
                    nextAccrualAt = data.nextAccrualAt?.toEpochMilli(),
                    nextPayoutAt = data.nextPayoutAt?.toEpochMilli(),
                    cachedBalance = currentBalance ?: unpaid,
                    timestamp = System.currentTimeMillis(),
                )
            )
        }
    }

    private fun restoreFromCacheIfNeeded(wallet: Wallet, cache: StackingCache?) {
        val key = wallet.getUniqueKey()
        if (state.value[key] != null || cache == null) return
        val restored = StackingInfo(
            unpaid = cache.unpaid,
            totalIncome = cache.totalIncome,
            nextAccrualAt = cache.nextAccrualAt?.let(Instant::ofEpochMilli),
            nextPayoutAt = cache.nextPayoutAt?.let(Instant::ofEpochMilli),
        )
        state.update { map -> if (map[key] == null) map + (key to restored) else map }
    }

    private fun ensureFallbackZero(wallet: Wallet) {
        val key = wallet.getUniqueKey()
        state.update { map -> if (map[key] == null) map + (key to StackingInfo()) else map }
    }

    private fun setInfo(wallet: Wallet, info: StackingInfo) {
        val key = wallet.getUniqueKey()
        state.update { it + (key to info) }
    }

    private fun isCacheValid(wallet: Wallet, cache: StackingCache?, currentBalance: BigDecimal): Boolean {
        if (state.value[wallet.getUniqueKey()] == null || cache == null) return false
        if (cache.cachedBalance.compareTo(currentBalance) != 0) return false
        val elapsed = System.currentTimeMillis() - cache.timestamp
        return elapsed < CACHE_DURATION
    }

    companion object {
        private const val CACHE_DURATION = 5 * 60 * 1000L
    }
}
