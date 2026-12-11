package cash.p.terminal.premium.domain.reserve

import cash.p.terminal.core.TestDispatcherProvider
import cash.p.terminal.network.binance.api.BinanceApi
import cash.p.terminal.network.pirate.domain.enity.TrialPremiumResult
import cash.p.terminal.premium.domain.PremiumNetworkGate
import cash.p.terminal.premium.domain.rule.ChainMoment
import cash.p.terminal.premium.domain.rule.DailyPriceSource
import cash.p.terminal.premium.domain.rule.Holdings
import cash.p.terminal.premium.domain.rule.PremiumAddressState
import cash.p.terminal.premium.domain.rule.PremiumCoin
import cash.p.terminal.premium.domain.rule.PremiumRuleStatus
import cash.p.terminal.premium.domain.rule.UNITS_PER_COIN
import cash.p.terminal.premium.domain.status.AddressStatus
import cash.p.terminal.premium.domain.status.ChainPhase
import cash.p.terminal.premium.domain.status.PremiumChain
import cash.p.terminal.premium.domain.status.PremiumStatusEvaluator
import cash.p.terminal.premium.domain.status.PromoCountdownInputs
import cash.p.terminal.premium.domain.usecase.CheckTrialPremiumUseCase
import cash.p.terminal.premium.domain.usecase.GetBnbAddressUseCase
import cash.p.terminal.wallet.Account
import cash.p.terminal.wallet.AccountOrigin
import cash.p.terminal.wallet.AccountType
import cash.p.terminal.wallet.MnemonicScheme
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import java.math.BigDecimal
import java.math.BigInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val SENDER = "0x00000000000000000000000000000000000000aa"
private const val RECIPIENT = "0x00000000000000000000000000000000000000bb"

class PremiumReserveServiceImplTest {
    private val dispatcher = StandardTestDispatcher()
    private val sender = account("sender")
    private val otherWallet = account("other")

    private var phase: ChainPhase? = SETTLED
    private var verified: AddressStatus = AddressStatus.Unknown
    private var live: Holdings? = Holdings.ZERO
    private var prices: Map<PremiumCoin, BigDecimal?> =
        mapOf(PremiumCoin.PIRATE to PIRATE_PRICE, PremiumCoin.COSA to COSA_PRICE)
    private var kitPending = false
    private var nonces = 5L to 5L
    private var paused = false
    private var pricesHang = false
    private var countdownHangs = false
    private var readDelayMs = 0L
    private val trials = mutableMapOf<String, TrialPremiumResult>()

    private val binanceApi = mockk<BinanceApi> {
        coEvery { getTokenBalanceUnits(any(), SENDER, "latest") } coAnswers {
            delay(readDelayMs)
            live?.get(PremiumCoin.entries.first { it.contract == firstArg<String>() })
        }
        coEvery { transactionCount(SENDER, "pending") } coAnswers {
            delay(readDelayMs)
            nonces.first
        }
        coEvery { transactionCount(SENDER, "latest") } coAnswers {
            delay(readDelayMs)
            nonces.second
        }
    }
    private val chain = mockk<PremiumChain> {
        coEvery { phase() } coAnswers {
            delay(readDelayMs)
            phase
        }
        coEvery { countdown(any()) } coAnswers {
            if (countdownHangs) awaitCancellation()
            PromoCountdownInputs(
                snapshotBlock = 1_100,
                headBlock = 1_000,
                finalizedBlock = 980,
                headTimestamp = 1_000,
                averageBlockMillis = 750,
            )
        }
    }
    private val service = PremiumReserveServiceImpl(
        getBnbAddressUseCase = mockk<GetBnbAddressUseCase> { coEvery { getAddress(any()) } returns SENDER },
        statusEvaluator = object : PremiumStatusEvaluator {
            override suspend fun evaluate(accountId: String, address: String) = verified
            override suspend fun forgetAllExcept(accountIds: List<String>) = Unit
        },
        chain = chain,
        networkGate = object : PremiumNetworkGate {
            override fun isBscPaused(accountId: String) = paused
        },
        binanceApi = binanceApi,
        pendingTransactions = object : PremiumPendingTransactions {
            override suspend fun hasUnmined(accountId: String, address: String) = kitPending
        },
        prices = object : DailyPriceSource {
            override suspend fun price(coin: PremiumCoin, dayEpochSeconds: Long): BigDecimal? {
                if (pricesHang) awaitCancellation()
                return prices[coin]
            }
        },
        checkTrial = mockk<CheckTrialPremiumUseCase> {
            coEvery { isTrialProvenActive(any()) } answers {
                trials[firstArg<Account>().id] is TrialPremiumResult.DemoActive
            }
        },
        dispatcherProvider = TestDispatcherProvider(dispatcher, TestScope(dispatcher)),
    )

