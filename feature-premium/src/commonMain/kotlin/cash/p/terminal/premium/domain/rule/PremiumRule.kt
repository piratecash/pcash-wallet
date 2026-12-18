package cash.p.terminal.premium.domain.rule

import cash.p.terminal.premium.domain.rule.PremiumRuleStatus.ACTIVE
import cash.p.terminal.premium.domain.rule.PremiumRuleStatus.LEGACY
import cash.p.terminal.premium.domain.rule.PremiumRuleStatus.NONE
import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode

/**
 * Old terms: 10 000 PIRATE or 100 COSA at the snapshot block, lost once both are below at the end of a block.
 * New terms: $100 in each coin at the 00:00 UTC price of the day; once active, only a sale re-checks it.
 */
object PremiumRule {
    const val DAY_SECONDS = 86_400L

    /** What each coin must be worth under the new terms, and both together. */
    val USD_PER_COIN: BigDecimal = BigDecimal(100)
    val USD_TOTAL: BigDecimal = USD_PER_COIN * PremiumCoin.entries.size.toBigDecimal()

    // $100 is asked, $99 is accepted: the two price sources of one day differ by up to 0.72%.
    private val USD_ACCEPTED_UNITS = BigDecimal(99.toBigInteger() * UNITS_PER_COIN)

    /** Every price of a block is the one at 00:00 UTC of its UTC day. */
    fun dayStart(timestamp: Long): Long = timestamp - timestamp % DAY_SECONDS

    /** Before the snapshot is finalized the old thresholds apply to the current balances; nothing is stored. */
    fun promoStatus(balances: Holdings): PremiumRuleStatus = if (balances.meetsLegacy()) LEGACY else NONE

    /** Whole coins worth $100 at [price] (> 0), rounded up. */
    fun requiredCoins(price: BigDecimal): BigInteger =
        USD_PER_COIN.divide(price, 0, RoundingMode.CEILING).toBigInteger()

    fun worthMinimum(units: BigInteger, price: BigDecimal): Boolean = BigDecimal(units) * price >= USD_ACCEPTED_UNITS

    /** Synchronous minimum check against preloaded [prices]; null if any required price is missing. */
    fun bothWorthMinimumSync(holdings: Holdings, prices: Map<PremiumCoin, BigDecimal?>): Boolean? {
        if (!holdings.bothPositive()) return false
        // Check every coin's price so a missing price yields unknown even if the other coin already fails.
        return PremiumCoin.entries
            .map { coin -> worthMinimum(holdings[coin], prices[coin] ?: return null) }
            .all { it }
    }

    /** Net change of the address per block; a same-block sell and buy-back nets out. */
    fun blockDeltas(address: String, transfers: List<TokenTransfer>): List<BlockDelta> =
        transfers.groupBy { it.block }.map { (block, rows) ->
            BlockDelta(block, rows.first().timestamp, rows.map { it.deltaFor(address) }.sum())
        }

    /**
     * Replays [deltas] in (checkpoint block, finalized block] from [checkpoint], or the whole history from
     * the snapshot when there is none. Deltas above the finalized block are ignored.
     * Only for a finalized snapshot; before that it is [promoStatus].
     */
    suspend fun evaluate(
        checkpoint: PremiumAddressState?,
        deltas: List<BlockDelta>,
        snapshot: ChainMoment,
        finalized: ChainMoment,
        finalizedBalances: Holdings,
        prices: DailyPriceSource,
    ): PremiumRuleResult {
        if (checkpoint != null && finalized.block < checkpoint.historyBlock) return PremiumRuleResult.HistoryMismatch
        val settled = deltas.filter { it.block <= finalized.block }.sortedBy { it.block }
        val start = checkpoint?.atHistoryBlock() ?: coldStart(settled, snapshot)
        val events = settled.filter { it.block > start.historyBlock }
        // A gap in the history must never become an irreversible loss of the old terms.
        if (start.holdings + events.map { it.delta }.sum() != finalizedBalances) {
            return PremiumRuleResult.HistoryMismatch
        }
        val finalizedDay = dayStart(finalized.timestamp)
        return evaluated(finalized.block) {
            events.fold(start) { state, event ->
                val day = dayStart(event.timestamp)
                state.scanThrough(day, prices).advance(event.delta, day, prices)
            }.scanThrough(finalizedDay, prices)
                .let { it.copy(historyBlock = finalized.block, historyDay = finalizedDay, historyStatus = it.status) }
        }
    }

