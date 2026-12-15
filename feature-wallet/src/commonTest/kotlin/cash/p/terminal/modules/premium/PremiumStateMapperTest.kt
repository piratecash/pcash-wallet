package cash.p.terminal.modules.premium

import cash.p.terminal.premium.domain.reserve.PremiumReserveCheck
import cash.p.terminal.premium.domain.rule.Holdings
import cash.p.terminal.premium.domain.rule.PremiumCoin
import cash.p.terminal.premium.domain.rule.PremiumRuleStatus
import cash.p.terminal.premium.domain.status.PremiumDayPrices
import cash.p.terminal.premium.domain.status.PremiumOverview
import cash.p.terminal.premium.domain.status.PremiumTrialView
import cash.p.terminal.premium.domain.status.PromoCountdownInputs
import java.math.BigDecimal
import java.math.BigInteger
import cash.p.terminal.network.pirate.domain.enity.PremiumAccountEligibility
import cash.p.terminal.network.pirate.domain.enity.TrialPremiumResult
import cash.p.terminal.resources.Res
import cash.p.terminal.resources.premium_demo_activated
import cash.p.terminal.resources.premium_demo_activation_error_backup
import cash.p.terminal.resources.premium_demo_activation_error_watch_account
import cash.p.terminal.resources.premium_demo_activation_error_wrong_type
import cash.p.terminal.resources.premium_demo_activation_failed
import cash.p.terminal.resources.premium_demo_expired
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant
import org.junit.Test

class PremiumStateMapperTest {

    private val now = Instant.parse("2026-12-09T12:00:00Z")
    private val today = Instant.parse("2026-12-09T00:00:00Z").epochSeconds

    private fun amount(value: String) = BigDecimal(value)

    private fun assertAmount(expected: String, actual: BigDecimal?) {
        assertTrue(actual != null && BigDecimal(expected).compareTo(actual) == 0, "expected $expected but was $actual")
    }

    private fun units(coins: String): BigInteger = BigDecimal(coins).movePointRight(8).toBigIntegerExact()

    private fun prices(pirate: String? = "0.02", cosa: String? = "0.3784") = PremiumDayPrices(
        dayEpochSeconds = today,
        prices = mapOf(PremiumCoin.PIRATE to pirate?.let(::BigDecimal), PremiumCoin.COSA to cosa?.let(::BigDecimal)),
    )

    private val countdown = PromoCountdownInputs(
        snapshotBlock = 142_625_000,
        headBlock = 142_000_000,
        finalizedBlock = 141_999_980,
        headTimestamp = now.epochSeconds,
        averageBlockMillis = 750,
    )

    private fun overview(
        status: PremiumRuleStatus? = PremiumRuleStatus.NONE,
        pirate: String = "0",
        cosa: String = "0",
        beforeSnapshot: Boolean? = false,
        prices: PremiumDayPrices = prices(),
        legacyLost: Boolean = false,
        trial: PremiumTrialView? = null,
        unreadCoin: PremiumCoin? = null,
    ) = PremiumOverview(
        address = "0xabc",
        beforeSnapshot = beforeSnapshot,
        status = status,
        holdings = Holdings(units(pirate), units(cosa)),
        legacyPirateOk = false,
        legacyCosaOk = false,
        legacyLost = legacyLost,
        activatedDay = null,
        trial = trial,
        today = prices,
        countdown = countdown.takeIf { beforeSnapshot == true },
        unreadCoin = unreadCoin,
    )

    private fun PremiumOverview.page(
        reserveEnabled: Boolean = true,
        hasLevelPremium: Boolean = false,
        eligibleForPremium: Boolean = true,
        reserveCheck: PremiumReserveCheck? = null,
    ) = toPageState(
        accountName = "Main",
        reserveEnabled = reserveEnabled,
        now = now,
        hasLevelPremium = hasLevelPremium,
        eligibleForPremium = eligibleForPremium,
        reserveCheck = reserveCheck,
    )

    @Test
    fun toPageState_promoWithoutCoins_offersBothThresholdsAndCountdown() {
        val page = overview(beforeSnapshot = true).page()

        val promo = assertIs<PremiumContent.Promo>(page.content)
        assertAmount("100", promo.cosaOption.amount)
        assertAmount("37.84", promo.cosaOption.usd)
        assertAmount("10000", promo.pirateOption.amount)
        assertAmount("200", promo.pirateOption.usd)
        assertEquals(listOf(PremiumCoin.COSA, PremiumCoin.PIRATE), page.buyOffers.map { it.coin })
        val left = checkNotNull(promo.countdown)
        assertEquals(625_000, left.blocksLeft)
        assertEquals(5, left.daysLeft)
        assertEquals(10, left.hoursLeft)
        assertEquals(left.approximateDate - 1.days, left.buyUntil)
        assertEquals(Instant.fromEpochSeconds(today), page.priceDate)
    }

