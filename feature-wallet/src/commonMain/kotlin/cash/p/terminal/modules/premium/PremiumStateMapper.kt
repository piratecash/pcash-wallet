package cash.p.terminal.modules.premium

import cash.p.terminal.network.pirate.domain.enity.PremiumAccountEligibility
import cash.p.terminal.network.pirate.domain.enity.TrialPremiumResult
import cash.p.terminal.premium.data.config.PremiumConfig
import cash.p.terminal.premium.domain.reserve.PremiumReserveCheck
import cash.p.terminal.premium.domain.rule.Holdings
import cash.p.terminal.premium.domain.rule.PremiumCoin
import cash.p.terminal.premium.domain.rule.PremiumRuleStatus
import cash.p.terminal.premium.domain.status.PremiumOverview
import cash.p.terminal.premium.domain.status.PromoCountdownInputs
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.premium_demo_activated
import cash.p.terminal.resources.premium_demo_activation_error_backup
import cash.p.terminal.resources.premium_demo_activation_error_watch_account
import cash.p.terminal.resources.premium_demo_activation_error_wrong_type
import cash.p.terminal.resources.premium_demo_activation_failed
import cash.p.terminal.resources.premium_demo_expired
import org.jetbrains.compose.resources.StringResource
import java.math.BigDecimal
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

private const val HOUR_MILLIS = 3_600_000L
private const val DAY_MILLIS = 86_400_000L

/** The promo end is an estimate, so buying is advised this long before it. */
private val BUY_BEFORE_MARGIN = 1.days

internal fun PremiumOverview.toPageState(
    accountName: String,
    reserveEnabled: Boolean,
    now: Instant,
    hasLevelPremium: Boolean = false,
    eligibleForPremium: Boolean = true,
    reserveCheck: PremiumReserveCheck? = null,
): PremiumPageState {
    val trial = trialInfo(accountName, now)
    val content = content(reserveEnabled, premiumFromAnotherWallet = hasLevelPremium && trial == null, reserveCheck)
    return PremiumPageState(
        content = content,
        priceDate = priceDate(),
        trial = trial,
        notice = notice(content),
        buyOffers = buyOffers(content),
        canTryFree = eligibleForPremium && canTryFree(content),
    )
}

/** The trial is offered to no Premium wallet whose trial was never started; the caller adds eligibility. */
private fun PremiumOverview.canTryFree(content: PremiumContent): Boolean =
    trial == null && (content is PremiumContent.Promo || content is PremiumContent.NewTermsTopUp)

internal class TrialMessage(val text: StringResource, val success: Boolean)

internal fun TrialPremiumResult.toMessage(): TrialMessage? = when (this) {
    is TrialPremiumResult.DemoActive -> TrialMessage(Res.string.premium_demo_activated, success = true)
    TrialPremiumResult.DemoExpired -> TrialMessage(Res.string.premium_demo_expired, success = false)
    is TrialPremiumResult.DemoError -> TrialMessage(
        when (premiumAccountEligibility) {
            PremiumAccountEligibility.NO_BACKUP -> Res.string.premium_demo_activation_error_backup
            PremiumAccountEligibility.WATCH_ACCOUNT -> Res.string.premium_demo_activation_error_watch_account
            PremiumAccountEligibility.WRONG_TYPE -> Res.string.premium_demo_activation_error_wrong_type
            PremiumAccountEligibility.ELIGIBLE, null -> Res.string.premium_demo_activation_failed
        },
        success = false,
    )
    else -> null
}

/** Held and free come from one reserve check, the numbers Max and the hint use; free is missing while unknown. */
internal fun PremiumOverview.toReserveState(
    check: PremiumReserveCheck?,
    reserveEnabled: Boolean,
    warnEnabled: Boolean,
) = PremiumReserveState(
    coins = PremiumCoin.entries.map { coin ->
        val held = check?.live?.get(coin)?.toCoins() ?: held(coin)
        val reserve = today.requiredCoins(coin)?.toBigDecimal()
        val coinFree = check?.free?.get(coin)?.toCoins()
        ReserveCoin(coin, held, usd(held, coin), reserve, coinFree, coinFree?.let { usd(it, coin) })
    },
    priceDate = priceDate(),
    reserveEnabled = reserveEnabled,
    warnEnabled = warnEnabled,
)

internal fun PremiumOverview.toConditionsState() = PremiumConditionsState(
    snapshotBlock = PremiumConfig.SNAPSHOT_BLOCK,
    approximateDate = countdown?.toPromoCountdown()?.approximateDate,
    promoActive = beforeSnapshot == true,
)

internal fun PremiumPageState.toFunctionsState(hasPremium: Boolean) =
    PremiumFunctionsState(hasPremium = hasPremium, buyOffers = if (hasPremium) emptyList() else buyOffers)

