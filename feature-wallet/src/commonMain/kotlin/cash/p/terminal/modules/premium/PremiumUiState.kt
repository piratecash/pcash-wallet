package cash.p.terminal.modules.premium

import cash.p.terminal.premium.domain.reserve.PremiumLossKind
import cash.p.terminal.premium.domain.rule.PremiumCoin
import cash.p.terminal.premium.domain.rule.PremiumRule
import cash.p.terminal.premium.domain.rule.UNITS_PER_COIN
import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode
import kotlin.time.Instant

internal fun BigInteger.toCoins(): BigDecimal = BigDecimal(this).divide(BigDecimal(UNITS_PER_COIN))

internal val PremiumCoin.legacyMinimumCoins: BigDecimal get() = legacyMinimumUnits.toCoins()

internal val PremiumCoin.other: PremiumCoin
    get() = if (this == PremiumCoin.PIRATE) PremiumCoin.COSA else PremiumCoin.PIRATE

/** [usd] is null while the day price is not loaded. */
data class CoinAmount(
    val coin: PremiumCoin,
    val amount: BigDecimal,
    val usd: BigDecimal? = null,
)

/** [start] is null when the trial start is not known on this device. */
data class TrialInfo(
    val walletName: String,
    val daysLeft: Int,
    val start: Instant?,
    val end: Instant,
)

data class PromoCountdown(
    val daysLeft: Int,
    val hoursLeft: Int,
    val approximateDate: Instant,
    val buyUntil: Instant,
    val snapshotBlock: Long,
    val blocksLeft: Long,
)

enum class PremiumNotice { TRIAL_USED, EARLY_TERMS_LOST }

/** One early-terms coin: [free] can be spent without touching the threshold; [held] is null while unread. */
data class EarlyCoin(
    val coin: PremiumCoin,
    val held: BigDecimal?,
    val heldUsd: BigDecimal?,
    val threshold: BigDecimal,
    val thresholdUsd: BigDecimal?,
    val free: BigDecimal,
    val freeUsd: BigDecimal?,
) {
    val meetsThreshold: Boolean get() = held != null && held >= threshold
}

/** [held] is null while the holdings are unknown; [price], [required] and [missing] while the price is not loaded. */
data class TopUpCoin(
    val coin: PremiumCoin,
    val price: BigDecimal?,
    val held: BigDecimal?,
    val heldUsd: BigDecimal?,
    val required: CoinAmount?,
    val missing: CoinAmount?,
)

sealed interface PremiumContent {
    /** Before the snapshot, nothing earned yet: [cosaOption] and [pirateOption] are the old thresholds; [countdown] is null while the chain is unreadable. */
    data class Promo(
        val countdown: PromoCountdown?,
        val cosaOption: CoinAmount,
        val pirateOption: CoinAmount,
        val held: List<CoinAmount>,
    ) : PremiumContent {
        /** How many times the cheapest option is lower than the new terms, null while the price is unknown. */
        val savingsFactor: Int?
            get() = cosaOption.usd?.takeIf { it.signum() > 0 }
                ?.let { PremiumRule.USD_TOTAL.divide(it, 0, RoundingMode.HALF_UP).toInt() }
    }

    /** [maxSpend] is what "Max" fills in, [reserve] what stays on the balance. */
    data class EarlyTerms(
        val pirate: EarlyCoin,
        val cosa: EarlyCoin,
        val maxSpend: List<CoinAmount>,
        val reserve: List<CoinAmount>,
        val returnToNewTerms: List<CoinAmount>,
        val returnToNewTermsUsd: BigDecimal?,
        val reserveEnabled: Boolean,
        val switchToCosa: CoinAmount? = null,
        val countdown: PromoCountdown? = null,
        /** Null while the phase is unknown: neither the promo nor the permanent-loss wording is true. */
        val promo: Boolean? = false,
    ) : PremiumContent {
        val coins: List<EarlyCoin> get() = listOf(pirate, cosa)
    }

    /** [fromAnotherWallet]: the Premium comes from another wallet of the level, not from this wallet's coins. */
    data class NewTermsActive(
        val balances: List<CoinAmount>,
        val fromAnotherWallet: Boolean = false,
    ) : PremiumContent

    data class NewTermsTopUp(
        val coins: List<TopUpCoin>,
        val totalMissingUsd: BigDecimal?,
    ) : PremiumContent
}

/**
 * [priceDate] is the UTC day of the price behind every dollar amount; null means the price is not loaded.
 * [buyOffers] are the coins the bottom buttons offer to buy.
 */
data class PremiumPageState(
    val content: PremiumContent,
    val priceDate: Instant? = null,
    val trial: TrialInfo? = null,
    val notice: PremiumNotice? = null,
    val buyOffers: List<CoinAmount> = emptyList(),
    val canTryFree: Boolean = false,
)

data class ReserveCoin(
    val coin: PremiumCoin,
    val held: BigDecimal,
    val heldUsd: BigDecimal?,
    val reserve: BigDecimal?,
    val free: BigDecimal?,
    val freeUsd: BigDecimal?,
)

data class PremiumReserveState(
    val coins: List<ReserveCoin>,
    val priceDate: Instant?,
    val reserveEnabled: Boolean,
    val warnEnabled: Boolean,
)

/** [approximateDate] is the estimated snapshot date; null once the promo is over. */
data class PremiumConditionsState(
    val snapshotBlock: Long,
    val approximateDate: Instant?,
    val promoActive: Boolean,
)

data class PremiumFunctionsState(
    val hasPremium: Boolean,
    val buyOffers: List<CoinAmount> = emptyList(),
)

enum class PremiumLossOperation { SEND, SWAP }

/**
 * [amount] is the operation amount, [free] the largest amount that loses nothing (null when unknown or unverified).
 * [remaining] is what stays on the balance, [minimum] the coin amount Premium needs.
 * [rebuy] and [otherRebuy] are what has to be bought of each coin to get Premium back (null: nothing),
 * [otherCoinSufficient] tells the other coin already covers its part.
 */
data class PremiumLossSheetState(
    val kind: PremiumLossKind,
    val operation: PremiumLossOperation,
    val coin: PremiumCoin,
    val amount: BigDecimal,
    val free: BigDecimal?,
    val remaining: BigDecimal = BigDecimal.ZERO,
    val minimum: CoinAmount? = null,
    val rebuy: CoinAmount? = null,
    val otherRebuy: CoinAmount? = null,
    val otherCoinSufficient: Boolean = false,
    val snapshotDate: Instant? = null,
    val balanceHidden: Boolean = false,
    val otherBalanceHidden: Boolean = balanceHidden,
    val canChangeAmount: Boolean = true,
) {
    val canSendFree: Boolean get() = free != null && free.signum() > 0
}

/** Loss warning accepted on the swap form: confirm skips asking again only for the same terms and up to [amount]. */
data class AcceptedPremiumLoss(
    val kind: PremiumLossKind,
    val coin: PremiumCoin,
    val amount: BigDecimal,
    val tokenOutId: String,
    val recipient: String?,
) {
    fun covers(sheet: PremiumLossSheetState, tokenOutId: String, recipient: String?): Boolean =
        sheet.kind == kind &&
            sheet.coin == coin &&
            sheet.amount <= amount &&
            tokenOutId == this.tokenOutId &&
            recipient?.takeIf(String::isNotBlank)
                .equals(this.recipient?.takeIf(String::isNotBlank), ignoreCase = true)
}

data class PremiumAmountHintState(
    val free: BigDecimal,
    val reserve: BigDecimal,
    val amountExceedsFree: Boolean,
)