    @Test
    fun check_soleLegacyCoinSpentBelowThreshold_legacyGoneAndFreeAboveThreshold() = runTest(dispatcher) {
        settled(PremiumRuleStatus.LEGACY, holdings(pirate = 12_000))

        val check = check(send(PremiumCoin.PIRATE, 3_000))

        assertEquals(PremiumLossKind.LEGACY_GONE, check?.loss)
        assertEquals(units(2_000), check?.free?.get(PremiumCoin.PIRATE))
    }

    @Test
    fun check_legacyOnBothCoinsOneSpentWhole_keepsTerms() = runTest(dispatcher) {
        settled(PremiumRuleStatus.LEGACY, holdings(pirate = 12_000, cosa = 150))

        val check = check(send(PremiumCoin.PIRATE, 12_000))

        assertNull(check?.loss)
        assertEquals(units(12_000), check?.free?.get(PremiumCoin.PIRATE))
    }

    @Test
    fun check_legacyOnBothCoins_cheaperThresholdReservedOtherCoinFullyFree() = runTest(dispatcher) {
        // 100 COSA ($60) is cheaper to hold than 10 000 PIRATE ($200).
        settled(PremiumRuleStatus.LEGACY, holdings(pirate = 15_000, cosa = 140))

        val check = check(PremiumSpend.NONE)

        assertEquals(mapOf(PremiumCoin.PIRATE to units(15_000), PremiumCoin.COSA to units(40)), check?.free)
    }

    @Test
    fun check_beforeSnapshotBothThresholdsMet_cheaperThresholdReserved() = runTest(dispatcher) {
        phase = ChainPhase.Promo(head = 1_000, finalizedBlock = 980)
        live = holdings(pirate = 15_000, cosa = 140)
        // 100 COSA ($300) now costs more than 10 000 PIRATE ($200).
        prices = mapOf(PremiumCoin.PIRATE to PIRATE_PRICE, PremiumCoin.COSA to BigDecimal(3))

        val check = check(PremiumSpend.NONE)

        assertEquals(mapOf(PremiumCoin.PIRATE to units(5_000), PremiumCoin.COSA to units(140)), check?.free)
    }

    @Test
    fun check_legacyOnBothCoinsPriceMissing_freeUnknownForBothCoins() = runTest(dispatcher) {
        settled(PremiumRuleStatus.LEGACY, holdings(pirate = 15_000, cosa = 140))
        prices = mapOf(PremiumCoin.PIRATE to PIRATE_PRICE, PremiumCoin.COSA to null)

        val check = check(send(PremiumCoin.COSA, 10))

        assertNull(check?.loss)
        assertEquals(emptyMap(), check?.free)
    }

    @Test
    fun check_exactlyAtThreshold_freeZero() = runTest(dispatcher) {
        settled(PremiumRuleStatus.LEGACY, holdings(cosa = 100))

        val check = check(PremiumSpend(PremiumCoin.COSA, BigInteger.ONE))

        assertEquals(PremiumLossKind.LEGACY_GONE, check?.loss)
        assertEquals(BigInteger.ZERO, check?.free?.get(PremiumCoin.COSA))
    }

    @Test
    fun check_unfinalizedDebitOnLiveBalance_lossWarnedFromRpcLatest() = runTest(dispatcher) {
        settled(PremiumRuleStatus.LEGACY, holdings(pirate = 12_000))
        live = holdings(pirate = 10_500)

        val check = check(send(PremiumCoin.PIRATE, 1_000))

        assertEquals(PremiumLossKind.LEGACY_GONE, check?.loss)
        assertEquals(units(500), check?.free?.get(PremiumCoin.PIRATE))
    }

    @Test
    fun check_activeWithCoinBelowMinimum_anySaleTurnsPremiumOff() = runTest(dispatcher) {
        // $80 in PIRATE, $120 in COSA: active until a sale re-checks it.
        settled(PremiumRuleStatus.ACTIVE, holdings(pirate = 4_000, cosa = 200))

        val check = check(send(PremiumCoin.COSA, 1))

        assertEquals(PremiumLossKind.PREMIUM_OFF, check?.loss)
        assertEquals(BigInteger.ZERO, check?.free?.get(PremiumCoin.COSA))
    }