    @Test
    fun toPageState_promoWithSomeCosa_offersOnlyTheRemainder() {
        val page = overview(beforeSnapshot = true, cosa = "40").page()

        val cosaOffer = page.buyOffers.first { it.coin == PremiumCoin.COSA }
        assertAmount("60", cosaOffer.amount)
        assertAmount("22.704", cosaOffer.usd)
    }

    @Test
    fun toPageState_activeTrial_countsDaysFromTheLastCheck() {
        val checkedAt = now - 2.days
        val trial = PremiumTrialView(daysLeft = 12, checkedAtMillis = checkedAt.toEpochMilliseconds())

        val page = overview(beforeSnapshot = true, trial = trial).page()

        val info = checkNotNull(page.trial)
        assertEquals("Main", info.walletName)
        assertEquals(10, info.daysLeft)
        assertEquals(checkedAt + 12.days, info.end)
        assertNull(info.start)
        assertNull(page.notice)
    }

    @Test
    fun toPageState_trialRanOutLocally_hasNoTrial() {
        val trial = PremiumTrialView(daysLeft = 3, checkedAtMillis = (now - 4.days).toEpochMilliseconds())

        assertNull(overview(beforeSnapshot = true, trial = trial).page().trial)
    }

    @Test
    fun toPageState_trialUsedMarker_showsNoticeWithoutTrial() {
        val trial = PremiumTrialView(daysLeft = 0, checkedAtMillis = now.toEpochMilliseconds())

        val page = overview(beforeSnapshot = true, trial = trial).page()

        assertNull(page.trial)
        assertEquals(PremiumNotice.TRIAL_USED, page.notice)
    }

    @Test
    fun toPageState_earlyTermsOnlyPirate_spendsTheSurplusAndOffersCosaSwitch() {
        val page = overview(PremiumRuleStatus.LEGACY, pirate = "12400").page()

        val early = assertIs<PremiumContent.EarlyTerms>(page.content)
        assertAmount("2400", early.pirate.free)
        assertAmount("0", early.cosa.free)
        assertEquals(listOf(PremiumCoin.PIRATE), early.maxSpend.map { it.coin })
        assertAmount("2400", early.maxSpend.single().amount)
        assertAmount("10000", early.reserve.single().amount)
        assertEquals(listOf(PremiumCoin.COSA), early.returnToNewTerms.map { it.coin })
        assertAmount("265", early.returnToNewTerms.single().amount)
        assertAmount("100.276", early.returnToNewTermsUsd)
        val switch = checkNotNull(early.switchToCosa)
        assertAmount("100", switch.amount)
        assertTrue(early.reserveEnabled)
        assertNull(early.countdown)
    }

    @Test
    fun toPageState_earlyTermsOtherCoinUnread_showsItUnknownAndOffersNothingForIt() {
        val page = overview(PremiumRuleStatus.LEGACY, pirate = "12400", unreadCoin = PremiumCoin.COSA).page()

        val early = assertIs<PremiumContent.EarlyTerms>(page.content)
        assertNull(early.cosa.held)
        assertNull(early.cosa.heldUsd)
        assertNull(early.switchToCosa)
        assertTrue(early.returnToNewTerms.isEmpty())
        assertNull(early.returnToNewTermsUsd)
    }

    @Test
    fun toPageState_earlyTermsOnlyCosa_returnsToNewTermsWithBothCoinsAndNoSwitch() {
        val early = assertIs<PremiumContent.EarlyTerms>(
            overview(PremiumRuleStatus.LEGACY, cosa = "118").page(reserveEnabled = false).content
        )

        assertEquals(listOf(PremiumCoin.PIRATE, PremiumCoin.COSA), early.returnToNewTerms.map { it.coin })
        assertAmount("5000", early.returnToNewTerms[0].amount)
        assertAmount("147", early.returnToNewTerms[1].amount)
        assertAmount("18", early.maxSpend.single().amount)
        assertAmount("100", early.reserve.single().amount)
        assertNull(early.switchToCosa)
        assertEquals(false, early.reserveEnabled)
    }

