package cash.p.terminal.premium.domain.rule

import cash.p.terminal.premium.domain.rule.PremiumRule.DAY_SECONDS
import java.math.BigDecimal
import java.math.BigInteger
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

// Port of the scenario harness of premium_reference tests: every block has a UTC day of its own.
internal const val ADDRESS = "0x00000000000000000000000000000000000000aa"
internal const val OTHER = "0x00000000000000000000000000000000000000bb"
internal const val CUTOFF = 1000L
internal const val FINALITY = 20L

internal typealias Prices = Pair<String?, String?>

internal val USUAL: Prices = "0.02" to "0.6"
internal val DOLLAR: Prices = "0.02" to "1"
internal val MISSING: Prices = null to null
internal const val ONE_UNIT = "0.00000001"

internal fun dayOf(block: Long) = block * DAY_SECONDS
internal fun timeOf(block: Long) = dayOf(block) + 3600
internal fun moment(block: Long) = ChainMoment(block, timeOf(block))
internal fun units(coins: String): BigInteger = BigDecimal(coins).movePointRight(8).toBigIntegerExact()
internal fun coins(value: String, minus: String = "0") = BigDecimal(value).subtract(BigDecimal(minus)).toPlainString()
internal fun holdings(pirate: String, cosa: String) = Holdings(units(pirate), units(cosa))

/** One block; it sets the price of its day. Several transfers of a coin in the block are space-separated. */
internal class B(val p: String = "0", val c: String = "0", val price: Prices = USUAL, val block: Long? = null)

// $100 in both coins at PIRATE $0.02 and COSA $1.
internal val BOUGHT = B(p = "5000", c = "100", price = DOLLAR)

/** Prices by UTC day; a day without its own price has the latest earlier one, null marks a day missing. */
internal class FakePrices : DailyPriceSource {
    private val days = PremiumCoin.entries.associateWith { mutableMapOf<Long, String?>() }
    val asked = mutableListOf<Long>()

    fun set(day: Long, prices: Prices) {
        days.getValue(PremiumCoin.PIRATE)[day] = prices.first
        days.getValue(PremiumCoin.COSA)[day] = prices.second
    }

    override suspend fun price(coin: PremiumCoin, dayEpochSeconds: Long): BigDecimal? {
        assertEquals(0, dayEpochSeconds % DAY_SECONDS, "a price is asked only for 00:00 UTC")
        asked += dayEpochSeconds
        val table = days.getValue(coin)
        val value = if (dayEpochSeconds in table) {
            table[dayEpochSeconds]
        } else {
            table.filter { (day, price) -> day < dayEpochSeconds && price != null }.maxByOrNull { it.key }?.value
        }
        return value?.let(::BigDecimal)
    }
}

internal class Scenario(
    snapshot: Pair<String, String> = "0" to "0",
    blocks: List<B> = emptyList(),
    now: Prices = USUAL,
    headGap: Long = 100,
    val cutoff: Long = CUTOFF,
    dayPrices: Map<Long, Prices> = emptyMap(),
) {
    val prices = FakePrices()
    val transfers = mutableListOf<TokenTransfer>()
    var head: Long

    init {
        prices.set(dayOf(cutoff - 100), USUAL)
        add(cutoff - 100, snapshot.first, snapshot.second)
        var current = cutoff
        for (entry in blocks) {
            current = entry.block ?: (current + 1)
            prices.set(dayOf(current), entry.price)
            add(current, entry.p, entry.c)
        }
        head = maxOf(current, cutoff) + headGap
        prices.set(dayOf(head - FINALITY), now)
        dayPrices.forEach { (block, price) -> prices.set(dayOf(block), price) }
    }

    val finalizedBlock get() = head - FINALITY

    fun balancesAt(block: Long): Holdings = PremiumRule.blockDeltas(ADDRESS, transfers.filter { it.block <= block })
        .fold(Holdings.ZERO) { sum, event -> sum + event.delta }

    /** History from the checkpoint (or all of it) up to the explorer's head, which may be above [finalized]. */
    suspend fun check(checkpoint: PremiumAddressState? = null, finalized: Long = finalizedBlock): PremiumRuleResult {
        val from = checkpoint?.historyBlock ?: Long.MIN_VALUE
        return PremiumRule.evaluate(
            checkpoint = checkpoint,
            deltas = PremiumRule.blockDeltas(ADDRESS, transfers.filter { it.block > from }),
            snapshot = moment(cutoff),
            finalized = moment(finalized),
            finalizedBalances = balancesAt(finalized),
            prices = prices,
        )
    }

    suspend fun scan(state: PremiumAddressState, finalized: Long): PremiumRuleResult =
        PremiumRule.scanDays(state, moment(finalized), prices)

    suspend fun state(): PremiumAddressState = check().evaluatedState()

    private fun add(block: Long, pirate: String, cosa: String) {
        transfersOf(PremiumCoin.PIRATE, block, pirate)
        transfersOf(PremiumCoin.COSA, block, cosa)
    }

    private fun transfersOf(coin: PremiumCoin, block: Long, amounts: String) {
        amounts.split(" ").map(::BigDecimal).filter { it.signum() != 0 }.forEach { amount ->
            val (from, to) = if (amount.signum() > 0) OTHER to ADDRESS else ADDRESS to OTHER
            transfers += TokenTransfer(block, timeOf(block), coin, from, to, units(amount.abs().toPlainString()))
        }
    }
}

internal fun PremiumRuleResult.evaluatedState(): PremiumAddressState =
    (this as? PremiumRuleResult.Evaluated)?.state ?: fail("expected a known status, got $this")

internal suspend fun status(
    snapshot: Pair<String, String> = "0" to "0",
    blocks: List<B> = emptyList(),
    now: Prices = USUAL,
    headGap: Long = 100,
    cutoff: Long = CUTOFF,
): PremiumRuleStatus? =
    (Scenario(snapshot, blocks, now, headGap, cutoff).check() as? PremiumRuleResult.Evaluated)?.state?.status

internal fun assertUnknown(result: PremiumRuleResult) =
    assertTrue(result !is PremiumRuleResult.Evaluated, "expected unknown, got $result")