private fun PremiumOverview.content(
    reserveEnabled: Boolean,
    premiumFromAnotherWallet: Boolean,
    reserveCheck: PremiumReserveCheck?,
): PremiumContent = when {
    status == PremiumRuleStatus.LEGACY -> earlyTerms(reserveEnabled, reserveCheck)
    status == PremiumRuleStatus.ACTIVE || premiumFromAnotherWallet ->
        PremiumContent.NewTermsActive(
            PremiumCoin.entries.map(::coinAmount),
            fromAnotherWallet = status != PremiumRuleStatus.ACTIVE,
        )
    beforeSnapshot == true -> promo()
    else -> topUp()
}

private fun PremiumOverview.promo(): PremiumContent.Promo {
    val options = PremiumCoin.entries.associateWith { coin ->
        CoinAmount(coin, coin.legacyMinimumCoins, usd(coin.legacyMinimumCoins, coin))
    }
    return PremiumContent.Promo(
        countdown = countdown?.toPromoCountdown(),
        cosaOption = options.getValue(PremiumCoin.COSA),
        pirateOption = options.getValue(PremiumCoin.PIRATE),
        held = listOf(PremiumCoin.COSA, PremiumCoin.PIRATE).map(::coinAmount),
    )
}

private fun PremiumOverview.earlyTerms(
    reserveEnabled: Boolean,
    reserveCheck: PremiumReserveCheck?,
): PremiumContent.EarlyTerms {
    val pirate = earlyCoin(PremiumCoin.PIRATE)
    val cosa = earlyCoin(PremiumCoin.COSA)
    val met = listOf(pirate, cosa).filter { it.meetsThreshold }
    val (maxSpend, reserve) = if (met.size == 2) {
        maxSpendAndReserve(reserveCheck)
    } else {
        val only = met.firstOrNull() ?: pirate
        listOf(CoinAmount(only.coin, only.free)) to listOf(CoinAmount(only.coin, only.threshold))
    }
    val toNewTerms = missingForNewTerms()
    return PremiumContent.EarlyTerms(
        pirate = pirate,
        cosa = cosa,
        maxSpend = maxSpend,
        reserve = reserve,
        returnToNewTerms = toNewTerms.orEmpty(),
        returnToNewTermsUsd = toNewTerms?.totalUsd(),
        reserveEnabled = reserveEnabled,
        switchToCosa = switchToCosa(met),
        countdown = countdown?.takeIf { beforeSnapshot == true }?.toPromoCountdown(),
        promo = beforeSnapshot,
    )
}

/**
 * What Max fills in is the reserve check's free amount, as in Send and Swap; empty while unknown.
 * The reserved coin comes first: "Max fills in 40 COSA and all 15 000 PIRATE".
 */
private fun PremiumOverview.maxSpendAndReserve(check: PremiumReserveCheck?): Pair<List<CoinAmount>, List<CoinAmount>> {
    val held = check?.live ?: holdings ?: Holdings.ZERO
    val free = PremiumCoin.entries.mapNotNull { coin -> check?.free?.get(coin)?.let { coin to it } }
        .sortedBy { (coin, units) -> units >= held[coin] }
    return free.map { (coin, units) -> CoinAmount(coin, units.toCoins()) } to
        free.map { (coin, units) -> CoinAmount(coin, (held[coin] - units).toCoins()) }.filter { it.amount.signum() > 0 }
}

private fun PremiumOverview.switchToCosa(met: List<EarlyCoin>): CoinAmount? {
    if (met.singleOrNull()?.coin != PremiumCoin.PIRATE) return null
    val toBuy = PremiumCoin.COSA.legacyMinimumCoins - (knownUnits(PremiumCoin.COSA)?.toCoins() ?: return null)
    return CoinAmount(PremiumCoin.COSA, toBuy, usd(toBuy, PremiumCoin.COSA)).takeIf { it.usd != null }
}

private fun PremiumOverview.earlyCoin(coin: PremiumCoin): EarlyCoin {
    val held = knownUnits(coin)?.toCoins()
    val threshold = coin.legacyMinimumCoins
    val free = held?.let { (it - threshold).max(BigDecimal.ZERO) } ?: BigDecimal.ZERO
    return EarlyCoin(coin, held, held?.let { usd(it, coin) }, threshold, usd(threshold, coin), free, usd(free, coin))
}

private fun PremiumOverview.topUp(): PremiumContent.NewTermsTopUp {
    val coins = PremiumCoin.entries.map { coin ->
        val required = today.requiredCoins(coin)?.toBigDecimal()
        val missing = missingCoinAmount(coin)
        val held = knownUnits(coin)?.toCoins()
        TopUpCoin(
            coin = coin,
            price = today.prices[coin],
            held = held,
            heldUsd = held?.let { usd(it, coin) },
            required = required?.let { CoinAmount(coin, it, usd(it, coin)) },
            missing = missing,
        )
    }
    val missing = coins.map { it.missing }
    return PremiumContent.NewTermsTopUp(
        coins = coins,
        totalMissingUsd = if (missing.any { it == null }) null else missing.filterNotNull().totalUsd(),
    )
}

