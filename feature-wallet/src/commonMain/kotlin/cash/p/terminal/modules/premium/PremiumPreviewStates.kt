package cash.p.terminal.modules.premium

import cash.p.terminal.premium.domain.reserve.PremiumLossKind
import cash.p.terminal.premium.domain.rule.PremiumCoin
import cash.p.terminal.core.managers.NumberFormatter
import io.horizontalsystems.core.ILanguageManager
import java.math.BigDecimal
import java.util.Locale
import kotlin.time.Instant

fun previewPremiumFormatter(): PremiumFormatter = PremiumFormatter(previewNumberFormatter())

internal fun previewNumberFormatter() = NumberFormatter(
    object : ILanguageManager {
        override val currentLanguage = "en"
        override var currentLocaleTag = "en"
        override var currentLocale: Locale = Locale.US
    }
)

/** One state per screen variant: shared by the @Previews and by screenshot tests of other modules. */
object PremiumPreviewStates {
    private fun bd(value: String) = BigDecimal(value)

    private val priceDate = Instant.parse("2026-12-07T00:00:00Z")
    private val snapshotDate = Instant.parse("2027-01-01T00:00:00Z")

    private val countdown = PromoCountdown(
        daysLeft = 23,
        hoursLeft = 12,
        approximateDate = snapshotDate,
        buyUntil = Instant.parse("2026-12-30T00:00:00Z"),
        snapshotBlock = 142_625_000,
        blocksLeft = 4_512_550,
    )

    private val cosaOption = CoinAmount(PremiumCoin.COSA, bd("100"), bd("37.84"))
    private val pirateOption = CoinAmount(PremiumCoin.PIRATE, bd("10000"), bd("200"))
    private val trial = TrialInfo(
        walletName = "Main wallet",
        daysLeft = 12,
        start = Instant.parse("2026-11-20T00:00:00Z"),
        end = Instant.parse("2026-12-20T00:00:00Z"),
    )

    private val promo = PremiumContent.Promo(
        countdown = countdown,
        cosaOption = cosaOption,
        pirateOption = pirateOption,
        held = listOf(CoinAmount(PremiumCoin.COSA, bd("0")), CoinAmount(PremiumCoin.PIRATE, bd("0"))),
    )

    val promoNone = PremiumPageState(
        content = promo,
        priceDate = priceDate,
        buyOffers = listOf(cosaOption, pirateOption),
        canTryFree = true,
    )

    val promoTrial = promoNone.copy(trial = trial, canTryFree = false)

    val promoTrialUsed = promoNone.copy(notice = PremiumNotice.TRIAL_USED, canTryFree = false)

    val promoPriceNotLoaded = PremiumPageState(
        content = promo.copy(
            cosaOption = cosaOption.copy(usd = null),
            pirateOption = pirateOption.copy(usd = null),
        ),
        buyOffers = listOf(cosaOption.copy(usd = null), pirateOption.copy(usd = null)),
    )

    private val newTermsCosa = CoinAmount(PremiumCoin.COSA, bd("265"), bd("100"))
    private val newTermsPirate = CoinAmount(PremiumCoin.PIRATE, bd("5000"), bd("100"))

    private fun earlyCoin(
        coin: PremiumCoin, held: String, heldUsd: String, threshold: String, thresholdUsd: String,
        free: String, freeUsd: String,
    ) = EarlyCoin(
        coin, bd(held), bd(heldUsd), bd(threshold), bd(thresholdUsd), bd(free), bd(freeUsd),
    )

    val earlyPirateOnly = PremiumPageState(
        content = PremiumContent.EarlyTerms(
            pirate = earlyCoin(PremiumCoin.PIRATE, "12400", "248", "10000", "200", "2400", "48"),
            cosa = earlyCoin(PremiumCoin.COSA, "0", "0", "100", "37.84", "0", "0"),
            maxSpend = listOf(CoinAmount(PremiumCoin.PIRATE, bd("2400"))),
            reserve = listOf(CoinAmount(PremiumCoin.PIRATE, bd("10000"))),
            returnToNewTerms = listOf(newTermsCosa),
            returnToNewTermsUsd = bd("100"),
            reserveEnabled = true,
            switchToCosa = cosaOption,
        ),
        priceDate = priceDate,
    )