    @Test
    fun toPageState_earlyTermsBothCoins_maxSpendAndReserveComeFromTheReserveCheck() {
        val live = Holdings(units("15000"), units("140"))
        val free = mapOf(PremiumCoin.PIRATE to live.pirate, PremiumCoin.COSA to units("40"))
        val check = PremiumReserveCheck(loss = null, free = free, live = live)

        val early = assertIs<PremiumContent.EarlyTerms>(
            overview(PremiumRuleStatus.LEGACY, pirate = "15000", cosa = "140").page(reserveCheck = check).content
        )

        assertEquals(listOf(PremiumCoin.COSA, PremiumCoin.PIRATE), early.maxSpend.map { it.coin })
        assertAmount("40", early.maxSpend[0].amount)
        assertAmount("15000", early.maxSpend[1].amount)
        assertEquals(listOf(PremiumCoin.COSA), early.reserve.map { it.coin })
        assertAmount("100", early.reserve.single().amount)
    }

    @Test
    fun toPageState_earlyTermsBothCoinsFreeUnknown_promisesNoMaxAmount() {
        val early = assertIs<PremiumContent.EarlyTerms>(
            overview(PremiumRuleStatus.LEGACY, pirate = "15000", cosa = "140").page().content
        )

        assertTrue(early.maxSpend.isEmpty())
    }

    @Test
    fun toPageState_earlyTermsDuringPromo_carriesTheCountdown() {
        val page = overview(PremiumRuleStatus.LEGACY, cosa = "100", beforeSnapshot = true).page()

        assertEquals(625_000, assertIs<PremiumContent.EarlyTerms>(page.content).countdown?.blocksLeft)
    }

    @Test
    fun toPageState_earlyTermsWithoutPrice_hidesDollarAmountsAndTheSwitch() {
        val early = assertIs<PremiumContent.EarlyTerms>(
            overview(PremiumRuleStatus.LEGACY, pirate = "12400", prices = prices(null, null)).page().content
        )

        assertTrue(early.returnToNewTerms.isEmpty())
        assertNull(early.returnToNewTermsUsd)
        assertNull(early.switchToCosa)
        assertNull(early.pirate.heldUsd)
    }

    @Test
    fun toPageState_noStatusAfterSnapshotWithLegacyLost_isTopUpWithLostNotice() {
        val page = overview(PremiumRuleStatus.NONE, legacyLost = true).page()

        assertIs<PremiumContent.NewTermsTopUp>(page.content)
        assertEquals(PremiumNotice.EARLY_TERMS_LOST, page.notice)
    }

    @Test
    fun toPageState_topUp_missingCoinsAreRequiredMinusHeldAtTodaysPrice() {
        val page = overview(pirate = "3200", cosa = "40").page()

        val topUp = assertIs<PremiumContent.NewTermsTopUp>(page.content)
        val pirate = topUp.coins.first { it.coin == PremiumCoin.PIRATE }
        val cosa = topUp.coins.first { it.coin == PremiumCoin.COSA }
        assertAmount("5000", pirate.required?.amount)
        assertAmount("1800", pirate.missing?.amount)
        assertAmount("36", pirate.missing?.usd)
        assertAmount("225", cosa.missing?.amount)
        assertAmount("85.14", cosa.missing?.usd)
        assertAmount("121.14", topUp.totalMissingUsd)
        assertEquals(topUp.coins.mapNotNull { it.missing }, page.buyOffers)
    }

    @Test
    fun toPageState_topUpCoinWorthJustUnderTheMinimum_isNotOffered() {
        val page = overview(pirate = "4975", cosa = "40").page()

        val topUp = assertIs<PremiumContent.NewTermsTopUp>(page.content)
        assertAmount("0", topUp.coins.first { it.coin == PremiumCoin.PIRATE }.missing?.amount)
        assertEquals(listOf(PremiumCoin.COSA), page.buyOffers.map { it.coin })
        assertAmount("85.14", topUp.totalMissingUsd)
    }

    @Test
    fun toPageState_topUpWithoutPrice_hasNoAmountsAndNoBuyOffers() {
        val page = overview(pirate = "3200", prices = prices(null, null)).page()

        val topUp = assertIs<PremiumContent.NewTermsTopUp>(page.content)
        assertTrue(topUp.coins.all { it.required == null && it.missing == null && it.heldUsd == null })
        assertNull(topUp.totalMissingUsd)
        assertTrue(page.buyOffers.isEmpty())
        assertNull(page.priceDate)
    }

    @Test
    fun toPageState_topUpWithOnePriceMissing_hasNoTotal() {
        val topUp = assertIs<PremiumContent.NewTermsTopUp>(overview(prices = prices(cosa = null)).page().content)

        assertNull(topUp.totalMissingUsd)
        assertAmount("5000", topUp.coins.first { it.coin == PremiumCoin.PIRATE }.required?.amount)
    }

