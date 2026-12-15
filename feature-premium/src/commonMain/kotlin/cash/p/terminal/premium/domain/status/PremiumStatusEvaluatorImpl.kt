package cash.p.terminal.premium.domain.status

import cash.p.terminal.network.binance.api.BinanceApi
import cash.p.terminal.network.bscscan.BscTokenTransfersApi
import cash.p.terminal.network.bscscan.BscTransfersResult
import cash.p.terminal.premium.data.database.PremiumDatabase
import cash.p.terminal.premium.data.database.PremiumDatabaseRouter
import cash.p.terminal.premium.data.database.sessionDatabase
import cash.p.terminal.premium.data.model.PremiumAddressOwner
import cash.p.terminal.premium.data.model.PremiumAddressStateEntity
import cash.p.terminal.premium.domain.PremiumNetworkGate
import cash.p.terminal.premium.domain.rule.DailyPriceSource
import cash.p.terminal.premium.domain.rule.Holdings
import cash.p.terminal.premium.domain.rule.PremiumCoin
import cash.p.terminal.premium.domain.rule.PremiumRule
import cash.p.terminal.premium.domain.rule.PremiumRuleResult
import cash.p.terminal.premium.domain.rule.PremiumRuleStatus
import cash.p.terminal.premium.domain.rule.TokenTransfer
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.DispatcherProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.math.BigInteger
import kotlin.time.Clock

