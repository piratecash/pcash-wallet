package cash.p.terminal.premium.domain.rule

import cash.p.terminal.premium.data.config.PremiumConfig
import java.math.BigInteger

/** Base units (8 decimals) per whole coin of both BEP-20 tokens. */
val UNITS_PER_COIN: BigInteger = BigInteger.TEN.pow(8)

enum class PremiumCoin(legacyMinimumCoins: Int, val contract: String) {
    PIRATE(PremiumConfig.MIN_PREMIUM_AMOUNT_PIRATE, PremiumConfig.PIRATE_CONTRACT_ADDRESS),
    COSA(PremiumConfig.MIN_PREMIUM_AMOUNT_COSANTA, PremiumConfig.COSANTA_CONTRACT_ADDRESS);

    val legacyMinimumUnits: BigInteger = legacyMinimumCoins.toBigInteger() * UNITS_PER_COIN

    /** Units still to buy for this coin's old threshold, which alone grants Premium before the snapshot. */
    fun legacyShortfallUnits(heldUnits: BigInteger): BigInteger =
        (legacyMinimumUnits - heldUnits.max(BigInteger.ZERO)).max(BigInteger.ZERO)
}

enum class PremiumRuleStatus { LEGACY, ACTIVE, NONE }

/** Base units of both coins: balances or the net change of one block. */
data class Holdings(val pirate: BigInteger, val cosa: BigInteger) {
    operator fun get(coin: PremiumCoin): BigInteger = when (coin) {
        PremiumCoin.PIRATE -> pirate
        PremiumCoin.COSA -> cosa
    }

    operator fun plus(other: Holdings) = Holdings(pirate + other.pirate, cosa + other.cosa)

    operator fun minus(other: Holdings) = Holdings(pirate - other.pirate, cosa - other.cosa)

    fun meetsLegacy(coin: PremiumCoin): Boolean = this[coin] >= coin.legacyMinimumUnits

    fun meetsLegacy(): Boolean = PremiumCoin.entries.any { meetsLegacy(it) }

    fun bothPositive(): Boolean = pirate.signum() > 0 && cosa.signum() > 0

    fun hasDecrease(): Boolean = pirate.signum() < 0 || cosa.signum() < 0

    companion object {
        val ZERO = Holdings(BigInteger.ZERO, BigInteger.ZERO)

        fun of(coin: PremiumCoin, units: BigInteger): Holdings = when (coin) {
            PremiumCoin.PIRATE -> Holdings(units, BigInteger.ZERO)
            PremiumCoin.COSA -> Holdings(BigInteger.ZERO, units)
        }
    }
}

data class ChainMoment(val block: Long, val timestamp: Long)

data class TokenTransfer(
    val block: Long,
    val timestamp: Long,
    val coin: PremiumCoin,
    val from: String,
    val to: String,
    val units: BigInteger,
)

data class BlockDelta(val block: Long, val timestamp: Long, val delta: Holdings)

/**
 * Rule state of one address. `history*` and [holdings] are exact at [historyBlock] and move only
 * when a transfer history suffix is applied; a day scan moves only [lastScannedDay], [status] and [activatedDay].
 */
data class PremiumAddressState(
    val historyBlock: Long,
    val historyDay: Long,
    val historyStatus: PremiumRuleStatus,
    val holdings: Holdings,
    val lastScannedDay: Long,
    val status: PremiumRuleStatus,
    val activatedDay: Long?,
    val legacyLost: Boolean,
) {
    val legacyPirateOk: Boolean
        get() = status == PremiumRuleStatus.LEGACY && holdings.meetsLegacy(PremiumCoin.PIRATE)

    val legacyCosaOk: Boolean
        get() = status == PremiumRuleStatus.LEGACY && holdings.meetsLegacy(PremiumCoin.COSA)
}

sealed interface PremiumRuleResult {
    data class Evaluated(val state: PremiumAddressState, val asOfBlock: Long) : PremiumRuleResult

    /** Unknown: a day the outcome depends on has no price. */
    data class PriceMissing(val coin: PremiumCoin, val day: Long) : PremiumRuleResult

    /** Unknown: the checkpoint plus the history does not add up to the finalized balances. */
    data object HistoryMismatch : PremiumRuleResult
}
