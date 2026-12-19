package cash.p.terminal.premium.domain.reserve

import cash.p.terminal.network.binance.api.BinanceApi
import cash.p.terminal.premium.domain.PremiumNetworkGate
import cash.p.terminal.premium.domain.rule.DailyPriceSource
import cash.p.terminal.premium.domain.rule.Holdings
import cash.p.terminal.premium.domain.rule.PremiumAddressState
import cash.p.terminal.premium.domain.rule.PremiumCoin
import cash.p.terminal.premium.domain.rule.PremiumRule
import cash.p.terminal.premium.domain.rule.PremiumRuleStatus
import cash.p.terminal.premium.domain.rule.PremiumRuleStatus.ACTIVE
import cash.p.terminal.premium.domain.rule.PremiumRuleStatus.LEGACY
import cash.p.terminal.premium.domain.rule.PremiumRuleStatus.NONE
import cash.p.terminal.premium.domain.rule.UNITS_PER_COIN
import cash.p.terminal.premium.domain.status.AddressStatus
import cash.p.terminal.premium.domain.status.ChainPhase
import cash.p.terminal.premium.domain.status.PremiumChain
import cash.p.terminal.premium.domain.status.PremiumStatusEvaluator
import cash.p.terminal.premium.domain.usecase.CheckTrialPremiumUseCase
import cash.p.terminal.premium.domain.usecase.GetBnbAddressUseCase
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.eligibleForPremium
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.DispatcherProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.math.BigDecimal
import java.math.BigInteger
import kotlin.time.Clock
import kotlin.time.TimeMark
import kotlin.time.TimeSource

private typealias LossOf = suspend (delta: Holdings) -> PremiumLossKind?

