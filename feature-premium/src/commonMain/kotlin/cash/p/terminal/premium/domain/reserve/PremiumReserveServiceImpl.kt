package cash.p.terminal.premium.domain.reserve

import cash.p.terminal.network.binance.api.BinanceApi
import cash.p.terminal.premium.domain.PremiumNetworkGate
import cash.p.terminal.premium.domain.rule.DailyPriceSource
import cash.p.terminal.premium.domain.rule.Holdings
import cash.p.terminal.premium.domain.rule.PremiumAddressState
import cash.p.terminal.premium.domain.rule.PremiumCoin
import cash.p.terminal.premium.domain.rule.PremiumRule
import cash.p.terminal.premium.domain.rule.PremiumRuleStatus.ACTIVE
import cash.p.terminal.premium.domain.rule.PremiumRuleStatus.LEGACY
import cash.p.terminal.premium.domain.rule.PremiumRuleStatus.NONE
import cash.p.terminal.premium.domain.rule.UNITS_PER_COIN
import cash.p.terminal.premium.domain.status.AddressStatus
import cash.p.terminal.premium.domain.status.ChainPhase
import cash.p.terminal.premium.domain.status.PremiumChain
import cash.p.terminal.premium.domain.status.PremiumStatusEvaluator
import cash.p.terminal.premium.domain.status.premiumHoldings
import cash.p.terminal.premium.domain.usecase.CheckTrialPremiumUseCase
import cash.p.terminal.premium.domain.usecase.GetBnbAddressUseCase
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.eligibleForPremium
import co.touchlab.kermit.Logger
import io.horizontalsystems.core.DispatcherProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.math.BigDecimal
import java.math.BigInteger
import kotlin.time.Clock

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
) : PremiumReserveService {
    private val logger = Logger.withTag("PremiumReserveService")

    override suspend fun check(account: Account, spend: PremiumSpend): PremiumReserveCheck? =
        withContext(dispatcherProvider.io) {
            if (!account.eligibleForPremium()) return@withContext null
            val address = getBnbAddressUseCase.getAddress(account) ?: return@withContext null
            if (networkGate.isBscPaused(account.id)) return@withContext PremiumReserveCheck.UNVERIFIED
            try {
                // Only the deciding reads share this budget: a later lookup has its own and cannot void the decision.
                withTimeoutOrNull(CHECK_TIMEOUT_MS) { readChain(account.id, address) }
                    ?.let { decide(account, address, spend, it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.w(e) { "Premium reserve check failed" }
                null
            } ?: PremiumReserveCheck.UNVERIFIED
        }

    /** Null when unverified. */
    private suspend fun readChain(accountId: String, address: String): ChainReads? {
        val phase = chain.phase() ?: return null
        val verified = when (phase) {
            is ChainPhase.Promo -> null
            is ChainPhase.Settled ->
                statusEvaluator.evaluate(accountId, address) as? AddressStatus.Known ?: return null
        }
        if (hasUnsettledSpend(accountId, address)) return null
        val live = binanceApi.premiumHoldings(address, LATEST) ?: return null
        return ChainReads(phase, verified, live)
    }

    private suspend fun decide(
        account: Account,
        address: String,
        spend: PremiumSpend,
        reads: ChainReads,
    ): PremiumReserveCheck {
        val (phase, verified, live) = reads
        val today = when {
            phase is ChainPhase.Settled -> TodayPrices.load(prices)
            // Before the snapshot only the reserve of two met thresholds needs a price: never let it stall the decision.
            live.meetsBothLegacy() -> withTimeoutOrNull(PROMO_PRICE_TIMEOUT_MS) { TodayPrices.load(prices) }
            else -> null
        }
        val base = (phase as? ChainPhase.Settled)?.let { settled ->
            val todayPrices = checkNotNull(today)
            // Nothing stored at the finalized block: start from zero, so a recent credit can still activate.
            val state = verified?.state ?: PremiumRule.coldStart(emptyList(), settled.snapshot)
            // The verified state moved to the live balances.
            PremiumRule.nextStatus(state, live - state.holdings, todayPrices.day, todayPrices)
                ?: return PremiumReserveCheck(PremiumLossKind.UNKNOWN_PRICE, emptyMap(), live, todayPrices.prices)
        }
        val lossOf: LossOf = base?.let { ruleLoss(it, checkNotNull(today)) } ?: { delta -> snapshotLoss(live, delta) }
        val delta = spend.delta(address)
        // The trial only spares the warning: the free amounts stay those of the token reserve.
        val loss = lossOf(delta)?.let { trialAware(it, account) }
        return PremiumReserveCheck(
            loss = loss,
            free = freeAmounts(live, base, today, lossOf),
            live = live,
            prices = today?.prices.orEmpty(),
            snapshotMillis = (phase as? ChainPhase.Promo)?.takeIf { loss != null }
                ?.let { withTimeoutOrNull(LOOKUP_TIMEOUT_MS) { chain.countdown(it) }?.approximateSnapshotMillis },
            after = live + delta,
        )
    }

    /** A trial keeps Premium on: nothing is lost under the new terms, only the early terms before the snapshot. */
    private suspend fun trialAware(loss: PremiumLossKind, account: Account): PremiumLossKind? = when (loss) {
        PremiumLossKind.PREMIUM_OFF -> loss.takeUnless { isTrialActive(account) }
        PremiumLossKind.PROMO_OFF -> if (isTrialActive(account)) PremiumLossKind.SNAPSHOT_AT_RISK else loss
        else -> loss
    }

    private suspend fun isTrialActive(account: Account): Boolean =
        withTimeoutOrNull(LOOKUP_TIMEOUT_MS) { checkTrial.isTrialProvenActive(account) } == true

    /** The one free amount per coin behind Max, the hint and the Reserve page; a coin is missing while unknown. */
    private suspend fun freeAmounts(live: Holdings, base: PremiumAddressState?, today: TodayPrices?, lossOf: LossOf) =
        PremiumCoin.entries.mapNotNull { coin ->
            keptUnits(coin, live, base, today)?.let { kept ->
                freeUnits(coin, live[coin] - kept, lossOf)?.let { coin to it }
            }
        }.toMap()

    /**
     * What the free amount leaves of [coin]: under the new terms the $100 they ask, not the $99 the loss check
     * accepts; under the old terms with both thresholds met, the threshold of the coin cheaper to hold today.
     * Null while unknown: either choice needs both of today's prices.
     */
    private fun keptUnits(
        coin: PremiumCoin,
        live: Holdings,
        base: PremiumAddressState?,
        today: TodayPrices?,
    ): BigInteger? {
        val newTerms = base?.status == ACTIVE
        val bothLegacy = (base?.status ?: LEGACY) == LEGACY && live.meetsBothLegacy()
        if (!newTerms && !bothLegacy) return BigInteger.ZERO
        val prices = today?.prices?.takeIf { known -> known.values.none { it == null } } ?: return null
        if (newTerms) return prices[coin]?.let { PremiumRule.requiredCoins(it) * UNITS_PER_COIN }
        val cheaper = PremiumCoin.entries.minBy { BigDecimal(it.legacyMinimumUnits) * (prices[it] ?: return null) }
        return if (coin == cheaper) coin.legacyMinimumUnits else BigInteger.ZERO
    }

    private fun Holdings.meetsBothLegacy() = PremiumCoin.entries.all { meetsLegacy(it) }

    private data class ChainReads(val phase: ChainPhase, val verified: AddressStatus.Known?, val live: Holdings)

    // A broadcast spend can still move the balances; the RPC nonce gap covers raw broadcasts the kit never saw.
    private suspend fun hasUnsettledSpend(accountId: String, address: String): Boolean {
        if (pendingTransactions.hasUnmined(accountId, address)) return true
        val pending = binanceApi.transactionCount(address, PENDING) ?: return true
        val latest = binanceApi.transactionCount(address, LATEST) ?: return true
        return pending != latest
    }

    private fun snapshotLoss(live: Holdings, delta: Holdings): PremiumLossKind? =
        PremiumLossKind.PROMO_OFF.takeIf {
            PremiumRule.promoStatus(live) == LEGACY && PremiumRule.promoStatus(live + delta) == NONE
        }

    private fun ruleLoss(base: PremiumAddressState, today: TodayPrices): LossOf = { delta ->
        val after = PremiumRule.nextStatus(base, delta, today.day, today)
        when {
            base.status == NONE -> null
            // The old terms need no price: a missing one means they are gone.
            base.status == LEGACY -> PremiumLossKind.LEGACY_GONE.takeIf { after?.status != LEGACY }
            after == null -> PremiumLossKind.UNKNOWN_PRICE
            after.status == NONE -> PremiumLossKind.PREMIUM_OFF
            else -> null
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

    private fun PremiumSpend.delta(sender: String): Holdings {
        val toSender = receiver == null || receiver.equals(sender, ignoreCase = true)
        return Holdings.of(coin, units.negate()) + if (toSender) returned else Holdings.ZERO
    }

    /** Today's 00:00 UTC prices, read once for every step of the search. */
    private class TodayPrices(val day: Long, val prices: Map<PremiumCoin, BigDecimal?>) : DailyPriceSource {
        override suspend fun price(coin: PremiumCoin, dayEpochSeconds: Long): BigDecimal? =
            prices[coin].takeIf { dayEpochSeconds == day }

        companion object {
            suspend fun load(source: DailyPriceSource): TodayPrices {
                val day = PremiumRule.dayStart(Clock.System.now().epochSeconds)
                // A stalled price is a missing one: the rule decides whether the outcome needs it.
                val prices = PremiumCoin.entries.associateWith { coin ->
                    withTimeoutOrNull(LOOKUP_TIMEOUT_MS) { source.price(coin, day) }
                }
                return TodayPrices(day, prices)
            }
        }
    }

    private companion object {
        const val LATEST = "latest"
        const val PENDING = "pending"
        const val CHECK_TIMEOUT_MS = 20_000L

        const val LOOKUP_TIMEOUT_MS = 5_000L
        const val PROMO_PRICE_TIMEOUT_MS = 2_000L
    }
}