    @Test
    fun check_activeBothAboveTarget_freeLeavesHundredDollarsNotNinetyNine() = runTest(dispatcher) {
        prices = mapOf(PremiumCoin.PIRATE to BigDecimal.ONE, PremiumCoin.COSA to BigDecimal.ONE)
        settled(PremiumRuleStatus.ACTIVE, holdings(pirate = 200, cosa = 200))

        val check = check(send(PremiumCoin.PIRATE, 1))

        assertNull(check?.loss)
        assertEquals(units(100), check?.free?.get(PremiumCoin.PIRATE))
    }

    @Test
    fun check_activeOtherCoinWithinTolerance_spentCoinKeepsItsFree() = runTest(dispatcher) {
        // 99 COSA at $1 is under the $100 asked but still worth the minimum for the rule.
        prices = mapOf(PremiumCoin.PIRATE to BigDecimal.ONE, PremiumCoin.COSA to BigDecimal.ONE)
        settled(PremiumRuleStatus.ACTIVE, holdings(pirate = 200, cosa = 99))

        assertEquals(units(100), check(PremiumSpend.NONE)?.free?.get(PremiumCoin.PIRATE))
    }

    @Test
    fun check_activeOtherPriceMissingSpentCoinAtTarget_freeUnknownForBothCoins() = runTest(dispatcher) {
        prices = mapOf(PremiumCoin.PIRATE to BigDecimal.ONE, PremiumCoin.COSA to null)
        settled(PremiumRuleStatus.ACTIVE, holdings(pirate = 100, cosa = 200))

        assertEquals(emptyMap(), check(PremiumSpend.NONE)?.free)
        assertEquals(PremiumLossKind.UNKNOWN_PRICE, check(send(PremiumCoin.PIRATE, 1))?.loss)
    }

    @Test
    fun check_ownTrialActiveOtherCoinBelowMinimum_noWarningAndNothingFree() = runTest(dispatcher) {
        prices = mapOf(PremiumCoin.PIRATE to BigDecimal.ONE, PremiumCoin.COSA to BigDecimal.ONE)
        settled(PremiumRuleStatus.ACTIVE, holdings(pirate = 200, cosa = 95))
        trials[sender.id] = TrialPremiumResult.DemoActive(daysLeft = 5)

        val check = check(send(PremiumCoin.PIRATE, 50))

        assertNull(check?.loss)
        assertEquals(BigInteger.ZERO, check?.free?.get(PremiumCoin.PIRATE))
    }

    @Test
    fun check_swapIntoUnderweightCoin_keepsActive() = runTest(dispatcher) {
        settled(PremiumRuleStatus.ACTIVE, holdings(pirate = 4_000, cosa = 200))

        val check = check(PremiumSpend(PremiumCoin.COSA, units(10), returned = holdings(pirate = 2_000)))

        assertNull(check?.loss)
    }

    @Test
    fun check_ownTrialActive_premiumOffSuppressed() = runTest(dispatcher) {
        settled(PremiumRuleStatus.ACTIVE, holdings(pirate = 6_000, cosa = 200))
        trials[sender.id] = TrialPremiumResult.DemoActive(daysLeft = 5)

        assertNull(check(send(PremiumCoin.PIRATE, 6_000))?.loss)
    }

    @Test
    fun check_ownTrialActive_legacyGoneStillWarned() = runTest(dispatcher) {
        settled(PremiumRuleStatus.LEGACY, holdings(pirate = 12_000))
        trials[sender.id] = TrialPremiumResult.DemoActive(daysLeft = 5)

        assertEquals(PremiumLossKind.LEGACY_GONE, check(send(PremiumCoin.PIRATE, 3_000))?.loss)
    }

    @Test
    fun check_trialOnAnotherWallet_premiumOffStillWarned() = runTest(dispatcher) {
        settled(PremiumRuleStatus.ACTIVE, holdings(pirate = 6_000, cosa = 200))
        trials[otherWallet.id] = TrialPremiumResult.DemoActive(daysLeft = 5)

        assertEquals(PremiumLossKind.PREMIUM_OFF, check(send(PremiumCoin.PIRATE, 6_000))?.loss)
    }

    @Test
    fun check_beforeSnapshot_reversibleWarningWithSnapshotDate() = runTest(dispatcher) {
        phase = ChainPhase.Promo(head = 1_000, finalizedBlock = 980)
        live = holdings(pirate = 10_500)

        val check = check(send(PremiumCoin.PIRATE, 1_000))

        assertEquals(PremiumLossKind.PROMO_OFF, check?.loss)
        assertEquals(units(500), check?.free?.get(PremiumCoin.PIRATE))
        assertEquals(1_000_000L + 100 * 750, check?.snapshotMillis)
    }