    /** Price-only check of a state whose balances did not change: the history cursor stays. */
    suspend fun scanDays(
        state: PremiumAddressState,
        finalized: ChainMoment,
        prices: DailyPriceSource,
    ): PremiumRuleResult = evaluated(finalized.block) { state.scanThrough(dayStart(finalized.timestamp), prices) }

    /** One block landing on [day]; null when a price the outcome depends on is missing. */
    suspend fun nextStatus(
        state: PremiumAddressState,
        delta: Holdings,
        day: Long,
        prices: DailyPriceSource,
    ): PremiumAddressState? = try {
        state.advance(delta, day, prices)
    } catch (_: MissingPrice) {
        null
    }

    private suspend fun evaluated(asOfBlock: Long, replay: suspend () -> PremiumAddressState): PremiumRuleResult = try {
        PremiumRuleResult.Evaluated(replay(), asOfBlock)
    } catch (missing: MissingPrice) {
        PremiumRuleResult.PriceMissing(missing.coin, missing.day)
    }

    internal fun coldStart(settled: List<BlockDelta>, snapshot: ChainMoment): PremiumAddressState {
        val holdings = settled.filter { it.block <= snapshot.block }.map { it.delta }.sum()
        val status = promoStatus(holdings)
        val snapshotDay = dayStart(snapshot.timestamp)
        return PremiumAddressState(
            historyBlock = snapshot.block,
            historyDay = snapshotDay,
            historyStatus = status,
            holdings = holdings,
            // One day back, so that the snapshot day itself is scanned.
            lastScannedDay = snapshotDay - DAY_SECONDS,
            status = status,
            activatedDay = null,
            legacyLost = false,
        )
    }

    // A day scan changes only NONE to ACTIVE, so a differing status means no activation day at the history block.
    private fun PremiumAddressState.atHistoryBlock() = copy(
        status = historyStatus,
        lastScannedDay = historyDay,
        activatedDay = activatedDay.takeIf { status == historyStatus },
    )

    private suspend fun PremiumAddressState.scanThrough(day: Long, prices: DailyPriceSource): PremiumAddressState {
        if (day <= lastScannedDay) return this
        if (status == NONE && holdings.bothPositive()) {
            for (scanned in lastScannedDay + DAY_SECONDS..day step DAY_SECONDS) {
                if (bothWorthMinimum(holdings, scanned, prices)) {
                    return copy(status = ACTIVE, activatedDay = scanned, lastScannedDay = day)
                }
            }
        }
        return copy(lastScannedDay = day)
    }

    private suspend fun PremiumAddressState.advance(
        delta: Holdings,
        day: Long,
        prices: DailyPriceSource,
    ): PremiumAddressState {
        val after = holdings + delta
        val next = when (status) {
            LEGACY -> when {
                after.meetsLegacy() -> LEGACY
                bothWorthMinimum(after, day, prices) -> ACTIVE
                else -> NONE
            }
            ACTIVE -> if (delta.hasDecrease() && !bothWorthMinimum(after, day, prices)) NONE else ACTIVE
            NONE -> if (delta.hasIncrease() && bothWorthMinimum(after, day, prices)) ACTIVE else NONE
        }
        if (next == status) return copy(holdings = after)
        return copy(
            holdings = after,
            status = next,
            activatedDay = day.takeIf { status == NONE },
            legacyLost = legacyLost || status == LEGACY,
        )
    }

    private suspend fun bothWorthMinimum(holdings: Holdings, day: Long, prices: DailyPriceSource): Boolean {
        // A zero balance never reaches the minimum, so it must not depend on price availability.
        if (!holdings.bothPositive()) return false
        val dayPrices = PremiumCoin.entries.associateWith { coin -> prices.require(coin, day) }
        return bothWorthMinimumSync(holdings, dayPrices) == true
    }

    private suspend fun DailyPriceSource.require(coin: PremiumCoin, day: Long): BigDecimal =
        price(coin, day) ?: throw MissingPrice(coin, day)

    private fun TokenTransfer.deltaFor(address: String): Holdings {
        var change = BigInteger.ZERO
        if (to.equals(address, ignoreCase = true)) change += units
        if (from.equals(address, ignoreCase = true)) change -= units
        return Holdings.of(coin, change)
    }

    private fun List<Holdings>.sum() = fold(Holdings.ZERO, Holdings::plus)

    private fun Holdings.hasIncrease() = pirate.signum() > 0 || cosa.signum() > 0

    private class MissingPrice(val coin: PremiumCoin, val day: Long) : Exception()
}