internal class PremiumReserveServiceImpl(
    private val getBnbAddressUseCase: GetBnbAddressUseCase,
    private val statusEvaluator: PremiumStatusEvaluator,
    private val chain: PremiumChain,
    private val networkGate: PremiumNetworkGate,
    private val binanceApi: BinanceApi,
    private val pendingTransactions: PremiumPendingTransactions,
    private val prices: DailyPriceSource,
    private val checkTrial: CheckTrialPremiumUseCase,
    private val dispatcherProvider: DispatcherProvider,
    private val timeSource: TimeSource.WithComparableMarks = TimeSource.Monotonic,
) : PremiumReserveService {
    private val logger = Logger.withTag("PremiumReserveService")

    override suspend fun check(account: Account, spend: PremiumSpend, budgetMs: Long): PremiumReserveCheck? {
        val budget = CheckBudget(timeSource.markNow(), budgetMs)
        return withContext(dispatcherProvider.io) {
            if (!account.eligibleForPremium()) return@withContext null
            val address = getBnbAddressUseCase.getAddress(account) ?: return@withContext null
            if (networkGate.isBscPaused(account.id)) return@withContext PremiumReserveCheck.UNVERIFIED
            try {
                // Deciding reads share the caller's budget; optional post-decision lookups use only what remains.
                val readCapMs = budget.remainingTotalMs()
                if (readCapMs <= 0L) return@withContext PremiumReserveCheck.UNVERIFIED
                withTimeoutOrNull(readCapMs) { readChain(account.id, address) }
                    ?.let { decide(account, address, spend, it, budget) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.w(e) { "Premium reserve check failed" }
                null
            } ?: PremiumReserveCheck.UNVERIFIED
        }
    }

    /** Null when unverified. */
    private suspend fun readChain(accountId: String, address: String): ChainReads? {
        if (pendingTransactions.hasUnminedSpend(accountId, address)) return null
        val phase = coroutineScope {
            val phaseDeferred = async { chain.phase() }
            val unsettledDeferred = async { hasUnsettledNonceGap(accountId, address) }
            val resolvedPhase = phaseDeferred.await() ?: run {
                unsettledDeferred.cancel()
                return@coroutineScope null
            }
            if (unsettledDeferred.await()) return@coroutineScope null
            resolvedPhase
        } ?: return null
        val verified = when (phase) {
            is ChainPhase.Promo -> null
            is ChainPhase.Settled ->
                statusEvaluator.evaluate(accountId, address) as? AddressStatus.Known ?: return null
        }
        val live = readLiveHoldings(accountId, address) ?: return null
        return ChainReads(phase, verified, live)
    }

    private suspend fun readLiveHoldings(accountId: String, address: String): Holdings? {
        if (networkGate.isBscPaused(accountId)) return null
        return coroutineScope {
            val pirateDeferred = async { binanceApi.getTokenBalanceUnits(PremiumCoin.PIRATE.contract, address, LATEST) }
            val cosaDeferred = async { binanceApi.getTokenBalanceUnits(PremiumCoin.COSA.contract, address, LATEST) }
            val pirate = pirateDeferred.await() ?: run {
                cosaDeferred.cancel()
                return@coroutineScope null
            }
            val cosa = cosaDeferred.await() ?: return@coroutineScope null
            Holdings(pirate, cosa)
        }
    }

    private suspend fun decide(
        account: Account,
        address: String,
        spend: PremiumSpend,
        reads: ChainReads,
        budget: CheckBudget,
    ): PremiumReserveCheck {
        val today = TodayPrices(
            source = prices,
            day = PremiumRule.dayStart(Clock.System.now().epochSeconds),
            budget = budget,
            capMs = priceCapMs(reads),
        )
        val trial = TrialSampler(account, budget)
        val base = when (val phase = reads.phase) {
            is ChainPhase.Promo -> null
            is ChainPhase.Settled -> {
                // Nothing stored at the finalized block: start from zero, so a recent credit can still activate.
                val state = reads.verified?.state ?: PremiumRule.coldStart(emptyList(), phase.snapshot)
                resolveSettledBase(state, reads.live, today)
                    ?: return liveAdvancePriceMissing(state, reads.live, address, spend, today, trial)
            }
        }
        return buildReserveCheck(reads, base, address, spend, today, trial, budget)
    }

    private suspend fun buildReserveCheck(
        reads: ChainReads,
        base: PremiumAddressState?,
        address: String,
        spend: PremiumSpend,
        today: TodayPrices,
        trial: TrialSampler,
        budget: CheckBudget,
    ): PremiumReserveCheck {
        val (phase, _, live) = reads
        val lossOf: LossOf = base?.let { ruleLoss(it, today) } ?: { delta -> snapshotLoss(live, delta) }
        val delta = spend.delta(address)
        val promo = phase is ChainPhase.Promo
        val status = base?.status ?: PremiumRule.promoStatus(live)
        val rawLoss = lossOf(delta)
        val needsTrial = (promo && live.meetsLegacy()) ||
            status == ACTIVE ||
            (rawLoss == PremiumLossKind.UNKNOWN_PRICE && base?.status != LEGACY)
        val trialActive = needsTrial && trial.isActive()
        val loss = rawLoss?.let { trialAware(it, base?.status, trialActive) }
        val countdown = (phase as? ChainPhase.Promo)?.takeIf { loss != null }
            ?.let { budget.optional { chain.countdown(it) }?.approximateSnapshotMillis }
        return PremiumReserveCheck(
            loss = loss,
            free = freeAmounts(live, base, today, lossOf),
            live = live,
            prices = today.cachedPrices(),
            snapshotMillis = countdown,
            after = live + delta,
            safeFree = safeFreeAmounts(live, trialActive, promo, status, lossOf),
            senderAddress = address,
            status = status,
            promo = promo,
            trialActive = trialActive,
        )
    }

    private fun priceCapMs(reads: ChainReads): Long {
        val optionalPrices = reads.phase is ChainPhase.Promo ||
            (reads.verified?.state?.status == LEGACY && reads.live.meetsLegacy())
        return if (optionalPrices) PROMO_PRICE_TIMEOUT_MS else LOOKUP_TIMEOUT_MS
    }

    private suspend fun resolveSettledBase(
        state: PremiumAddressState,
        live: Holdings,
        today: TodayPrices,
    ): PremiumAddressState? {
        if (state.status == LEGACY && live.meetsLegacy()) return state.copy(holdings = live)
        return PremiumRule.nextStatus(state, live - state.holdings, today.day, today)
    }

    private suspend fun liveAdvancePriceMissing(
        state: PremiumAddressState,
        live: Holdings,
        address: String,
        spend: PremiumSpend,
        today: TodayPrices,
        trial: TrialSampler,
    ): PremiumReserveCheck {
        val after = live + spend.delta(address)
        if (state.status != LEGACY && trial.isActive()) {
            return PremiumReserveCheck(
                loss = null,
                free = emptyMap(),
                live = live,
                prices = today.cachedPrices(),
                after = after,
                safeFree = live.toPositiveMap(),
                senderAddress = address,
                status = state.status,
                trialActive = true,
            )
        }
        return PremiumReserveCheck(
            loss = PremiumLossKind.UNKNOWN_PRICE,
            free = emptyMap(),
            live = live,
            prices = today.cachedPrices(),
            after = after,
            senderAddress = address,
        )
    }

    /** A trial keeps Premium on: nothing is lost under the new terms, only the early terms before the snapshot. */
    private fun trialAware(
        loss: PremiumLossKind,
        baseStatus: PremiumRuleStatus?,
        trialActive: Boolean,
    ): PremiumLossKind? = when (loss) {
        PremiumLossKind.PREMIUM_OFF -> loss.takeUnless { trialActive }
        PremiumLossKind.UNKNOWN_PRICE -> loss.takeUnless { trialActive && baseStatus != LEGACY }
        PremiumLossKind.PROMO_OFF -> if (trialActive) PremiumLossKind.SNAPSHOT_AT_RISK else loss
        else -> loss
    }

    /** The one free amount per coin behind Max, the hint and the Reserve page; a coin is missing while unknown. */
    private suspend fun freeAmounts(live: Holdings, base: PremiumAddressState?, today: TodayPrices, lossOf: LossOf) =
        PremiumCoin.entries.mapNotNull { coin ->
            keptUnits(coin, live, base, today)?.let { kept ->
                freeUnits(coin, live[coin] - kept, lossOf)?.let { coin to it }
            }
        }.toMap()

    private suspend fun safeFreeAmounts(
        live: Holdings,
        trialActive: Boolean,
        promo: Boolean,
        status: PremiumRuleStatus,
        lossOf: LossOf,
    ): Map<PremiumCoin, BigInteger> {
        if (trialActive && (promo || status == ACTIVE)) return live.toPositiveMap()
        return PremiumCoin.entries.mapNotNull { coin ->
            freeUnits(coin, live[coin], lossOf)?.let { coin to it }
        }.toMap()
    }

    /**
     * What the free amount leaves of [coin]: under the new terms the $100 they ask, not the $99 the loss check
     * accepts; under the old terms with both thresholds met, the threshold of the coin cheaper to hold today.
     * Null while unknown: either choice needs both of today's prices.
     */
    private suspend fun keptUnits(
        coin: PremiumCoin,
        live: Holdings,
        base: PremiumAddressState?,
        today: TodayPrices,
    ): BigInteger? {
        val newTerms = base?.status == ACTIVE
        val bothLegacy = (base?.status ?: LEGACY) == LEGACY && live.meetsBothLegacy()
        if (!newTerms && !bothLegacy) return BigInteger.ZERO
        val loaded = today.prices()
        if (PremiumCoin.entries.any { loaded[it] == null }) return null
        if (newTerms) return loaded[coin]?.let { PremiumRule.requiredCoins(it) * UNITS_PER_COIN }
        val cheaper = PremiumCoin.entries.minBy { BigDecimal(it.legacyMinimumUnits) * (loaded[it] ?: return null) }
        return if (coin == cheaper) coin.legacyMinimumUnits else BigInteger.ZERO
    }

    private fun Holdings.meetsBothLegacy() = PremiumCoin.entries.all { meetsLegacy(it) }

    private fun Holdings.toPositiveMap(): Map<PremiumCoin, BigInteger> =
        PremiumCoin.entries.associateWith { this[it].max(BigInteger.ZERO) }

    private data class ChainReads(val phase: ChainPhase, val verified: AddressStatus.Known?, val live: Holdings)

    // A pending > latest RPC nonce gap is cleared only when every gap nonce is an approve already mined on-chain.
    private suspend fun hasUnsettledNonceGap(accountId: String, address: String): Boolean {
        val (pending, latest) = coroutineScope {
            val pendingDeferred = async { binanceApi.transactionCount(address, PENDING) }
            val latestDeferred = async { binanceApi.transactionCount(address, LATEST) }
            pendingDeferred.await() to latestDeferred.await()
        }
        if (pending == null || latest == null) return true
        val gap = pending - latest
        if (gap <= 0L) return false
        if (gap > MAX_APPROVE_GAP) return true
        val needed = latest until pending
        val hashesByNonce = pendingTransactions.approveTxHashes(accountId, address, needed)
        if (networkGate.isBscPaused(accountId) || needed.any { nonce -> hashesByNonce[nonce].isNullOrEmpty() }) {
            return true
        }
        return coroutineScope {
            needed.map { nonce ->
                async {
                    hashesByNonce[nonce].orEmpty().any { hash ->
                        !networkGate.isBscPaused(accountId) &&
                            binanceApi.isTransactionMined(hash, address, nonce)
                    }
                }
            }.awaitAll().any { mined -> !mined }
        }
    }

    private fun snapshotLoss(live: Holdings, delta: Holdings): PremiumLossKind? =
        PremiumLossKind.PROMO_OFF.takeIf {
            PremiumRule.promoStatus(live) == LEGACY && PremiumRule.promoStatus(live + delta) == NONE
        }

    private fun ruleLoss(base: PremiumAddressState, today: TodayPrices): LossOf = { delta ->
        when (base.status) {
            NONE -> null
            LEGACY -> PremiumLossKind.LEGACY_GONE.takeIf { !(base.holdings + delta).meetsLegacy() }
            ACTIVE -> when (val after = PremiumRule.nextStatus(base, delta, today.day, today)) {
                null -> PremiumLossKind.UNKNOWN_PRICE
                else -> PremiumLossKind.PREMIUM_OFF.takeIf { after.status == NONE }
            }
        }
    }

    /** Largest debit without a loss, by binary search: a bigger debit never loses less. */
    private suspend fun freeUnits(coin: PremiumCoin, balance: BigInteger, lossOf: LossOf): BigInteger? {
        var low = BigInteger.ZERO
        var high = balance.max(BigInteger.ZERO)
        while (low < high) {
            val mid = (low + high + BigInteger.ONE).shiftRight(1)
            when (lossOf(Holdings.of(coin, mid.negate()))) {
                null -> low = mid
                PremiumLossKind.UNKNOWN_PRICE -> return null
                else -> high = mid - BigInteger.ONE
            }
        }
        return low
    }

    private inner class TrialSampler(
        private val account: Account,
        private val budget: CheckBudget,
    ) {
        private var cached: Boolean? = null

        suspend fun isActive(): Boolean {
            cached?.let { return it }
            val active = budget.optional { checkTrial.isTrialProvenActive(account) } == true
            cached = active
            return active
        }
    }

    private class CheckBudget(private val started: TimeMark, private val budgetMs: Long) {
        fun remainingTotalMs(): Long =
            (budgetMs - started.elapsedNow().inWholeMilliseconds).coerceAtLeast(0L)

        fun remainingMs(capMs: Long = LOOKUP_TIMEOUT_MS): Long =
            (remainingTotalMs() - OPTIONAL_MARGIN_MS).coerceIn(0L, capMs)

        suspend fun <T> optional(block: suspend () -> T): T? {
            val remaining = remainingMs()
            if (remaining <= 0L) return null
            return withTimeoutOrNull(remaining) { block() }
        }
    }

    /** Today's 00:00 UTC prices, lazily loaded concurrently at most once per check. */
    private class TodayPrices(
        private val source: DailyPriceSource,
        val day: Long,
        private val budget: CheckBudget,
        private val capMs: Long,
    ) : DailyPriceSource {
        private var cached: Map<PremiumCoin, BigDecimal?>? = null

        override suspend fun price(coin: PremiumCoin, dayEpochSeconds: Long): BigDecimal? =
            if (dayEpochSeconds == day) prices()[coin] else null

        fun cachedPrices(): Map<PremiumCoin, BigDecimal?> = cached.orEmpty()

        suspend fun prices(): Map<PremiumCoin, BigDecimal?> {
            cached?.let { return it }
            val remaining = budget.remainingMs(capMs)
            val loaded = if (remaining <= 0L) {
                emptyMap()
            } else {
                coroutineScope {
                    PremiumCoin.entries.map { coin ->
                        async { coin to withTimeoutOrNull(remaining) { source.price(coin, day) } }
                    }.awaitAll().toMap()
                }
            }
            cached = loaded
            return loaded
        }
    }

    private companion object {
        const val LATEST = "latest"
        const val PENDING = "pending"
        const val MAX_APPROVE_GAP = 5L
        const val LOOKUP_TIMEOUT_MS = 5_000L
        const val PROMO_PRICE_TIMEOUT_MS = 2_000L
        const val OPTIONAL_MARGIN_MS = 300L
    }
}