    @Test
    fun check_beforeSnapshotOwnTrialActive_onlyEarlyTermsAtRisk() = runTest(dispatcher) {
        phase = ChainPhase.Promo(head = 1_000, finalizedBlock = 980)
        live = holdings(pirate = 10_500)
        trials[sender.id] = TrialPremiumResult.DemoActive(daysLeft = 5)

        assertEquals(PremiumLossKind.SNAPSHOT_AT_RISK, check(send(PremiumCoin.PIRATE, 1_000))?.loss)
    }

    @Test
    fun check_beforeSnapshotPriceServiceHangs_answersWithoutPrices() = runTest(dispatcher) {
        phase = ChainPhase.Promo(head = 1_000, finalizedBlock = 980)
        live = holdings(pirate = 10_500)
        pricesHang = true

        val check = check(send(PremiumCoin.PIRATE, 1_000))

        assertEquals(PremiumLossKind.PROMO_OFF, check?.loss)
        assertEquals(units(500), check?.free?.get(PremiumCoin.PIRATE))
    }

    @Test
    fun check_beforeSnapshotBothThresholdsPriceServiceHangs_decidedFastFreeUnknown() = runTest(dispatcher) {
        phase = ChainPhase.Promo(head = 1_000, finalizedBlock = 980)
        live = holdings(pirate = 15_000, cosa = 140)
        pricesHang = true

        val check = check(send(PremiumCoin.COSA, 140))

        assertNull(check?.loss)
        assertEquals(emptyMap(), check?.free)
        // Within the swap guard's 5 s budget, so the swap is not shown as unverified.
        assertTrue(testScheduler.currentTime < 5_000)
    }

    @Test
    fun check_beforeSnapshotCountdownHangs_decidedWithoutDate() = runTest(dispatcher) {
        phase = ChainPhase.Promo(head = 1_000, finalizedBlock = 980)
        live = holdings(pirate = 10_500)
        countdownHangs = true

        val check = check(send(PremiumCoin.PIRATE, 1_000))

        assertEquals(PremiumLossKind.PROMO_OFF, check?.loss)
        assertNull(check?.snapshotMillis)
    }

    @Test
    fun check_slowDecidingReadsCountdownHangs_decisionAndFreeKept() = runTest(dispatcher) {
        phase = ChainPhase.Promo(head = 1_000, finalizedBlock = 980)
        live = holdings(pirate = 11_000)
        readDelayMs = 3_500
        countdownHangs = true

        val check = check(send(PremiumCoin.PIRATE, 2_000))

        assertEquals(PremiumLossKind.PROMO_OFF, check?.loss)
        assertEquals(units(1_000), check?.free?.get(PremiumCoin.PIRATE))
    }

    @Test
    fun check_settledLegacyPriceServiceHangs_decidedWithoutPrices() = runTest(dispatcher) {
        settled(PremiumRuleStatus.LEGACY, holdings(pirate = 11_000))
        pricesHang = true

        val check = check(send(PremiumCoin.PIRATE, 2_000))

        assertEquals(PremiumLossKind.LEGACY_GONE, check?.loss)
        assertEquals(units(1_000), check?.free?.get(PremiumCoin.PIRATE))
    }

    @Test
    fun check_settledActivePriceServiceHangs_unknownPrice() = runTest(dispatcher) {
        settled(PremiumRuleStatus.ACTIVE, holdings(pirate = 6_000, cosa = 200))
        pricesHang = true

        assertEquals(PremiumLossKind.UNKNOWN_PRICE, check(send(PremiumCoin.PIRATE, 100))?.loss)
    }

    @Test
    fun check_swapBackToSender_afterHoldsDebitAndCredit() = runTest(dispatcher) {
        settled(PremiumRuleStatus.ACTIVE, holdings(pirate = 4_000, cosa = 200))

        val check = check(PremiumSpend(PremiumCoin.COSA, units(10), returned = holdings(pirate = 2_000)))

        assertEquals(holdings(pirate = 6_000, cosa = 190), check?.after)
    }

    @Test
    fun check_nothingStoredButLiveCreditActivates_saleWarned() = runTest(dispatcher) {
        // Zero at the finalized block, $120 of each coin credited since.
        verified = AddressStatus.Known(PremiumRuleStatus.NONE, Holdings.ZERO, state = null)
        live = holdings(pirate = 6_000, cosa = 200)

        val check = check(send(PremiumCoin.PIRATE, 6_000))

        assertEquals(PremiumLossKind.PREMIUM_OFF, check?.loss)
        // 5 000 PIRATE left is the $100 asked.
        assertEquals(units(1_000), check?.free?.get(PremiumCoin.PIRATE))
    }