    @Test
    fun toPageState_activeStatus_showsBalancesWithoutOffers() {
        val page = overview(PremiumRuleStatus.ACTIVE, pirate = "7500", cosa = "300").page()

        val active = assertIs<PremiumContent.NewTermsActive>(page.content)
        assertEquals(listOf(PremiumCoin.PIRATE, PremiumCoin.COSA), active.balances.map { it.coin })
        assertAmount("150", active.balances[0].usd)
        assertAmount("113.52", active.balances[1].usd)
        assertTrue(page.buyOffers.isEmpty())
    }

    @Test
    fun toPageState_unknownStatusBeforePromoEnds_isPromo() {
        val page = overview(status = null, beforeSnapshot = true).page()

        assertIs<PremiumContent.Promo>(page.content)
    }

    @Test
    fun toReserveState_freeFromReserveCheck_reserveIsTheRequiredCoinsAndUnknownFreeStaysUnknown() {
        val free = mapOf(PremiumCoin.PIRATE to units("2500"))
        val state = overview(PremiumRuleStatus.ACTIVE, pirate = "7500", cosa = "300")
            .toReserveState(PremiumReserveCheck(loss = null, free = free, live = null), true, warnEnabled = false)

        val pirate = state.coins.first { it.coin == PremiumCoin.PIRATE }
        val cosa = state.coins.first { it.coin == PremiumCoin.COSA }
        assertAmount("5000", pirate.reserve)
        assertAmount("2500", pirate.free)
        assertAmount("50", pirate.freeUsd)
        assertAmount("265", cosa.reserve)
        assertNull(cosa.free)
        assertTrue(state.reserveEnabled)
        assertEquals(false, state.warnEnabled)
    }

    @Test
    fun toReserveState_withoutPrice_hasNoReserve() {
        val state = overview(pirate = "7500", prices = prices(null, null)).toReserveState(null, true, true)

        assertTrue(state.coins.all { it.reserve == null && it.free == null })
    }

    @Test
    fun toConditionsState_duringPromo_isActiveWithApproximateDate() {
        val state = overview(beforeSnapshot = true).toConditionsState()

        assertTrue(state.promoActive)
        assertEquals(142_625_000, state.snapshotBlock)
        assertEquals(now + 468_750_000.milliseconds, state.approximateDate)
    }

    @Test
    fun toConditionsState_afterPromo_hasNoDate() {
        val state = overview().toConditionsState()

        assertEquals(false, state.promoActive)
        assertNull(state.approximateDate)
    }

    @Test
    fun toFunctionsState_withPremium_dropsBuyOffers() {
        val page = overview(pirate = "3200").page()

        assertTrue(page.buyOffers.isNotEmpty())
        assertTrue(page.toFunctionsState(hasPremium = true).buyOffers.isEmpty())
        assertEquals(page.buyOffers, page.toFunctionsState(hasPremium = false).buyOffers)
    }

    @Test
    fun toPageState_noPremiumNeverTriedTrial_offersFreeTrial() {
        assertTrue(overview(beforeSnapshot = true).page().canTryFree)
        assertTrue(overview().page().canTryFree)
    }

    @Test
    fun toPageState_activeTrial_hidesFreeTrial() {
        val trial = PremiumTrialView(daysLeft = 12, checkedAtMillis = now.toEpochMilliseconds())

        assertFalse(overview(beforeSnapshot = true, trial = trial).page().canTryFree)
    }

    @Test
    fun toPageState_trialUsed_hidesFreeTrial() {
        val trial = PremiumTrialView(daysLeft = 0, checkedAtMillis = now.toEpochMilliseconds())

        assertFalse(overview(trial = trial).page().canTryFree)
    }

    @Test
    fun toPageState_withPremium_hidesFreeTrial() {
        assertFalse(overview(PremiumRuleStatus.ACTIVE, pirate = "7500").page().canTryFree)
        assertFalse(overview(PremiumRuleStatus.LEGACY, pirate = "12400").page().canTryFree)
    }

    @Test
    fun toPageState_walletWithoutCachedAddress_stillOffersFreeTrial() {
        assertTrue(overview(beforeSnapshot = true).copy(address = null).page().canTryFree)
    }

    @Test
    fun toPageState_levelPremiumFromAnotherWallet_showsActiveWithoutOffersAndTrial() {
        val page = overview(beforeSnapshot = true).page(hasLevelPremium = true)

        assertIs<PremiumContent.NewTermsActive>(page.content)
        assertTrue(page.buyOffers.isEmpty())
        assertFalse(page.canTryFree)
    }