/** Known holdings are missing while the address could not be read; a wallet without an address has none to read. */
internal val PremiumOverview.holdingsUnknown: Boolean get() = address != null && holdings == null

/** Coins to buy for the new terms, null while a price is unknown; a coin that already meets them is left out. */
private fun PremiumOverview.missingForNewTerms(): List<CoinAmount>? {
    val missing = PremiumCoin.entries.map { missingCoinAmount(it) }
    return if (missing.any { it == null }) null else missing.filterNotNull().filter { it.amount.signum() > 0 }
}

private fun PremiumOverview.missingCoinAmount(coin: PremiumCoin): CoinAmount? {
    val missing = today.missingCoins(coin, knownUnits(coin) ?: return null)?.toBigDecimal() ?: return null
    return CoinAmount(coin, missing, usd(missing, coin))
}

/** Nothing is offered while the holdings are unknown: a missing amount computed from "holds nothing" would be wrong. */
private fun PremiumOverview.buyOffers(content: PremiumContent): List<CoinAmount> = when {
    holdings == null -> emptyList()
    else -> offersFor(content)
}

private fun PremiumOverview.offersFor(content: PremiumContent): List<CoinAmount> = when (content) {
    is PremiumContent.Promo -> listOf(content.cosaOption, content.pirateOption).map { option ->
        val toBuy = option.coin.legacyShortfallUnits(units(option.coin)).toCoins()
        CoinAmount(option.coin, toBuy, usd(toBuy, option.coin))
    }
    is PremiumContent.NewTermsTopUp -> content.coins.mapNotNull { it.missing }.filter { it.amount.signum() > 0 }
    is PremiumContent.EarlyTerms, is PremiumContent.NewTermsActive -> emptyList()
}

private fun PremiumOverview.notice(content: PremiumContent): PremiumNotice? = when {
    legacyLost -> PremiumNotice.EARLY_TERMS_LOST
    trial?.used == true && (content is PremiumContent.Promo || content is PremiumContent.NewTermsTopUp) ->
        PremiumNotice.TRIAL_USED
    else -> null
}

/** The stored days count from the last check; the trial start is not stored. */
private fun PremiumOverview.trialInfo(accountName: String, now: Instant): TrialInfo? {
    val view = trial?.takeUnless { it.used } ?: return null
    val checkedAt = Instant.fromEpochMilliseconds(view.checkedAtMillis)
    val daysLeft = view.daysLeft - ((now - checkedAt).inWholeMilliseconds / DAY_MILLIS).toInt()
    if (daysLeft <= 0) return null
    return TrialInfo(accountName, daysLeft, start = null, end = checkedAt + view.daysLeft.days)
}

private fun PromoCountdownInputs.toPromoCountdown(): PromoCountdown {
    val blocksLeft = (snapshotBlock - headBlock).coerceAtLeast(0)
    val leftMillis = blocksLeft * averageBlockMillis
    val approximate = Instant.fromEpochMilliseconds(approximateSnapshotMillis)
    return PromoCountdown(
        daysLeft = (leftMillis / DAY_MILLIS).toInt(),
        hoursLeft = (leftMillis % DAY_MILLIS / HOUR_MILLIS).toInt(),
        approximateDate = approximate,
        buyUntil = approximate - BUY_BEFORE_MARGIN,
        snapshotBlock = snapshotBlock,
        blocksLeft = blocksLeft,
    )
}

private fun PremiumOverview.priceDate(): Instant? =
    today.takeIf { it.prices.values.any { price -> price != null } }
        ?.let { Instant.fromEpochSeconds(it.dayEpochSeconds) }

private fun PremiumOverview.units(coin: PremiumCoin) = (holdings ?: Holdings.ZERO)[coin]

/** Null while the address or this coin's balance could not be read. */
private fun PremiumOverview.knownUnits(coin: PremiumCoin) = holdings?.takeIf { coin != unreadCoin }?.get(coin)

private fun PremiumOverview.held(coin: PremiumCoin): BigDecimal = units(coin).toCoins()

private fun PremiumOverview.coinAmount(coin: PremiumCoin) = CoinAmount(coin, held(coin), usd(held(coin), coin))

private fun PremiumOverview.usd(amount: BigDecimal, coin: PremiumCoin): BigDecimal? =
    today.prices[coin]?.let { amount * it }

private fun List<CoinAmount>.totalUsd(): BigDecimal? {
    val usds = mapNotNull { it.usd }
    return if (usds.size == size) usds.fold(BigDecimal.ZERO, BigDecimal::add) else null
}