    val earlyCosaOnly = PremiumPageState(
        content = PremiumContent.EarlyTerms(
            pirate = earlyCoin(PremiumCoin.PIRATE, "0", "0", "10000", "200", "0", "0"),
            cosa = earlyCoin(PremiumCoin.COSA, "118", "44.65", "100", "37.84", "18", "6.81"),
            maxSpend = listOf(CoinAmount(PremiumCoin.COSA, bd("18"))),
            reserve = listOf(CoinAmount(PremiumCoin.COSA, bd("100"))),
            returnToNewTerms = listOf(newTermsPirate, newTermsCosa.copy(amount = bd("147"), usd = bd("55.62"))),
            returnToNewTermsUsd = bd("155.62"),
            reserveEnabled = true,
        ),
        priceDate = priceDate,
    )

    val earlyBoth = PremiumPageState(
        content = PremiumContent.EarlyTerms(
            pirate = earlyCoin(PremiumCoin.PIRATE, "15000", "300", "10000", "200", "5000", "100"),
            cosa = earlyCoin(PremiumCoin.COSA, "140", "52.98", "100", "37.84", "40", "15.14"),
            maxSpend = listOf(
                CoinAmount(PremiumCoin.COSA, bd("40")),
                CoinAmount(PremiumCoin.PIRATE, bd("15000")),
            ),
            reserve = listOf(CoinAmount(PremiumCoin.COSA, bd("100"))),
            returnToNewTerms = emptyList(),
            returnToNewTermsUsd = null,
            reserveEnabled = true,
        ),
        priceDate = priceDate,
    )

    private fun topUpCoin(coin: PremiumCoin, held: String, heldUsd: String, required: CoinAmount, missing: CoinAmount) =
        TopUpCoin(
            coin, bd(if (coin == PremiumCoin.PIRATE) "0.02" else "0.3784"), bd(held), bd(heldUsd), required, missing,
        )

    private val topUpContent = PremiumContent.NewTermsTopUp(
        coins = listOf(
            topUpCoin(
                PremiumCoin.PIRATE, "3200", "64", newTermsPirate,
                CoinAmount(PremiumCoin.PIRATE, bd("1800"), bd("36")),
            ),
            topUpCoin(
                PremiumCoin.COSA, "40", "15.14", newTermsCosa,
                CoinAmount(PremiumCoin.COSA, bd("225"), bd("84.86")),
            ),
        ),
        totalMissingUsd = bd("120.86"),
    )

    val topUp = PremiumPageState(
        content = topUpContent,
        priceDate = priceDate,
        buyOffers = topUpContent.coins.mapNotNull { it.missing },
    )

    val topUpEarlyTermsLost = topUp.copy(notice = PremiumNotice.EARLY_TERMS_LOST)

    val topUpTrial = topUp.copy(trial = trial.copy(end = Instant.parse("2027-01-10T00:00:00Z")))

    val topUpPriceNotLoaded = PremiumPageState(
        content = PremiumContent.NewTermsTopUp(
            coins = listOf(
                TopUpCoin(PremiumCoin.PIRATE, null, bd("3200"), null, null, null),
                TopUpCoin(PremiumCoin.COSA, null, bd("40"), null, null, null),
            ),
            totalMissingUsd = null,
        ),
    )

    val newTermsActive = PremiumPageState(
        content = PremiumContent.NewTermsActive(
            listOf(
                CoinAmount(PremiumCoin.PIRATE, bd("7500"), bd("150")),
                CoinAmount(PremiumCoin.COSA, bd("300"), bd("113.52")),
            )
        ),
        priceDate = priceDate,
    )