    @Test
    fun toPageState_levelPremiumFromOwnTrial_keepsTrialPage() {
        val trial = PremiumTrialView(daysLeft = 12, checkedAtMillis = now.toEpochMilliseconds())

        val page = overview(trial = trial).page(hasLevelPremium = true)

        assertIs<PremiumContent.NewTermsTopUp>(page.content)
        assertTrue(page.trial != null)
    }

    @Test
    fun toPageState_levelPremiumButOwnEarlyTerms_staysEarlyTerms() {
        val page = overview(PremiumRuleStatus.LEGACY, pirate = "12400").page(hasLevelPremium = true)

        assertIs<PremiumContent.EarlyTerms>(page.content)
    }

    @Test
    fun holdingsUnknown_addressKnownButNoHoldings_isTrue() {
        assertTrue(overview().copy(holdings = null).holdingsUnknown)
        assertFalse(overview().copy(address = null, holdings = null).holdingsUnknown)
        assertFalse(overview().holdingsUnknown)
    }

    @Test
    fun toPageState_holdingsUnknown_offersNothingToBuy() {
        val unknown = overview().copy(address = null, holdings = null)

        assertTrue(unknown.page().buyOffers.isEmpty())
        assertTrue(overview(beforeSnapshot = true).copy(address = null, holdings = null).page().buyOffers.isEmpty())
        val topUp = unknown.page().content as PremiumContent.NewTermsTopUp
        assertTrue(topUp.coins.all { it.missing == null })
    }

    @Test
    fun toPageState_holdingsUnknown_topUpCoinsHaveNoHeldAmount() {
        val topUp = overview().copy(holdings = null).page().content as PremiumContent.NewTermsTopUp

        assertTrue(topUp.coins.all { it.held == null && it.heldUsd == null })
    }

    @Test
    fun toPageState_earlyTermsPhaseUnknown_promoIsUnknown() {
        val early = overview(PremiumRuleStatus.LEGACY, pirate = "12400", beforeSnapshot = null).page().content

        assertNull((early as PremiumContent.EarlyTerms).promo)
    }

    @Test
    fun toPageState_earlyTermsDuringPromoWithoutCountdown_isStillPromo() {
        val early = overview(PremiumRuleStatus.LEGACY, pirate = "12400", beforeSnapshot = true).copy(countdown = null)

        assertEquals(true, (early.page().content as PremiumContent.EarlyTerms).promo)
        val content = overview(PremiumRuleStatus.LEGACY, pirate = "12400").page().content
        assertEquals(false, (content as PremiumContent.EarlyTerms).promo)
    }

    @Test
    fun toPageState_levelPremiumFromAnotherWallet_isMarkedAsForeign() {
        val foreign = overview(beforeSnapshot = true).page(hasLevelPremium = true).content
        val own = overview(PremiumRuleStatus.ACTIVE, pirate = "7500").page().content

        assertTrue((foreign as PremiumContent.NewTermsActive).fromAnotherWallet)
        assertFalse((own as PremiumContent.NewTermsActive).fromAnotherWallet)
    }

    @Test
    fun toPageState_ineligibleAccount_hidesFreeTrial() {
        assertFalse(overview(beforeSnapshot = true).page(eligibleForPremium = false).canTryFree)
        assertFalse(overview().page(eligibleForPremium = false).canTryFree)
    }

    @Test
    fun toMessage_eachTrialResult_mapsToItsText() {
        assertEquals(Res.string.premium_demo_activated, TrialPremiumResult.DemoActive(30).toMessage()?.text)
        assertTrue(TrialPremiumResult.DemoActive(30).toMessage()?.success == true)
        assertEquals(Res.string.premium_demo_expired, TrialPremiumResult.DemoExpired.toMessage()?.text)
        assertEquals(Res.string.premium_demo_activation_failed, TrialPremiumResult.DemoError().toMessage()?.text)
        assertEquals(
            Res.string.premium_demo_activation_error_backup,
            TrialPremiumResult.DemoError(PremiumAccountEligibility.NO_BACKUP).toMessage()?.text,
        )
        assertEquals(
            Res.string.premium_demo_activation_error_watch_account,
            TrialPremiumResult.DemoError(PremiumAccountEligibility.WATCH_ACCOUNT).toMessage()?.text,
        )
        assertEquals(
            Res.string.premium_demo_activation_error_wrong_type,
            TrialPremiumResult.DemoError(PremiumAccountEligibility.WRONG_TYPE).toMessage()?.text,
        )
        assertNull(TrialPremiumResult.NeedPremium.toMessage())
    }
}