    @Test
    fun check_missingPriceLegacyOnlyOutcome_computed() = runTest(dispatcher) {
        settled(PremiumRuleStatus.LEGACY, holdings(pirate = 12_000))
        prices = emptyMap()

        val check = check(send(PremiumCoin.PIRATE, 3_000))

        assertEquals(PremiumLossKind.LEGACY_GONE, check?.loss)
        assertEquals(units(2_000), check?.free?.get(PremiumCoin.PIRATE))
    }

    @Test
    fun check_missingPriceActiveOutcome_unknownPrice() = runTest(dispatcher) {
        settled(PremiumRuleStatus.ACTIVE, holdings(pirate = 6_000, cosa = 200))
        prices = emptyMap()

        val check = check(send(PremiumCoin.PIRATE, 100))

        assertEquals(PremiumLossKind.UNKNOWN_PRICE, check?.loss)
        assertEquals(emptyMap(), check?.free)
    }

    @Test
    fun check_unminedKitTransaction_unverified() = runTest(dispatcher) {
        settled(PremiumRuleStatus.LEGACY, holdings(pirate = 12_000))
        kitPending = true

        assertEquals(PremiumReserveCheck.UNVERIFIED, check(send(PremiumCoin.PIRATE, 1)))
    }

    @Test
    fun check_pendingNonceAheadOfLatest_unverified() = runTest(dispatcher) {
        settled(PremiumRuleStatus.LEGACY, holdings(pirate = 12_000))
        nonces = 6L to 5L

        assertEquals(PremiumReserveCheck.UNVERIFIED, check(send(PremiumCoin.PIRATE, 1)))
    }

    @Test
    fun check_historyNotEvaluated_unverified() = runTest(dispatcher) {
        verified = AddressStatus.Unknown

        assertEquals(PremiumReserveCheck.UNVERIFIED, check(send(PremiumCoin.PIRATE, 1)))
    }

    @Test
    fun check_liveBalanceUnreadable_unverified() = runTest(dispatcher) {
        settled(PremiumRuleStatus.LEGACY, holdings(pirate = 12_000))
        live = null

        assertEquals(PremiumReserveCheck.UNVERIFIED, check(send(PremiumCoin.PIRATE, 1)))
    }

    @Test
    fun check_bscPaused_unverified() = runTest(dispatcher) {
        settled(PremiumRuleStatus.LEGACY, holdings(pirate = 12_000))
        paused = true

        assertEquals(PremiumReserveCheck.UNVERIFIED, check(send(PremiumCoin.PIRATE, 1)))
    }

    @Test
    fun check_selfTransfer_noLoss() = runTest(dispatcher) {
        settled(PremiumRuleStatus.LEGACY, holdings(pirate = 12_000))

        val amount = units(12_000)
        val check = check(PremiumSpend(PremiumCoin.PIRATE, amount, Holdings.of(PremiumCoin.PIRATE, amount), SENDER))

        assertNull(check?.loss)
    }

    private suspend fun check(spend: PremiumSpend) = service.check(sender, spend)

    private fun send(coin: PremiumCoin, coins: Long) =
        PremiumSpend(coin, units(coins), Holdings.of(coin, units(coins)), RECIPIENT)

    private fun settled(status: PremiumRuleStatus, holdings: Holdings) {
        live = holdings
        verified = AddressStatus.Known(
            status = status,
            holdings = holdings,
            state = PremiumAddressState(
                historyBlock = 900,
                historyDay = 0,
                historyStatus = status,
                holdings = holdings,
                lastScannedDay = 0,
                status = status,
                activatedDay = null,
                legacyLost = false,
            ),
        )
    }

    private fun account(id: String) = Account(
        id = id,
        name = id,
        type = AccountType.Mnemonic(words = List(12) { "word" }, passphrase = "", scheme = MnemonicScheme.Standard),
        origin = AccountOrigin.Created,
        level = 0,
        isBackedUp = true,
    )

    private companion object {
        val SETTLED = ChainPhase.Settled(ChainMoment(980, 1_000), ChainMoment(500, 500))
        val PIRATE_PRICE = BigDecimal("0.02")
        val COSA_PRICE = BigDecimal("0.6")

        fun units(coins: Long): BigInteger = coins.toBigInteger() * UNITS_PER_COIN

        fun holdings(pirate: Long = 0, cosa: Long = 0) = Holdings(units(pirate), units(cosa))
    }
}