internal class PremiumStatusEvaluatorImpl(
    private val premiumDatabaseRouter: PremiumDatabaseRouter,
    private val binanceApi: BinanceApi,
    private val transfersApi: BscTokenTransfersApi,
    private val prices: DailyPriceSource,
    private val chain: PremiumChain,
    private val networkGate: PremiumNetworkGate,
    dispatcherProvider: DispatcherProvider,
) : PremiumStatusEvaluator {
    private val logger = Logger.withTag("PremiumStatusEvaluator")

    // A history scan can outlast its caller's timeout: it finishes here and the next check reads its result.
    private val scope = CoroutineScope(dispatcherProvider.io + SupervisorJob())
    private val runsGuard = Mutex()
    private val runs = mutableMapOf<Pair<PremiumDatabase, String>, Deferred<AddressStatus>>()

    override suspend fun evaluate(accountId: String, address: String): AddressStatus {
        val key = address.lowercase()
        // Bound at the start: a run that outlives a level change still writes only where it began.
        val database = premiumDatabaseRouter.sessionDatabase
        database.premiumAddressOwnerDao().upsert(PremiumAddressOwner(accountId, key))
        val runKey = database to key
        val run = runsGuard.withLock {
            runs[runKey]?.takeIf { it.isActive }
                ?: scope.async {
                    try {
                        evaluateNow(database, accountId, key)
                    } finally {
                        runsGuard.withLock { runs.remove(runKey) }
                    }
                }.also { runs[runKey] = it }
        }
        return run.await()
    }

    override suspend fun forgetAllExcept(accountIds: List<String>) {
        val database = premiumDatabaseRouter.sessionDatabase
        database.premiumAddressOwnerDao().deleteExcept(accountIds)
        database.premiumAddressStateDao().deleteOrphans()
    }

    private suspend fun evaluateNow(
        database: PremiumDatabase,
        accountId: String,
        address: String,
    ): AddressStatus = try {
        // Offline Mode switched on during the run stops every later request that carries the address.
        val allowed = { !networkGate.isBscPaused(accountId) }
        when (val phase = chain.phase()) {
            null -> AddressStatus.Unknown
            is ChainPhase.Promo -> promoAt(address, phase.finalizedBlock, allowed)
            is ChainPhase.Settled -> balancesAt(address, phase.finalized.block, allowed)
                ?.let { settled(database, accountId, address, it, phase) }
                ?: AddressStatus.Unknown
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        logger.w(e) { "Premium evaluation failed" }
        AddressStatus.Unknown
    }

    private suspend fun settled(
        database: PremiumDatabase,
        accountId: String,
        address: String,
        balances: Holdings,
        phase: ChainPhase.Settled,
    ): AddressStatus {
        val stateDao = database.premiumAddressStateDao()
        val checkpoint = stateDao.get(address)?.toState()
        if (checkpoint == null && balances == Holdings.ZERO) {
            return AddressStatus.Known(PremiumRuleStatus.NONE, balances, state = null)
        }
        // Unchanged balances need no history: only a day scan for a price-only activation.
        val result = if (checkpoint?.holdings == balances) {
            PremiumRule.scanDays(checkpoint, phase.finalized, prices)
        } else {
            val from = checkpoint?.historyBlock?.plus(1) ?: 0
            val transfers = transfers(accountId, address, from, phase.finalized.block) ?: return AddressStatus.Unknown
            PremiumRule.evaluate(
                checkpoint = checkpoint,
                deltas = PremiumRule.blockDeltas(address, transfers),
                snapshot = phase.snapshot,
                finalized = phase.finalized,
                finalizedBalances = balances,
                prices = prices,
            )
        }
        val state = (result as? PremiumRuleResult.Evaluated)?.state ?: return AddressStatus.Unknown
        val checkedAt = Clock.System.now().toEpochMilliseconds()
        stateDao.upsertIfOwned(PremiumAddressStateEntity.of(address, state, checkedAt))
        return AddressStatus.Known(state.status, state.holdings, state)
    }

    private suspend fun balancesAt(address: String, block: Long, allowed: () -> Boolean): Holdings? =
        binanceApi.premiumHoldings(address, block.toTag(), allowed)

    /** Either coin alone grants before the snapshot, so one unreadable balance does not void the other's grant. */
    private suspend fun promoAt(address: String, block: Long, allowed: () -> Boolean): AddressStatus {
        val read = PremiumCoin.entries.associateWith { binanceApi.premiumBalance(it, address, block.toTag(), allowed) }
        // An unread coin counts as nothing for the rule: only a grant by the other coin is returned then.
        val holdings = Holdings(read[PremiumCoin.PIRATE] ?: BigInteger.ZERO, read[PremiumCoin.COSA] ?: BigInteger.ZERO)
        val status = PremiumRule.promoStatus(holdings)
        val unread = read.filterValues { it == null }.keys
        if (unread.isNotEmpty() && status != PremiumRuleStatus.LEGACY) return AddressStatus.Unknown
        return AddressStatus.Known(status, holdings, state = null, unreadCoin = unread.singleOrNull())
    }

    private fun Long.toTag() = "0x" + toString(HEX)

    // Offline Mode switched on mid-scan stops the next request that carries the address.
    private suspend fun transfers(accountId: String, address: String, from: Long, to: Long): List<TokenTransfer>? =
        PremiumCoin.entries.flatMap { coin ->
            val result = transfersApi.transfers(coin.contract, address, from, to) {
                !networkGate.isBscPaused(accountId)
            }
            (result as? BscTransfersResult.Success)?.transfers?.map {
                TokenTransfer(it.blockNumber, it.timestampSeconds, coin, it.from, it.to, it.value)
            } ?: return null
        }

    private companion object {
        const val HEX = 16
    }
}

/** Both balances at [blockTag]; null when either cannot be read or a request is no longer [allowed]. */
internal suspend fun BinanceApi.premiumHoldings(
    address: String,
    blockTag: String,
    allowed: () -> Boolean = { true },
): Holdings? {
    val pirate = premiumBalance(PremiumCoin.PIRATE, address, blockTag, allowed) ?: return null
    val cosa = premiumBalance(PremiumCoin.COSA, address, blockTag, allowed) ?: return null
    return Holdings(pirate, cosa)
}

private suspend fun BinanceApi.premiumBalance(
    coin: PremiumCoin,
    address: String,
    blockTag: String,
    allowed: () -> Boolean,
): BigInteger? = if (allowed()) getTokenBalanceUnits(coin.contract, address, blockTag) else null