    val newTermsActiveFromAnotherWallet = newTermsActive.copy(
        content = (newTermsActive.content as PremiumContent.NewTermsActive).copy(fromAnotherWallet = true),
    )

    val earlyBothPromo = earlyBoth.copy(
        content = (earlyBoth.content as PremiumContent.EarlyTerms).copy(promo = true),
    )

    val reserve = PremiumReserveState(
        coins = listOf(
            ReserveCoin(PremiumCoin.PIRATE, bd("7500"), bd("150"), bd("5000"), bd("2500"), bd("50")),
            ReserveCoin(PremiumCoin.COSA, bd("300"), bd("113.52"), bd("265"), bd("35"), bd("13.24")),
        ),
        priceDate = priceDate,
        reserveEnabled = true,
        warnEnabled = true,
    )

    val reserveNoPrice = PremiumReserveState(
        coins = listOf(
            ReserveCoin(PremiumCoin.PIRATE, bd("7500"), null, null, null, null),
            ReserveCoin(PremiumCoin.COSA, bd("300"), null, null, null, null),
        ),
        priceDate = null,
        reserveEnabled = true,
        warnEnabled = false,
    )

    val conditionsPromo = PremiumConditionsState(142_625_000, snapshotDate, promoActive = true)
    val conditionsAfterPromo = PremiumConditionsState(142_625_000, snapshotDate, promoActive = false)

    val functionsWithoutPremium =
        PremiumFunctionsState(hasPremium = false, buyOffers = listOf(cosaOption, pirateOption))
    val functionsActive = PremiumFunctionsState(hasPremium = true)

    private val minimumPirate = CoinAmount(PremiumCoin.PIRATE, bd("5000"), bd("100"))

    val lossPremiumOffSend = PremiumLossSheetState(
        kind = PremiumLossKind.PREMIUM_OFF,
        operation = PremiumLossOperation.SEND,
        coin = PremiumCoin.PIRATE,
        amount = bd("7500"),
        free = bd("2500"),
        minimum = minimumPirate,
        rebuy = minimumPirate,
        otherCoinSufficient = true,
    )

    val lossPremiumOffSwap = lossPremiumOffSend.copy(operation = PremiumLossOperation.SWAP)

    val lossLegacyGoneSend = PremiumLossSheetState(
        kind = PremiumLossKind.LEGACY_GONE,
        operation = PremiumLossOperation.SEND,
        coin = PremiumCoin.COSA,
        amount = bd("118"),
        free = bd("18"),
        minimum = CoinAmount(PremiumCoin.COSA, bd("100")),
    )

    val lossLegacyGoneSwap = lossLegacyGoneSend.copy(operation = PremiumLossOperation.SWAP)

    val lossPromoOff = PremiumLossSheetState(
        kind = PremiumLossKind.PROMO_OFF,
        operation = PremiumLossOperation.SEND,
        coin = PremiumCoin.PIRATE,
        amount = bd("4800"),
        free = bd("2400"),
        remaining = bd("7600"),
        minimum = CoinAmount(PremiumCoin.PIRATE, bd("10000")),
        rebuy = CoinAmount(PremiumCoin.PIRATE, bd("2400")),
        snapshotDate = snapshotDate,
    )

    val lossSnapshotAtRisk = lossPromoOff.copy(kind = PremiumLossKind.SNAPSHOT_AT_RISK)

    val lossUnknownPrice = PremiumLossSheetState(
        kind = PremiumLossKind.UNKNOWN_PRICE,
        operation = PremiumLossOperation.SEND,
        coin = PremiumCoin.PIRATE,
        amount = bd("7500"),
        free = null,
    )

    val lossUnverified = lossUnknownPrice.copy(kind = PremiumLossKind.UNVERIFIED)

    val hintExceeds = PremiumAmountHintState(free = bd("2500"), reserve = bd("5000"), amountExceedsFree = true)
    val hintWithin = hintExceeds.copy(amountExceedsFree = false)
}
